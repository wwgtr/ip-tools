package com.wwgtr.iptools.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Internet measurements and discovery. */
public final class Net {
    private Net() {}

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) NetTools");
        return c;
    }

    private static String mbps(long bytes, long nanos) {
        return String.format(Locale.US, "%.1f Mbps", bytes * 8000.0 / Math.max(nanos, 1));
    }

    public static void speed(Out out) throws Exception {
        float total = 0;
        for (int i = 0; i < 5; i++) {
            long t = System.nanoTime();
            HttpURLConnection c = open("https://speed.cloudflare.com/__down?bytes=0");
            try (InputStream in = c.getInputStream()) {
                while (in.read() >= 0) { /* drain */ }
            }
            total += (System.nanoTime() - t) / 1e6f;
        }
        out.line("زمن الاستجابة: " + Math.round(total / 5) + " ms");

        byte[] buf = new byte[65536];
        long bytes = 0, start = System.nanoTime(), last = start, lastBytes = 0;
        while (System.nanoTime() - start < 8_000_000_000L && !out.cancelled()) {
            HttpURLConnection c = open("https://speed.cloudflare.com/__down?bytes=10000000");
            try (InputStream in = c.getInputStream()) {
                int n;
                while ((n = in.read(buf)) > 0 && !out.cancelled()) {
                    bytes += n;
                    long now = System.nanoTime();
                    if (now - last > 250_000_000L) {
                        out.sample((bytes - lastBytes) * 8000f / (now - last));
                        last = now;
                        lastBytes = bytes;
                    }
                    if (now - start > 8_000_000_000L) break;
                }
            } finally {
                c.disconnect();
            }
        }
        out.line("سرعة التنزيل: " + mbps(bytes, System.nanoTime() - start));

        bytes = 0;
        start = System.nanoTime();
        byte[] chunk = new byte[1_000_000];
        while (System.nanoTime() - start < 8_000_000_000L && !out.cancelled()) {
            HttpURLConnection c = open("https://speed.cloudflare.com/__up");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(chunk.length);
            try (OutputStream o = c.getOutputStream()) {
                o.write(chunk);
            }
            if (c.getResponseCode() != 200) throw new IOException("رفض خادم الفحص الرفع: " + c.getResponseCode());
            c.disconnect();
            bytes += chunk.length;
        }
        out.line("سرعة الرفع: " + mbps(bytes, System.nanoTime() - start));
    }

    public static void dnsBench(String system, Out out) throws Exception {
        String[][] servers = {{"خادم شبكتك", system}, {"Cloudflare", "1.1.1.1"}, {"Google", "8.8.8.8"},
                {"Quad9", "9.9.9.9"}, {"OpenDNS", "208.67.222.222"}, {"AdGuard", "94.140.14.14"}};
        String[] names = {"google.com", "youtube.com", "wikipedia.org", "github.com", "amazon.com"};
        String best = null;
        long bestTime = Long.MAX_VALUE;
        for (String[] s : servers) {
            if (out.cancelled()) return;
            long sum = 0;
            int ok = 0;
            for (String n : names) {
                long t = System.nanoTime();
                try {
                    Dns.query(s[1], n, 1);
                    sum += (System.nanoTime() - t) / 1_000_000;
                    ok++;
                } catch (IOException ignored) {
                    // counted as a failure
                }
            }
            out.line(s[0] + ": " + (ok == 0 ? "لا يستجيب" : sum / ok + " ms  (" + ok + "/" + names.length + ")"));
            if (ok == names.length && sum / ok < bestTime) {
                bestTime = sum / ok;
                best = s[0] + " " + s[1];
            }
        }
        if (best != null) out.line("\nالأسرع: " + best);
    }

    public static void mtu(String input, Out out) throws Exception {
        String host = Tools.host(input.isEmpty() ? "1.1.1.1" : input);
        String ip = InetAddress.getByName(host).getHostAddress();
        int low = 500, high = 1472, best = -1;
        while (low <= high && !out.cancelled()) {
            int mid = (low + high) / 2;
            Process p = new ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "2", "-M", "do",
                    "-s", String.valueOf(mid), ip).redirectErrorStream(true).start();
            try (InputStream in = p.getInputStream()) {
                while (in.read() >= 0) { /* drain */ }
            }
            boolean ok = p.waitFor() == 0;
            out.line("حجم " + (mid + 28) + " : " + (ok ? "يمر" : "لا يمر"));
            if (ok) {
                best = mid;
                low = mid + 1;
            } else high = mid - 1;
        }
        out.line(best < 0 ? "\nتعذر القياس، قد يكون الهدف يحجب Ping." : "\nأفضل MTU: " + (best + 28));
    }

    public static void mail(String server, String input, Out out) throws Exception {
        String domain = Tools.host(input);
        boolean spf = false, dmarc = false;
        for (String s : Dns.query(server, domain, 16))
            if (s.contains("v=spf1")) {
                spf = true;
                out.line(s);
            }
        try {
            for (String s : Dns.query(server, "_dmarc." + domain, 16))
                if (s.contains("v=DMARC1")) {
                    dmarc = true;
                    out.line(s);
                }
        } catch (IOException ignored) {
            // no DMARC name
        }
        out.line(spf ? "✅ سجل SPF موجود" : "⚠️ لا يوجد سجل SPF");
        out.line(dmarc ? "✅ سجل DMARC موجود" : "⚠️ لا يوجد سجل DMARC، يمكن انتحال بريد النطاق");
    }

    /** Sends one multicast query and collects the answers for three seconds. */
    private static void multicast(String group, int port, byte[] query, Out out, Set<String> seen, boolean ssdp)
            throws IOException {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(3000);
            s.send(new DatagramPacket(query, query.length, InetAddress.getByName(group), port));
            long end = System.currentTimeMillis() + 3000;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < end && !out.cancelled()) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    break;
                }
                String ip = p.getAddress().getHostAddress();
                String info = "";
                if (ssdp) {
                    Matcher m = Pattern.compile("(?im)^server:\\s*(.+)$")
                            .matcher(new String(buf, 0, p.getLength(), StandardCharsets.UTF_8));
                    if (m.find()) info = m.group(1).trim();
                }
                if (seen.add(ip + info)) out.line("\n" + ip + (info.isEmpty() ? "" : "\nالنوع: " + info));
            }
        }
    }

    public static void discover(Out out) throws Exception {
        out.line("أجهزة UPnP (تلفزيونات، راوتر، مشغلات):");
        String m = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n";
        multicast("239.255.255.250", 1900, m.getBytes(StandardCharsets.US_ASCII), out, new HashSet<>(), true);
        out.line("\nأجهزة mDNS (طابعات، أجهزة ذكية):");
        multicast("224.0.0.251", 5353, Dns.build(0, "_services._dns-sd._udp.local", 12), out, new HashSet<>(), false);
        out.line("\nانتهى الاكتشاف.");
    }

    private static String text(HttpURLConnection c) throws IOException {
        try (InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while (in != null && (n = in.read(buf)) > 0 && b.size() < 200_000) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + ">([^<]*)</" + name + ">").matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    /** Lists the ports the router forwards to the internet through UPnP. */
    public static void upnp(Out out) throws Exception {
        String location = null;
        byte[] q = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\n"
                + "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(3000);
            s.send(new DatagramPacket(q, q.length, InetAddress.getByName("239.255.255.250"), 1900));
            byte[] buf = new byte[4096];
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            s.receive(p);
            Matcher m = Pattern.compile("(?im)^location:\\s*(\\S+)")
                    .matcher(new String(buf, 0, p.getLength(), StandardCharsets.UTF_8));
            if (m.find()) location = m.group(1);
        } catch (SocketTimeoutException e) {
            out.line("✅ الراوتر لا يرد على UPnP (معطل غالباً).");
            return;
        }
        if (location == null) throw new IOException("رد UPnP غير مفهوم");
        String xml = text(open(location));
        Matcher m = Pattern.compile("(?s)<serviceType>(urn:schemas-upnp-org:service:WAN(?:IP|PPP)Connection:\\d)</serviceType>"
                + ".*?<controlURL>([^<]+)</controlURL>").matcher(xml);
        if (!m.find()) throw new IOException("الراوتر لا يعرض خدمة المنافذ");
        String service = m.group(1);
        String control = new URL(new URL(location), m.group(2)).toString();
        out.line("⚠️ UPnP مفعل في الراوتر");
        int count = 0;
        for (; count < 64 && !out.cancelled(); count++) {
            String body = "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                    + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                    + "<u:GetGenericPortMappingEntry xmlns:u=\"" + service + "\"><NewPortMappingIndex>" + count
                    + "</NewPortMappingIndex></u:GetGenericPortMappingEntry></s:Body></s:Envelope>";
            HttpURLConnection c = open(control);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
            c.setRequestProperty("SOAPAction", "\"" + service + "#GetGenericPortMappingEntry\"");
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() != 200) break;
            String r = text(c);
            out.line("\nالمنفذ الخارجي: " + tag(r, "NewExternalPort") + " " + tag(r, "NewProtocol")
                    + "\nإلى: " + tag(r, "NewInternalClient") + ":" + tag(r, "NewInternalPort")
                    + "\nالوصف: " + tag(r, "NewPortMappingDescription"));
        }
        out.line("\nالمنافذ المفتوحة تلقائياً: " + count);
    }

    /** Which resolver and public address the outside world sees. */
    public static void leak(String server, boolean vpn, Out out) throws Exception {
        out.line("VPN: " + (vpn ? "متصل" : "غير متصل"));
        out.line("IP العام: " + tag("<v>" + Tools.httpGet("https://api.ipify.org") + "</v>", "v"));
        for (String s : Dns.query(server, "o-o.myaddr.l.google.com", 16)) out.line("محلل DNS الظاهر: " + s);
        out.line("\nإذا كان VPN متصلاً وظهر عنوان المحلل تابعاً لمزود الإنترنت فقد يوجد تسرب DNS.");
    }

    public static void expiry(String input, Out out) throws Exception {
        String domain = Tools.host(input);
        StringBuilder whois = new StringBuilder();
        Tools.whois(domain, new Out() {
            public void line(String s) {
                whois.append(s).append('\n');
            }

            public boolean cancelled() {
                return out.cancelled();
            }
        });
        Matcher m = Pattern.compile("(?i)(?:expiry date|expiration date|paid-till|expires?)\\s*:?\\s*(\\d{4}-\\d{2}-\\d{2})")
                .matcher(whois);
        if (m.find()) out.line("انتهاء النطاق: " + m.group(1) + "  (بعد " + days(m.group(1)) + " يوم)");
        else out.line("انتهاء النطاق: غير متوفر في Whois");
        try {
            javax.net.ssl.HttpsURLConnection c = (javax.net.ssl.HttpsURLConnection) open("https://" + domain);
            c.connect();
            java.security.cert.X509Certificate x =
                    (java.security.cert.X509Certificate) c.getServerCertificates()[0];
            long left = (x.getNotAfter().getTime() - System.currentTimeMillis()) / 86_400_000L;
            out.line("انتهاء شهادة SSL: بعد " + left + " يوم");
            c.disconnect();
        } catch (IOException e) {
            out.line("⚠️ مشكلة في HTTPS: " + e.getMessage());
        }
    }

    private static long days(String date) throws java.text.ParseException {
        return (new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date).getTime()
                - System.currentTimeMillis()) / 86_400_000L;
    }
}
