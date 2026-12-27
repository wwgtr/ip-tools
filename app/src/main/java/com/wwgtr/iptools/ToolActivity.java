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
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.wwgtr.iptools.core.AdminScan;
import com.wwgtr.iptools.core.Censor;
import com.wwgtr.iptools.core.Lag;
import com.wwgtr.iptools.core.LineStats;
import com.wwgtr.iptools.core.TlsAudit;
import com.wwgtr.iptools.core.IpMath;
import com.wwgtr.iptools.core.Net;
import com.wwgtr.iptools.core.Out;
import com.wwgtr.iptools.core.Tools;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ToolActivity extends Activity {
    private Tool tool;
    private EditText input, extra;
    private ResultsView output;
    private boolean asked;
    // one thread, so commands run in the order they were requested
    private static final ExecutorService SHELL_QUEUE = Executors.newSingleThreadExecutor();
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
        icon.setImageResource(tool.icon());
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
        Button share = button("مشاركة", Ui.CARD, Ui.TEXT);
        share.setOnClickListener(v -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT, output.text()), tool.title)));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, Ui.dp(this, 50), 1);
        sp.setMarginStart(Ui.dp(this, 10));
        buttons.addView(share, sp);
        root.addView(buttons, Ui.params(this, -1, -2, 14));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(tool.color));
        progress.setVisibility(View.INVISIBLE);
        root.addView(progress, Ui.params(this, -1, Ui.dp(this, 8), 6));

        List<Actions.Action> actions = Actions.of(this, tool);
        if (!actions.isEmpty()) {
            LinearLayout box = Ui.column(this);
            for (Actions.Action action : actions) {
                Button b = button(action.label, Ui.CARD, Ui.ACCENT);
                b.setTextSize(14);
                b.setOnClickListener(v -> action.run.run());
                box.addView(b, Ui.params(this, -1, Ui.dp(this, 46), 6));
            }
            ScrollView holder = new ScrollView(this);
            holder.addView(box);
            // many buttons scroll inside their own area so results stay visible
            root.addView(holder, Ui.params(this, -1, actions.size() > 4 ? Ui.dp(this, 260) : -2, 4));
        }

        if (tool == Tool.PING || tool == Tool.SPEED || tool == Tool.SIGNAL || tool == Tool.LAG) {
            graph = new PingGraph(this, tool == Tool.PING || tool == Tool.LAG ? "ms" : tool == Tool.SPEED ? "Mbps" : "%");
            graph.setBackground(Ui.box(this, Ui.CARD, 16));
            root.addView(graph, Ui.params(this, -1, Ui.dp(this, 130), 6));
        }
        output = new ResultsView(this);
        root.addView(output, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (tool == Tool.ROUTER) openRouter();
        else if (tool == Tool.INFO || tool == Tool.HISTORY || tool == Tool.LINE || tool == Tool.SHIZUKU
                || (tool == Tool.MONITOR && !MonitorJob.sites(this).isEmpty())) begin();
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

    String value() {
        return input == null ? "" : input.getText().toString().trim();
    }

    String extraValue() {
        return extra == null ? "" : extra.getText().toString();
    }

    void setOptions(String options) {
        extra.setText(options);
    }

    void show(String text) {
        output.add(text);
    }

    /** Runs one Shizuku command and shows its answer. */
    void shell(String... command) {
        SHELL_QUEUE.execute(() -> {
            String result;
            try {
                String r = Shell.run(this, command).trim();
                result = r.isEmpty() ? "✅ تم" : r;
            } catch (Exception e) {
                result = "خطأ: " + e.getMessage();
            }
            String text = result;
            runOnUiThread(() -> output.add(text));
        });
    }

    void begin() {
        if ((tool == Tool.WIFI || tool == Tool.MOBILE || tool == Tool.SIGNAL || tool == Tool.CHECKUP
                || tool == Tool.HISTORY)
                && !Diag.location(this) && !asked) {
            asked = true;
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
        if (code == 1) for (int r : results) {
            if (r == PackageManager.PERMISSION_GRANTED) {
                begin();
                return;
            }
        }
        if (code != 1) return;
        if (tool == Tool.CHECKUP || tool == Tool.HISTORY) begin();
        else { output.clear(); output.add("يتطلب هذا الفحص إذن الموقع."); }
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
                if (job != this) return;
                if (tool == Tool.NMAP) output.console(text);
                else output.add(text);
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
            case LAN:
            case ADMIN: {
                NetInfo n = NetInfo.read(this);
                if (n.localIp == null || !(n.type.equals("Wi-Fi") || n.type.equals("إيثرنت")))
                    out.line("اتصل بشبكة Wi-Fi أولاً (وأوقف VPN).");
                else if (tool == Tool.LAN) Diag.lan(this, n, out);
                else AdminScan.scan(n.localIp, n.prefix, out);
                break;
            }
            case WIFI:
                Diag.wifi(this, out);
                break;
            case SIGNAL:
                Diag.signal(this, out);
                break;
            case CHECKUP:
                Diag.checkup(this, out);
                break;
            case NMAP:
                Nmap.run(this, a, b, out);
                break;
            case DEEP: {
                NetInfo n = NetInfo.read(this);
                if (n.localIp == null || !(n.type.equals("Wi-Fi") || n.type.equals("إيثرنت")))
                    out.line("اتصل بشبكة Wi-Fi أولاً (وأوقف VPN).");
                else Deep.run(this, n, a, out);
                break;
            }
            case CENSOR:
                Censor.run(a, out);
                Censor.throttle(out);
                break;
            case LINE: {
                out.line(LineService.running ? "🟢 المراقبة تعمل" : "⚪ المراقبة متوقفة");
                LineStats s = LineStats.of(LineService.rows(this));
                out.line("\n" + String.join("\n", s.summary()));
                if (!s.hours().isEmpty()) out.line("\n" + String.join("\n", s.hours()));
                if (!s.outageList.isEmpty()) out.line("\n" + String.join("\n", s.outageList));
                break;
            }
            case LAG:
                Lag.run(a, out);
                break;
            case TLSAUDIT:
                TlsAudit.run(a, out);
                break;
            case SPEED:
                Net.speed(out);
                break;
            case MTU:
                Net.mtu(a, out);
                break;
            case DNSBENCH:
                Net.dnsBench(NetInfo.read(this).firstDns, out);
                break;
            case HISTORY:
                Extras.record(this);
                Extras.history(this, out);
                break;
            case MOBILE:
                if (Diag.location(this)) Extras.mobile(this, out);
                break;
            case USAGE:
                if (Extras.usageAllowed(this)) Extras.usage(this, out);
                else out.line("اضغط «منح إذن الاستخدام» وفعّل التطبيق، ثم اضغط ابدأ.");
                break;
            case DISCOVER:
                Net.discover(out);
                break;
            case UPNP:
                Net.upnp(out);
                break;
            case EXPIRY:
                Net.expiry(a, out);
                break;
            case MAIL:
                Net.mail(NetInfo.read(this).firstDns, a, out);
                break;
            case MONITOR: {
                if (!a.isEmpty()) out.line(MonitorJob.check(a, new StringBuilder()));
                else for (String site : MonitorJob.sites(this))
                    out.line("\n" + MonitorJob.check(site, new StringBuilder()));
                break;
            }
            case LEAK: {
                NetInfo n = NetInfo.read(this);
                Net.leak(n.firstDns, n.type.equals("VPN"), out);
                break;
            }
            case QR:
                out.line("اكتب الاسم وكلمة المرور ثم اضغط «إنشاء رمز QR».");
                break;
            case SHIZUKU:
                out.line((Shell.running() ? "✅ خدمة Shizuku تعمل" : "❌ خدمة Shizuku متوقفة")
                        + "\n" + (Shell.granted() ? "✅ الإذن ممنوح" : "❌ الإذن غير ممنوح"));
                out.line("\nخطوات التشغيل (أندرويد 11 فما فوق، بدون روت):\n1. ثبّت تطبيق Shizuku."
                        + "\n2. فعّل خيارات المطور ثم «تصحيح الأخطاء اللاسلكي» وأنت متصل بالواي فاي."
                        + "\n3. في Shizuku اختر الإقران، وأدخل رمز الإقران من إعدادات تصحيح الأخطاء."
                        + "\n4. اضغط «بدء» في Shizuku."
                        + "\n5. ارجع هنا واضغط «طلب الإذن»."
                        + "\n\nيجب إعادة بدء Shizuku بعد كل إعادة تشغيل للهاتف.");
                break;
            case SAVED:
                out.line(Shell.run(this, "cmd", "wifi", "list-networks"));
                break;
            case CONNS:
                Extras.connections(this, out);
                break;
            case FIREWALL:
                Shell.run(this, "true");
                out.line("التطبيقات المحجوبة: " + Actions.blocked(this)
                        + "\nيتطلب أندرويد 11 فما فوق، ويزول الحجب بعد إعادة تشغيل الهاتف.");
                break;
            case CONTROL:
                Shell.run(this, "true");
                out.line("Shizuku جاهز. اختر من الأزرار.");
                break;
            case SYSTEM:
                for (String[] cmd : new String[][]{{"cmd", "wifi", "status"}, {"ip", "addr"},
                        {"ip", "route", "show", "table", "all"}, {"ip", "neigh"}}) {
                    out.line("\n" + String.join(" ", cmd) + ":");
                    out.line(Shell.run(this, cmd));
                }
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
}
