package com.wwgtr.iptools;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import com.wwgtr.iptools.core.Dns;
import com.wwgtr.iptools.core.Out;
import com.wwgtr.iptools.core.Tools;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wi-Fi analysis, the full network check and the LAN device list. */
final class Diag {
    private Diag() {}

    static boolean location(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    static WifiInfo info(Context c) {
        return c.getApplicationContext().getSystemService(WifiManager.class).getConnectionInfo();
    }

    static int channel(int f) {
        return f == 2484 ? 14 : f < 2484 ? (f - 2407) / 5 : f >= 5955 ? (f - 5950) / 5 : (f - 5000) / 5;
    }

    private static boolean weak(String caps) {
        boolean protectedNet = caps.contains("WPA") || caps.contains("RSN") || caps.contains("SAE")
                || caps.contains("OWE");
        return !protectedNet;
    }

    @SuppressWarnings("deprecation")
    static List<ScanResult> scan(Context c) throws InterruptedException {
        WifiManager wm = c.getApplicationContext().getSystemService(WifiManager.class);
        wm.startScan();
        Thread.sleep(3000);
        List<ScanResult> list = new ArrayList<>(wm.getScanResults());
        list.sort((x, y) -> y.level - x.level);
        return list;
    }

    static void wifi(Context c, Out out) throws InterruptedException {
        out.line("جارٍ الفحص...");
        List<ScanResult> list = scan(c);
        if (list.isEmpty()) {
            out.line("لا توجد نتائج. فعّل الواي فاي وخدمة الموقع.");
            return;
        }
        int hidden = 0;
        Map<String, Set<Boolean>> security = new HashMap<>();
        int[] load = new int[15];
        for (ScanResult r : list) {
            if (r.SSID.isEmpty()) hidden++;
            else security.computeIfAbsent(r.SSID, k -> new HashSet<>()).add(weak(r.capabilities));
            // a 2.4 GHz network also disturbs the four channels on each side
            if (r.frequency < 2500)
                for (int i = 1; i <= 13; i++) if (Math.abs(i - channel(r.frequency)) < 5) load[i]++;
        }
        int best = 1;
        for (int ch : new int[]{6, 11}) if (load[ch] < load[best]) best = ch;
        out.line("\nعدد الشبكات: " + list.size() + "\nالشبكات المخفية: " + hidden
                + "\nأفضل قناة 2.4GHz: " + best
                + "\nالزحمة على 1 / 6 / 11: " + load[1] + " / " + load[6] + " / " + load[11]);
        for (Map.Entry<String, Set<Boolean>> e : security.entrySet())
            if (e.getValue().size() > 1)
                out.line("\n⚠️ الشبكة «" + e.getKey() + "» تظهر محمية ومفتوحة معاً، قد تكون إحداهما مزيفة");
        for (ScanResult r : list) {
            String band = r.frequency < 2500 ? "2.4" : r.frequency < 5925 ? "5" : "6";
            int bars = Math.max(1, Math.min(5, (r.level + 100) / 10));
            out.line("\n" + (r.SSID.isEmpty() ? "🔒 شبكة مخفية" : r.SSID)
                    + "\nالإشارة: " + "▮▮▮▮▮".substring(0, bars) + "▯▯▯▯▯".substring(bars) + " " + r.level + " dBm"
                    + "\nالقناة: " + channel(r.frequency) + " (" + band + " GHz)"
                    + "\nBSSID: " + r.BSSID
                    + "\nالحماية: " + r.capabilities
                    + (weak(r.capabilities) ? "\n⚠️ شبكة مفتوحة أو تشفير ضعيف" : "")
                    + (r.capabilities.contains("WPS") ? "\n⚠️ خاصية WPS مفعلة" : ""));
        }
    }

    static void signal(Context c, Out out) throws InterruptedException {
        out.line("تحرك في المكان وراقب الرسم. الأعلى أفضل.");
        int n = 0;
        while (!out.cancelled()) {
            int rssi = info(c).getRssi();
            out.sample(rssi <= -127 ? -1 : Math.max(1, rssi + 100));
            if (n++ % 5 == 0)
                out.line(rssi <= -127 ? "غير متصل بالواي فاي" : "الإشارة: " + rssi + " dBm");
            Thread.sleep(1000);
        }
    }

    private static boolean port(String ip, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), 700);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static final class Ping {
        int loss = 100;
        float avg, jitter;
    }

    private static Ping ping(String ip, Out out) throws Exception {
        List<Float> times = new ArrayList<>();
        int[] sent = {0};
        Tools.ping(ip, 5, new Out() {
            public void line(String s) {
            }

            public void sample(float ms) {
                sent[0]++;
                if (ms >= 0) times.add(ms);
            }

            public boolean cancelled() {
                return out.cancelled();
            }
        });
        Ping p = new Ping();
        if (sent[0] > 0) p.loss = 100 * (sent[0] - times.size()) / sent[0];
        for (int i = 0; i < times.size(); i++) {
            p.avg += times.get(i) / times.size();
            if (i > 0) p.jitter += Math.abs(times.get(i) - times.get(i - 1)) / (times.size() - 1);
        }
        return p;
    }

    static void checkup(Context c, Out out) throws Exception {
        NetInfo n = NetInfo.read(c);
        if (n.type.equals("غير متصل")) {
            out.line("❌ لا يوجد اتصال. فعّل الواي فاي أو البيانات.");
            return;
        }
        int warnings = 0;
        out.line("✅ متصل عبر " + n.type);
        if (n.gateway != null && n.type.equals("Wi-Fi")) {
            Ping p = ping(n.gateway, out);
            if (p.loss == 100) out.line("\nالراوتر لا يرد على Ping");
            else if (p.loss > 0 || p.avg > 30) {
                warnings++;
                out.line("\n⚠️ الوصلة مع الراوتر ضعيفة (" + Math.round(p.avg) + " ms، فقدان " + p.loss
                        + "%). الحل: اقترب من الراوتر أو غيّر القناة.");
            } else out.line("\n✅ الوصلة مع الراوتر ممتازة (" + Math.round(p.avg) + " ms)");
        }
        Ping p = ping("1.1.1.1", out);
        if (p.loss == 100) out.line("\nالإنترنت لا يرد على Ping (قد يكون محجوباً)");
        else if (p.loss > 0 || p.avg > 150 || p.jitter > 30) {
            warnings++;
            out.line("\n⚠️ الاتصال غير مستقر: " + Math.round(p.avg) + " ms، تذبذب " + Math.round(p.jitter)
                    + " ms، فقدان " + p.loss + "%. إذا كان الراوتر سليماً فالمشكلة من المزود.");
        } else out.line("\n✅ الإنترنت مستقر: " + Math.round(p.avg) + " ms، تذبذب " + Math.round(p.jitter) + " ms");

        try {
            HttpURLConnection h = (HttpURLConnection)
                    new URL("http://connectivitycheck.gstatic.com/generate_204").openConnection();
            h.setConnectTimeout(5000);
            h.setReadTimeout(5000);
            h.setInstanceFollowRedirects(false);
            if (h.getResponseCode() == 204) out.line("\n✅ لا توجد صفحة تسجيل دخول تعترض الاتصال");
            else {
                warnings++;
                out.line("\n⚠️ الشبكة تعترض التصفح (صفحة دخول). افتح المتصفح وسجل الدخول.");
            }
            h.disconnect();
        } catch (IOException e) {
            warnings++;
            out.line("\n❌ لا يمكن الوصول للإنترنت");
        }

        try {
            boolean ok = false;
            for (InetAddress a : InetAddress.getAllByName("one.one.one.one"))
                ok |= a.getHostAddress().equals("1.1.1.1") || a.getHostAddress().equals("1.0.0.1")
                        || a.getHostAddress().startsWith("2606:4700");
            boolean fake;
            try {
                InetAddress.getByName("check-" + System.nanoTime() + ".com");
                fake = true;
            } catch (UnknownHostException e) {
                fake = false;
            }
            if (ok && !fake) out.line("\n✅ ردود DNS طبيعية");
            else {
                warnings++;
                out.line("\n⚠️ خادم DNS يعطي ردوداً غير متوقعة (احتمال تلاعب). الحل: فعّل DNS الخاص بعنوان one.one.one.one");
            }
        } catch (UnknownHostException e) {
            warnings++;
            out.line("\n❌ DNS لا يعمل");
        }

        try {
            for (String url : new String[]{"https://www.google.com", "https://www.cloudflare.com"}) {
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setConnectTimeout(5000);
                h.setReadTimeout(5000);
                h.getResponseCode();
                h.disconnect();
            }
            out.line("\n✅ شهادات HTTPS سليمة");
        } catch (javax.net.ssl.SSLException e) {
            warnings++;
            out.line("\n❌ شهادة HTTPS غير موثوقة، قد يوجد اعتراض للاتصال");
        } catch (IOException e) {
            out.line("\nتعذر فحص HTTPS");
        }

        if (n.gateway != null && n.type.equals("Wi-Fi")) {
            if (port(n.gateway, 23)) {
                warnings++;
                out.line("\n⚠️ منفذ Telnet مفتوح في الراوتر. عطّله من إعداداته.");
            }
            if (port(n.gateway, 21)) {
                warnings++;
                out.line("\n⚠️ منفذ FTP مفتوح في الراوتر. عطّله إن لم تكن تستخدمه.");
            }
            if (location(c)) {
                String bssid = info(c).getBSSID();
                for (ScanResult r : scan(c)) {
                    if (!r.BSSID.equals(bssid)) continue;
                    if (weak(r.capabilities)) {
                        warnings++;
                        out.line("\n❌ شبكتك مفتوحة أو تشفيرها ضعيف. استخدم WPA2 أو WPA3.");
                    } else if (r.capabilities.contains("WPS")) {
                        warnings++;
                        out.line("\n⚠️ خاصية WPS مفعلة في الراوتر. عطّلها.");
                    } else out.line("\n✅ تشفير الواي فاي جيد");
                }
            } else out.line("\nلم يُفحص تشفير الواي فاي: امنح إذن الموقع من «محلل الواي فاي».");
        }
        out.line("\nالنتيجة: " + (warnings == 0 ? "✅ الشبكة سليمة" : "عدد الملاحظات " + warnings));
    }

    /** Scans the LAN, adds MAC addresses through Shizuku and marks devices not seen before. */
    static void lan(Context c, NetInfo n, Out out) throws Exception {
        SharedPreferences prefs = c.getSharedPreferences("devices", 0);
        String key = info(c).getSSID() + "@" + n.gateway;
        Set<String> known = new HashSet<>(prefs.getStringSet(key, new HashSet<>()));
        boolean first = known.isEmpty();
        List<String> found = new ArrayList<>();
        Tools.lanScan(n.localIp, n.prefix, new Out() {
            public void line(String s) {
                if (s.matches("(?s)\\d+\\.\\d+\\..*"))
                    synchronized (found) {
                        found.add(s);
                    }
                else out.line(s);
            }

            public boolean cancelled() {
                return out.cancelled();
            }
        });
        Map<String, String> macs = new HashMap<>();
        if (Shell.granted()) {
            Matcher m = Pattern.compile("(?m)^(\\S+) .*lladdr (\\S+)").matcher(Shell.run(c, "ip", "neigh", "show"));
            while (m.find()) macs.put(m.group(1), m.group(2).toUpperCase());
        }
        int fresh = 0;
        for (String s : found) {
            String ip = s.split(" ")[0];
            String id = macs.containsKey(ip) ? macs.get(ip) : ip;
            boolean isNew = !first && !known.contains(id) && !ip.equals(n.localIp);
            if (isNew) fresh++;
            known.add(id);
            out.line("\n" + s + (macs.containsKey(ip) ? "\nMAC: " + macs.get(ip) : "")
                    + (isNew ? "\n🆕 جهاز جديد لم يظهر سابقاً" : ""));
        }
        prefs.edit().putStringSet(key, known).apply();
        out.line("\nالأجهزة الجديدة: " + fresh + (first ? " (أول فحص، تم حفظ الأجهزة)" : ""));
        if (!Shell.granted()) out.line("لعرض عناوين MAC فعّل Shizuku.");
    }
}
