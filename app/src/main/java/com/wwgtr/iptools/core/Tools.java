package com.wwgtr.iptools.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

public final class Tools {
    private Tools() {}

    private static final Pattern TIME = Pattern.compile("time[=<]\\s*([\\d.]+)");
    private static final Pattern FROM = Pattern.compile("(?i)from\\s+(?:.*?\\()?([0-9a-f.:]*[0-9a-f])\\)?");

    /** Rejects anything that the ping binary could read as an option. */
    public static String host(String s) {
        s = s.trim().replaceFirst("^[a-zA-Z]+://", "").replaceFirst("/.*$", "");
        if (s.isEmpty() || s.startsWith("-") || s.matches(".*\\s.*"))
            throw new IllegalArgumentException("أدخل اسم مضيف أو عنوان IP صحيح");
        return s;
    }

    private static String run(String... cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
        } finally {
            p.destroy();
        }
        p.waitFor();
        return sb.toString();
    }

    private static String pingBinary(InetAddress a) {
        return a instanceof java.net.Inet6Address ? "/system/bin/ping6" : "/system/bin/ping";
    }

    public static void ping(String input, int count, Out out) throws Exception {
        InetAddress a = InetAddress.getByName(host(input));
        out.line("PING " + a.getHostAddress());
        int received = 0, sent = 0;
        float min = Float.MAX_VALUE, max = 0, sum = 0;
        while (sent < count && !out.cancelled()) {
            sent++;
            String r = run(pingBinary(a), "-c", "1", "-W", "2", a.getHostAddress());
            Matcher m = TIME.matcher(r);
            if (m.find()) {
                float ms = Float.parseFloat(m.group(1));
                received++;
                sum += ms;
                min = Math.min(min, ms);
                max = Math.max(max, ms);
                out.sample(ms);
                out.line(sent + ": " + ms + " ms");
            } else {
                out.sample(-1);
                out.line(sent + ": انتهت المهلة");
            }
            Thread.sleep(700);
        }
        out.line("\nالمرسلة: " + sent + "  المستلمة: " + received
                + "  الفقدان: " + (sent == 0 ? 0 : 100 * (sent - received) / sent) + "%");
        if (received > 0)
            out.line(String.format(Locale.US, "أدنى/متوسط/أقصى: %.1f / %.1f / %.1f ms", min, sum / received, max));
    }

    public static void traceroute(String input, Out out) throws Exception {
        InetAddress a = InetAddress.getByName(host(input));
        String target = a.getHostAddress();
        out.line("التتبع إلى " + target);
        for (int ttl = 1; ttl <= 30 && !out.cancelled(); ttl++) {
            long t = System.nanoTime();
            String r = run(pingBinary(a), "-c", "1", "-W", "2", "-t", String.valueOf(ttl), target);
            long ms = (System.nanoTime() - t) / 1_000_000;
            String hop = null;
            for (String l : r.split("\n")) {
                if (l.startsWith("PING")) continue;
                Matcher m = FROM.matcher(l);
                if (m.find()) {
                    hop = m.group(1);
                    break;
                }
            }
            Matcher time = TIME.matcher(r);
            boolean reached = time.find();
            if (hop == null) out.line(ttl + "  *");
            else out.line(ttl + "  " + hop + "  " + (reached ? time.group(1) : "~" + ms) + " ms");
            if (reached) {
                out.line("\nوصلنا إلى الهدف.");
                return;
            }
        }
    }

    public static List<Integer> parsePorts(String spec) {
        List<Integer> ports = new ArrayList<>();
        if (spec.trim().isEmpty())
            spec = "20-23,25,53,80,110,111,123,135,139,143,161,389,443,445,465,587,631,993,995,1080,1433,1521,"
                    + "1723,1883,3000,3306,3389,5000,5060,5432,5555,5900,6379,7547,8000,8008,8080,8443,8888,9000,9100,27017";
        for (String part : spec.split(",")) {
            if (part.trim().isEmpty()) continue;
            String[] r = part.trim().split("-");
            int a = Integer.parseInt(r[0].trim());
            int b = r.length > 1 ? Integer.parseInt(r[1].trim()) : a;
            if (a < 1 || b > 65535 || a > b) throw new IllegalArgumentException("نطاق منافذ غير صحيح: " + part);
            for (int p = a; p <= b; p++) ports.add(p);
        }
        return ports;
    }

    private static String service(int port) {
        int[] p = {21, 22, 23, 25, 53, 80, 110, 139, 143, 443, 445, 3306, 3389, 5432, 5900, 8080, 8443, 9100};
        String[] n = {"FTP", "SSH", "Telnet", "SMTP", "DNS", "HTTP", "POP3", "NetBIOS", "IMAP", "HTTPS", "SMB",
                "MySQL", "RDP", "PostgreSQL", "VNC", "HTTP-Alt", "HTTPS-Alt", "Printer"};
        for (int i = 0; i < p.length; i++) if (p[i] == port) return n[i];
        return "";
    }

    private static void await(ExecutorService pool, Out out) throws InterruptedException {
        pool.shutdown();
        try {
            while (!pool.awaitTermination(200, TimeUnit.MILLISECONDS))
                if (out.cancelled()) break;
        } finally {
            pool.shutdownNow();
        }
    }

    public static void portScan(String input, String spec, Out out) throws Exception {
        final InetAddress a = InetAddress.getByName(host(input));
        List<Integer> ports = parsePorts(spec);
        out.line("فحص " + ports.size() + " منفذ على " + a.getHostAddress());
        AtomicInteger open = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(64);
        for (final int port : ports) {
            pool.execute(() -> {
                if (out.cancelled()) return;
                try (Socket s = new Socket()) {
                    s.connect(new InetSocketAddress(a, port), 800);
                    open.incrementAndGet();
                    out.line("مفتوح: " + port + "  " + service(port));
                } catch (IOException ignored) {
                    // closed or filtered
                }
            });
        }
        await(pool, out);
        out.line("\nالمنافذ المفتوحة: " + open.get());
    }

    private static boolean alive(InetAddress a) {
        try {
            if (run("/system/bin/ping", "-c", "1", "-W", "1", a.getHostAddress()).contains("time=")) return true;
        } catch (Exception ignored) {
            // fall through to TCP probing
        }
        for (int port : new int[]{80, 443, 445, 22, 62078}) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(a, port), 300);
                return true;
            } catch (java.net.ConnectException e) {
                // a refused connection still proves the host is up
                if (String.valueOf(e.getMessage()).contains("ECONNREFUSED")) return true;
            } catch (IOException ignored) {
                // no answer
            }
        }
        return false;
    }

    public static void lanScan(String localIp, int prefix, Out out) throws Exception {
        int p = Math.max(prefix, 24); // limit the sweep to 254 hosts
        long self = IpMath.parse(localIp);
        long net = self & IpMath.mask(p);
        long size = 1L << (32 - p);
        out.line("فحص الشبكة " + IpMath.format(net) + "/" + p + " ...\n");
        AtomicInteger found = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(32);
        for (long i = 1; i < size - 1; i++) {
            final long v = net + i;
            pool.execute(() -> {
                if (out.cancelled()) return;
                try {
                    InetAddress a = InetAddress.getByName(IpMath.format(v));
                    if (v == self || alive(a)) {
                        found.incrementAndGet();
                        String name = a.getCanonicalHostName();
                        out.line(a.getHostAddress()
                                + (name.equals(a.getHostAddress()) ? "" : "  " + name)
                                + (v == self ? "  (هذا الجهاز)" : ""));
                    }
                } catch (IOException ignored) {
                    // skip host
                }
            });
        }
        await(pool, out);
        out.line("\nالأجهزة المكتشفة: " + found.get());
    }

    private static String whoisQuery(String server, String q) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(server, 43), 6000);
            s.setSoTimeout(8000);
            s.getOutputStream().write((q + "\r\n").getBytes(StandardCharsets.UTF_8));
            return readAll(s.getInputStream());
        }
    }

    private static String readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0 && b.size() < 200_000) b.write(buf, 0, n);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    public static void whois(String input, Out out) throws Exception {
        String q = host(input);
        String iana = whoisQuery("whois.iana.org", q);
        Matcher m = Pattern.compile("(?im)^refer:\\s*(\\S+)").matcher(iana);
        if (!m.find()) {
            out.line(iana);
            return;
        }
        out.line("الخادم: " + m.group(1) + "\n");
        out.line(whoisQuery(m.group(1), q));
    }

    public static void dns(String server, String input, Out out) throws Exception {
        String name = host(input);
        if (name.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
            String[] p = name.split("\\.");
            name = p[3] + "." + p[2] + "." + p[1] + "." + p[0] + ".in-addr.arpa";
        }
        out.line("الخادم: " + server + "\n");
        boolean reverse = name.endsWith(".in-addr.arpa");
        int total = 0;
        for (int i = 0; i < Dns.TYPES.length && !out.cancelled(); i++) {
            if (reverse != Dns.NAMES[i].equals("PTR")) continue;
            for (String s : Dns.query(server, name, Dns.TYPES[i])) {
                out.line(s);
                total++;
            }
        }
        if (total == 0) out.line("لا توجد سجلات.");
    }

    public static void blacklist(String input, Out out) throws Exception {
        String ip = InetAddress.getByName(host(input)).getHostAddress();
        long v = IpMath.parse(ip);
        String rev = (v & 255) + "." + ((v >> 8) & 255) + "." + ((v >> 16) & 255) + "." + ((v >> 24) & 255);
        out.line("فحص " + ip + " في القوائم السوداء\n");
        for (String list : new String[]{"zen.spamhaus.org", "bl.spamcop.net", "b.barracudacentral.org",
                "dnsbl.dronebl.org", "psbl.surriel.com"}) {
            if (out.cancelled()) return;
            try {
                String r = InetAddress.getByName(rev + "." + list).getHostAddress();
                // 127.255.255.x means the list refused the query
                out.line(list + ": " + (r.startsWith("127.255.255.") ? "تعذر الفحص" : "مدرج (" + r + ")"));
            } catch (UnknownHostException e) {
                out.line(list + ": غير مدرج");
            }
        }
    }

    public static void wakeOnLan(String mac, String broadcast, Out out) throws Exception {
        String[] parts = mac.trim().split("[:-]");
        if (parts.length != 6) throw new IllegalArgumentException("صيغة MAC: AA:BB:CC:DD:EE:FF");
        byte[] m = new byte[6];
        for (int i = 0; i < 6; i++) m[i] = (byte) Integer.parseInt(parts[i], 16);
        byte[] packet = new byte[102];
        for (int i = 0; i < 6; i++) packet[i] = (byte) 0xFF;
        for (int i = 1; i <= 16; i++) System.arraycopy(m, 0, packet, i * 6, 6);
        String target = broadcast.trim().isEmpty() ? "255.255.255.255" : host(broadcast);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            s.send(new DatagramPacket(packet, packet.length, InetAddress.getByName(target), 9));
        }
        out.line("أُرسلت حزمة الإيقاظ إلى " + mac.trim() + " عبر " + target);
    }

    public static void web(String input, Out out) throws Exception {
        String u = input.trim();
        if (u.isEmpty()) throw new IllegalArgumentException("أدخل عنوان الموقع");
        if (!u.matches("(?i)^https?://.*")) u = "https://" + u;
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setInstanceFollowRedirects(false);
        try {
            long t = System.nanoTime();
            out.line("الحالة: " + c.getResponseCode() + " " + c.getResponseMessage());
            out.line("زمن الاستجابة: " + (System.nanoTime() - t) / 1_000_000 + " ms\n");
            for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet())
                if (h.getKey() != null) out.line(h.getKey() + ": " + String.join("; ", h.getValue()));
            if (c instanceof HttpsURLConnection) {
                HttpsURLConnection s = (HttpsURLConnection) c;
                X509Certificate x = (X509Certificate) s.getServerCertificates()[0];
                out.line("\nشهادة SSL\nالتشفير: " + s.getCipherSuite()
                        + "\nصادرة إلى: " + x.getSubjectX500Principal().getName()
                        + "\nالمصدر: " + x.getIssuerX500Principal().getName()
                        + "\nمن: " + x.getNotBefore() + "\nإلى: " + x.getNotAfter());
            }
        } finally {
            c.disconnect();
        }
    }

    public static String httpGet(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(6000);
        try (InputStream in = c.getInputStream()) {
            return readAll(in);
        } finally {
            c.disconnect();
        }
    }
}
