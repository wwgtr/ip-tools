package com.wwgtr.iptools;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.wwgtr.iptools.core.AdminScan;
import com.wwgtr.iptools.core.IpMath;
import com.wwgtr.iptools.core.Out;
import com.wwgtr.iptools.core.Tools;

import java.util.ArrayList;
import java.util.List;

public class ToolActivity extends Activity {
    private Tool tool;
    private EditText input, extra;
    private ResultsView output;
    private ProgressBar progress;
    private Button start;
    private PingGraph graph;
    private volatile Job job;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        tool = Tool.valueOf(getIntent().getStringExtra("tool"));

        LinearLayout root = Ui.column(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = Ui.dp(this, 16);
        root.setPadding(pad, pad, pad, pad);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(tool.icon);
        icon.setImageTintList(ColorStateList.valueOf(tool.color));
        icon.setBackground(Ui.box(this, (tool.color & 0x00FFFFFF) | 0x26000000, 14));
        int inner = Ui.dp(this, 10);
        icon.setPadding(inner, inner, inner, inner);
        header.addView(icon, Ui.dp(this, 46), Ui.dp(this, 46));
        TextView title = Ui.text(this, tool.title, 20, Ui.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPaddingRelative(Ui.dp(this, 12), 0, 0, 0);
        header.addView(title);
        root.addView(header);

        if (tool.hint != null) input = field(root, tool.hint);
        if (tool.extra != null) extra = field(root, tool.extra);

        LinearLayout buttons = new LinearLayout(this);
        start = button("ابدأ", Ui.ACCENT, Ui.BG);
        start.setOnClickListener(v -> {
            if (job != null) stop();
            else begin();
        });
        buttons.addView(start, new LinearLayout.LayoutParams(0, Ui.dp(this, 50), 2));
        Button copy = button("نسخ", Ui.CARD, Ui.TEXT);
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText(tool.title, output.text()));
            Toast.makeText(this, "تم النسخ", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, Ui.dp(this, 50), 1);
        cp.setMarginStart(Ui.dp(this, 10));
        buttons.addView(copy, cp);
        root.addView(buttons, Ui.params(this, -1, -2, 14));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(tool.color));
        progress.setVisibility(View.INVISIBLE);
        root.addView(progress, Ui.params(this, -1, Ui.dp(this, 8), 6));

        if (tool == Tool.PING) {
            graph = new PingGraph(this);
            graph.setBackground(Ui.box(this, Ui.CARD, 16));
            root.addView(graph, Ui.params(this, -1, Ui.dp(this, 130), 6));
        }
        output = new ResultsView(this);
        root.addView(output, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (tool == Tool.ROUTER) openRouter();
        else if (tool == Tool.INFO) begin();
    }

    private Button button(String label, int background, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setTextColor(color);
        b.setStateListAnimator(null);
        b.setBackground(Ui.touchable(this, Ui.box(this, background, 14)));
        return b;
    }

    private EditText field(LinearLayout root, String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.MUTED);
        e.setTextSize(15);
        e.setBackground(Ui.box(this, Ui.CARD, 14));
        int pad = Ui.dp(this, 14);
        e.setPadding(pad, pad, pad, pad);
        root.addView(e, Ui.params(this, -1, -2, 12));
        return e;
    }

    private void openRouter() {
        String gw = NetInfo.read(this).gateway;
        if (gw == null) {
            { output.clear(); output.add("لا توجد بوابة. اتصل بشبكة Wi-Fi أولاً."); }
            return;
        }
        output.add("البوابة: " + gw);
        start.setText("فتح صفحة الراوتر");
        start.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://" + gw)));
            } catch (android.content.ActivityNotFoundException e) {
                { output.clear(); output.add("لا يوجد متصفح."); }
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
        output.clear();
        if (graph != null) graph.clear();
        start.setText("إيقاف");
        progress.setVisibility(View.VISIBLE);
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
        { output.clear(); output.add("يتطلب فحص الواي فاي إذن الموقع."); }
    }

    private void stop() {
        Job j = job;
        job = null;
        if (j != null) j.thread.interrupt();
        start.setText("ابدأ");
        if (progress != null) progress.setVisibility(View.INVISIBLE);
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
                if (job == this) output.add(text);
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
            case ADMIN: {
                NetInfo n = NetInfo.read(this);
                if (n.localIp == null || !(n.type.equals("Wi-Fi") || n.type.equals("إيثرنت")))
                    out.line("اتصل بشبكة Wi-Fi أولاً (وأوقف VPN).");
                else AdminScan.scan(n.localIp, n.prefix, out);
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
