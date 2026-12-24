package com.wwgtr.iptools;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.wwgtr.iptools.core.IpMath;
import com.wwgtr.iptools.core.Out;
import com.wwgtr.iptools.core.Tools;

import java.util.ArrayList;
import java.util.List;

public class ToolActivity extends Activity {
    private Tool tool;
    private EditText input, extra;
    private TextView output;
    private Button start;
    private PingGraph graph;
    private volatile Job job;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        tool = Tool.valueOf(getIntent().getStringExtra("tool"));
        setTitle(tool.title);
        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (12 * d);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(pad, pad, pad, pad);
        if (tool.hint != null) input = field(root, tool.hint);
        if (tool.extra != null) extra = field(root, tool.extra);

        LinearLayout buttons = new LinearLayout(this);
        start = new Button(this);
        start.setText("ابدأ");
        start.setOnClickListener(v -> {
            if (job != null) stop();
            else begin();
        });
        buttons.addView(start, new LinearLayout.LayoutParams(0, -2, 1));
        Button copy = new Button(this);
        copy.setText("نسخ النتائج");
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText(tool.title, output.getText()));
            Toast.makeText(this, "تم النسخ", Toast.LENGTH_SHORT).show();
        });
        buttons.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(buttons);

        if (tool == Tool.PING) {
            graph = new PingGraph(this);
            root.addView(graph, new LinearLayout.LayoutParams(-1, (int) (120 * d)));
        }
        output = new TextView(this);
        output.setTextSize(14);
        output.setTypeface(Typeface.MONOSPACE);
        output.setTextIsSelectable(true);
        output.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(output);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (tool == Tool.ROUTER) openRouter();
        else if (tool == Tool.INFO) begin();
    }

    private EditText field(LinearLayout root, String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        root.addView(e);
        return e;
    }

    private void openRouter() {
        String gw = NetInfo.read(this).gateway;
        if (gw == null) {
            output.setText("لا توجد بوابة. اتصل بشبكة Wi-Fi أولاً.");
            return;
        }
        output.setText("البوابة: " + gw);
        start.setText("فتح صفحة الراوتر");
        start.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://" + gw)));
            } catch (android.content.ActivityNotFoundException e) {
                output.setText("لا يوجد متصفح.");
            }
        });
    }

    private void begin() {
        if (tool == Tool.WIFI
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
            return;
        }
        String a = input == null ? "" : input.getText().toString().trim();
        String b = extra == null ? "" : extra.getText().toString().trim();
        output.setText("");
        if (graph != null) graph.clear();
        start.setText("إيقاف");
        job = new Job();
        job.start(a, b);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        for (int r : results) {
            if (r == PackageManager.PERMISSION_GRANTED) {
                begin();
                return;
            }
        }
        output.setText("يتطلب فحص الواي فاي إذن الموقع.");
    }

    private void stop() {
        Job j = job;
        job = null;
        if (j != null) j.thread.interrupt();
        start.setText("ابدأ");
    }

    @Override
    protected void onDestroy() {
        stop();
        super.onDestroy();
    }

    /** One run of a tool on a background thread. */
    private final class Job implements Out {
        Thread thread;

        void start(String a, String b) {
            thread = new Thread(() -> {
                try {
                    execute(a, b, this);
                } catch (InterruptedException ignored) {
                    // stopped by the user
                } catch (java.net.UnknownHostException e) {
                    line("تعذر العثور على المضيف. تحقق من الاسم والاتصال.");
                } catch (Exception e) {
                    line("خطأ: " + e.getMessage());
                }
                runOnUiThread(() -> {
                    if (job == this) stop();
                });
            });
            thread.start();
        }

        @Override
        public void line(String text) {
            runOnUiThread(() -> {
                if (job == this) output.append(text + "\n");
            });
        }

        @Override
        public void sample(float ms) {
            runOnUiThread(() -> {
                if (job == this && graph != null) graph.add(ms);
            });
        }

        @Override
        public boolean cancelled() {
            return job != this;
        }
    }

    private void execute(String a, String b, Out out) throws Exception {
        switch (tool) {
            case INFO:
                NetInfo.print(this, out);
                break;
            case LAN: {
                NetInfo n = NetInfo.read(this);
                if (n.localIp == null || !(n.type.equals("Wi-Fi") || n.type.equals("إيثرنت")))
                    out.line("اتصل بشبكة Wi-Fi أولاً (وأوقف VPN).");
                else Tools.lanScan(n.localIp, n.prefix, out);
                break;
            }
            case WIFI:
                wifi(out);
                break;
            case PING:
                Tools.ping(a, b.isEmpty() ? 20 : Integer.parseInt(b), out);
                break;
            case TRACE:
                Tools.traceroute(a, out);
                break;
            case PORTS:
                Tools.portScan(a, b, out);
                break;
            case DNS:
                Tools.dns(b.isEmpty() ? NetInfo.read(this).firstDns : Tools.host(b), a, out);
                break;
            case WHOIS:
                Tools.whois(a, out);
                break;
            case WEB:
                Tools.web(a, out);
                break;
            case CALC:
                out.line(IpMath.subnet(a, b.isEmpty() ? 24 : IpMath.prefix(b)));
                break;
            case CONVERT:
                out.line(IpMath.convert(a));
                break;
            case BLACKLIST:
                Tools.blacklist(a, out);
                break;
            case WOL:
                Tools.wakeOnLan(a, b, out);
                break;
            default:
                break;
        }
    }

    @SuppressWarnings("deprecation")
    private void wifi(Out out) throws InterruptedException {
        WifiManager wm = getApplicationContext().getSystemService(WifiManager.class);
        wm.startScan();
        out.line("جارٍ الفحص...");
        Thread.sleep(3000);
        List<ScanResult> list = new ArrayList<>(wm.getScanResults());
        list.sort((x, y) -> y.level - x.level);
        if (list.isEmpty()) out.line("لا توجد نتائج. فعّل الواي فاي وخدمة الموقع.");
        for (ScanResult r : list) {
            int f = r.frequency;
            int channel = f == 2484 ? 14 : f < 2484 ? (f - 2407) / 5 : f >= 5955 ? (f - 5950) / 5 : (f - 5000) / 5;
            String band = f < 2500 ? "2.4" : f < 5925 ? "5" : "6";
            out.line("\n" + (r.SSID.isEmpty() ? "(شبكة مخفية)" : r.SSID)
                    + "\nالإشارة: " + r.level + " dBm  القناة: " + channel + "  (" + band + " GHz)"
                    + "\nBSSID: " + r.BSSID
                    + "\nالحماية: " + r.capabilities);
        }
    }
}
