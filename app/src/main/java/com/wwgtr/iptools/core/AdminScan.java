package com.wwgtr.iptools.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds web admin pages on the local network. It only reads pages and never tries to log in. */
public final class AdminScan {
    private AdminScan() {}

    private static final int[] PORTS = {80, 443, 8080, 8443, 81, 8000, 8888, 5000, 631};
    private static final Pattern TITLE = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern PASSWORD = Pattern.compile("(?i)type\\s*=\\s*[\"']?password");

    public static void scan(String localIp, int prefix, Out out) throws InterruptedException {
        int p = Math.max(prefix, 24);
        long net = IpMath.parse(localIp) & IpMath.mask(p);
        long size = 1L << (32 - p);
        out.line("فحص " + IpMath.format(net) + "/" + p + " ...");
        AtomicInteger found = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(64);
        for (long i = 1; i < size - 1; i++) {
            final String ip = IpMath.format(net + i);
            for (final int port : PORTS) {
                pool.execute(() -> {
                    if (out.cancelled() || !open(ip, port)) return;
                    String report = describe(ip, port);
                    if (report != null) {
                        found.incrementAndGet();
                        out.line("\n" + report);
                    }
                });
            }
        }
        pool.shutdown();
        try {
            while (!pool.awaitTermination(200, TimeUnit.MILLISECONDS))
                if (out.cancelled()) break;
        } finally {
            pool.shutdownNow();
        }
        out.line("\nالواجهات المكتشفة: " + found.get());
    }

    private static boolean open(String ip, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), 700);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Returns null when the port does not speak HTTP. */
    public static String describe(String ip, int port) {
        if (port == 443 || port == 8443) {
            // Local certificates are usually self-signed, so the page is left to the browser.
            return "https://" + ip + (port == 443 ? "" : ":" + port)
                    + "\nالنوع: واجهة ويب مشفرة"
                    + "\nالأمان: HTTPS";
        }
        String url = "http://" + ip + (port == 80 ? "" : ":" + port);
        HttpURLConnection c = null;
        try {
            c = connect(url);
            int code = c.getResponseCode();
            String location = c.getHeaderField("Location");
            String target = url;
            if (code >= 300 && code < 400 && location != null) {
                URL next = new URL(new URL(url + "/"), location);
                target = next.toString();
                // follow once, and only on the same device
                if (next.getHost().equals(ip) && next.getProtocol().equals("http")) {
                    c.disconnect();
                    c = connect(target);
                    code = c.getResponseCode();
                }
            }
            String body = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            Matcher m = TITLE.matcher(body);
            String title = m.find() ? m.group(1).replaceAll("\\s+", " ").trim() : "";
            String server = c.getHeaderField("Server");
            boolean login = code == 401 || PASSWORD.matcher(body).find();
            StringBuilder r = new StringBuilder(url);
            r.append("\nالنوع: ").append(login ? "صفحة تسجيل دخول" : "واجهة ويب");
            if (!title.isEmpty()) r.append("\nالعنوان: ").append(title);
            if (server != null) r.append("\nالخادم: ").append(server);
            if (target.startsWith("https://")) r.append("\nالأمان: يحوّل إلى HTTPS");
            else if (login) r.append("\nالأمان: تحذير، كلمة المرور تنتقل بدون تشفير");
            else r.append("\nالأمان: غير مشفرة (HTTP)");
            return r.toString();
        } catch (IOException e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(2000);
        c.setReadTimeout(3000);
        c.setInstanceFollowRedirects(false);
        return c;
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream s = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while (b.size() < 65536 && (n = s.read(buf)) > 0) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
