package com.wwgtr.iptools.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds how a site is blocked: DNS, IP, TLS server name or plain HTTP. */
public final class Censor {
    private Censor() {}

    private static final String NEUTRAL = "example.org";

    /** Addresses from an encrypted resolver, which the provider cannot rewrite. */
    private static Set<String> secure(String host) throws IOException {
        IOException last = null;
        for (String url : new String[]{"https://1.1.1.1/dns-query?type=A&name=", "https://8.8.8.8/resolve?type=A&name="}) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url + host).openConnection();
                c.setRequestProperty("Accept", "application/dns-json");
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                StringBuilder b = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String l;
                    while ((l = r.readLine()) != null) b.append(l);
                }
                return addresses(b.toString());
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    static Set<String> addresses(String json) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = Pattern.compile("\"data\"\\s*:\\s*\"(\\d+\\.\\d+\\.\\d+\\.\\d+)\"").matcher(json);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    private static boolean bogus(String ip) {
        return ip.startsWith("0.") || ip.startsWith("127.") || ip.startsWith("10.") || ip.startsWith("192.168.")
                || ip.matches("172\\.(1[6-9]|2\\d|3[01])\\..*");
    }

    private static boolean connects(String ip, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), 5000);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String describe(Tls.Kind k) {
        switch (k) {
            case HELLO: return "رد سليم";
            case ALERT: return "رد من الخادم (تنبيه TLS)";
            case RESET: return "قُطع الاتصال (RST)";
            case TIMEOUT: return "لا رد (إسقاط)";
            case CLOSED: return "أُغلق الاتصال";
            default: return "تعذر الاتصال";
        }
    }

    public static void run(String input, Out out) throws Exception {
        String host = Tools.host(input);
        out.line("فحص: " + host);
        Set<String> real;
        try {
            real = secure(host);
        } catch (IOException e) {
            out.line("\n⚠️ تعذر الوصول إلى DNS المشفر، قد يكون محجوباً. لا يمكن إكمال المقارنة.");
            return;
        }
        if (real.isEmpty()) {
            out.line("\nالنطاق غير موجود أو بلا عنوان IPv4.");
            return;
        }

        List<String> system = new ArrayList<>();
        try {
            for (InetAddress a : InetAddress.getAllByName(host))
                if (a.getAddress().length == 4) system.add(a.getHostAddress());
        } catch (IOException ignored) {
            // no answer from the provider's resolver
        }
        out.line("\n1) DNS\nخادم الشبكة: " + (system.isEmpty() ? "لا جواب" : system) + "\nDNS المشفر: " + real);
        boolean dnsBlocked = system.isEmpty();
        for (String ip : system) dnsBlocked |= bogus(ip);
        out.line(dnsBlocked ? "❌ حجب أو تزوير عبر DNS" : "✅ لا يظهر تزوير واضح (اختلاف العناوين طبيعي في المواقع الكبيرة)");

        String ip = null;
        for (String a : real)
            if (connects(a, 443)) {
                ip = a;
                break;
            }
        out.line("\n2) عنوان IP");
        if (ip == null) {
            out.line("❌ المنفذ 443 لا يستجيب على أي عنوان: حجب IP محتمل، أو الموقع متوقف.");
            return;
        }
        out.line("✅ " + ip + " يقبل الاتصال");

        int withName = 0, attempts = 3;
        Tls.Kind kind = Tls.Kind.CLOSED;
        for (int i = 0; i < attempts && !out.cancelled(); i++) {
            Tls.Result r = Tls.probe(ip, 443, host, Tls.TLS12, Tls.NORMAL);
            kind = r.kind;
            if (r.answered()) withName++;
        }
        Tls.Result neutral = Tls.probe(ip, 443, NEUTRAL, Tls.TLS12, Tls.NORMAL);
        out.line("\n3) اسم الموقع داخل TLS (SNI)\nباسم الموقع: " + describe(kind) + " (" + withName + "/" + attempts + ")"
                + "\nباسم محايد: " + describe(neutral.kind));
        boolean sniBlocked = withName == 0 && neutral.answered();
        out.line(sniBlocked ? "❌ فلترة حسب اسم الموقع (SNI)"
                : withName == attempts ? "✅ لا توجد فلترة SNI" : "⚠️ النتيجة غير حاسمة، أعد الفحص");

        out.line("\n4) HTTP العادي");
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, 80), 5000);
            s.setSoTimeout(5000);
            s.getOutputStream().write(("GET / HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
            String status = r.readLine(), line, location = "";
            while ((line = r.readLine()) != null && !line.isEmpty())
                if (line.toLowerCase(Locale.US).startsWith("location:")) location = line.substring(9).trim();
            out.line("الرد: " + status + (location.isEmpty() ? "" : "\nيحوّل إلى: " + location));
        } catch (IOException e) {
            out.line("لا رد على المنفذ 80");
        }
        out.line("\nالخلاصة: " + (dnsBlocked ? "محجوب عبر DNS. الحل: فعّل DNS المشفر."
                : sniBlocked ? "محجوب بفلترة SNI. تغيير DNS لا يكفي."
                : "لم يظهر حجب في هذه الاختبارات."));
    }

    /** Compares download speed from unrelated providers to spot a slowed service. */
    public static void throttle(Out out) {
        String[][] sources = {{"Cloudflare", "https://speed.cloudflare.com/__down?bytes=10000000"},
                {"Hetzner", "https://fsn1-speed.hetzner.com/100MB.bin"},
                {"OVH", "https://proof.ovh.net/files/100Mb.dat"},
                {"Tele2", "http://speedtest.tele2.net/100MB.zip"}};
        out.line("\nمقارنة سرعة التنزيل من مزودين مختلفين:");
        for (String[] src : sources) {
            if (out.cancelled()) return;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(src[1]).openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                long bytes = 0, start = System.nanoTime();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[65536];
                    int n;
                    while (System.nanoTime() - start < 5_000_000_000L && (n = in.read(buf)) > 0) bytes += n;
                } finally {
                    c.disconnect();
                }
                out.line(src[0] + ": " + String.format(Locale.US, "%.1f Mbps",
                        bytes * 8000.0 / (System.nanoTime() - start)));
            } catch (IOException e) {
                out.line(src[0] + ": تعذر الاتصال");
            }
        }
        out.line("فرق كبير ومتكرر قد يعني تبطيئاً، لكن بُعد الخادم يؤثر أيضاً.");
    }
}
