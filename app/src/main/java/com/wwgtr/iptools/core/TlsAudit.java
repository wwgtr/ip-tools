package com.wwgtr.iptools.core;

import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** Grades the TLS setup of a site from A to F. */
public final class TlsAudit {
    private TlsAudit() {}

    private static final String[] WEAK_NAMES = {"بدون تشفير (NULL)", "بدون مصادقة (Anonymous)", "تشفير التصدير (EXPORT)",
            "RC4", "3DES", "DES"};
    private static final int[][] WEAK = {{0x0001, 0x0002, 0x003B, 0xC010, 0xC006},
            {0x0018, 0x0034, 0x003A, 0x00A6, 0xC018}, {0x0003, 0x0006, 0x0008, 0x0014},
            {0x0004, 0x0005, 0xC011, 0xC007}, {0x000A, 0xC012, 0xC008, 0x0016}, {0x0009, 0x0015}};

    private static final class Score {
        int points = 100;
        int cap = 100;

        void cost(int p) {
            points -= p;
        }

        void limit(int max) {
            cap = Math.min(cap, max);
        }

        String grade() {
            int v = Math.max(0, Math.min(points, cap));
            String g = v >= 90 ? "A" : v >= 80 ? "B" : v >= 65 ? "C" : v >= 50 ? "D" : "F";
            return g + " (" + v + "/100)";
        }
    }

    public static void run(String input, Out out) throws Exception {
        String host = Tools.host(input);
        int port = 443;
        if (host.matches("[^:]+:\\d+")) {
            port = Integer.parseInt(host.split(":")[1]);
            host = host.split(":")[0];
        }
        String ip = InetAddress.getByName(host).getHostAddress();
        String sni = host.matches("[\\d.]+") ? null : host;
        out.line("الهدف: " + host + ":" + port + "\nالعنوان: " + ip);
        Score score = new Score();

        int[] versions = {Tls.SSL3, Tls.TLS10, Tls.TLS11, Tls.TLS12, Tls.TLS13};
        String[] names = {"SSL 3.0", "TLS 1.0", "TLS 1.1", "TLS 1.2", "TLS 1.3"};
        boolean[] has = new boolean[5];
        out.line("\nإصدارات البروتوكول:");
        for (int i = 0; i < 5 && !out.cancelled(); i++) {
            has[i] = Tls.supports(ip, port, sni, versions[i]);
            String mark = i < 3 ? (has[i] ? "⚠️ مقبول (قديم)" : "✅ مرفوض") : (has[i] ? "✅ مدعوم" : "غير مدعوم");
            out.line(names[i] + ": " + mark);
        }
        if (!(has[0] || has[1] || has[2] || has[3] || has[4])) {
            out.line("\nلم يرد الخادم على أي إصدار. تأكد من المنفذ.");
            return;
        }
        if (has[0]) score.limit(30);
        if (has[1] || has[2]) score.limit(75);
        if (!has[3] && !has[4]) score.limit(40);
        if (!has[4]) score.cost(8);

        out.line("\nالتشفير الضعيف:");
        boolean any = false;
        for (int i = 0; i < WEAK.length && !out.cancelled(); i++) {
            Tls.Result r = Tls.probe(ip, port, sni, has[3] ? Tls.TLS12 : Tls.TLS10, WEAK[i]);
            if (r.kind == Tls.Kind.HELLO) {
                any = true;
                out.line("❌ يقبل " + WEAK_NAMES[i]);
                score.limit(i < 3 ? 20 : i == 4 ? 75 : 45);
            }
        }
        if (!any) out.line("✅ لا يقبل أي تشفير ضعيف");

        certificate(ip, port, host, sni, out, score);
        headers(host, port, out, score);
        out.line("\nالدرجة: " + score.grade());
    }

    private static void certificate(String ip, int port, String host, String sni, Out out, Score score) {
        TrustManager[] record = {new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String a) {
            }

            // the chain is only read here; trust is checked separately by a normal connection
            public void checkServerTrusted(X509Certificate[] c, String a) {
            }

            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }};
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, record, null);
            try (Socket raw = new Socket()) {
                raw.connect(new InetSocketAddress(ip, port), 5000);
                raw.setSoTimeout(5000);
                SSLSocket s = (SSLSocket) context.getSocketFactory().createSocket(raw, host, port, true);
                if (sni != null) {
                    SSLParameters p = s.getSSLParameters();
                    p.setServerNames(java.util.Collections.singletonList(new SNIHostName(sni)));
                    s.setSSLParameters(p);
                }
                s.startHandshake();
                java.security.cert.Certificate[] chain = s.getSession().getPeerCertificates();
                X509Certificate c = (X509Certificate) chain[0];
                long left = (c.getNotAfter().getTime() - System.currentTimeMillis()) / 86_400_000L;
                PublicKey key = c.getPublicKey();
                int bits = key instanceof RSAPublicKey ? ((RSAPublicKey) key).getModulus().bitLength()
                        : key instanceof ECPublicKey ? ((ECPublicKey) key).getParams().getOrder().bitLength() : 0;
                out.line("\nالشهادة:\nالاسم: " + c.getSubjectX500Principal().getName()
                        + "\nالمصدر: " + c.getIssuerX500Principal().getName()
                        + "\nتنتهي بعد: " + left + " يوم"
                        + "\nالمفتاح: " + key.getAlgorithm() + " " + bits + " bit"
                        + "\nالتوقيع: " + c.getSigAlgName()
                        + "\nطول السلسلة: " + chain.length);
                if (left < 0) {
                    out.line("❌ الشهادة منتهية");
                    score.limit(20);
                } else if (left < 14) score.cost(10);
                if (key instanceof RSAPublicKey && bits < 2048) {
                    out.line("❌ مفتاح RSA قصير");
                    score.limit(50);
                }
                if (c.getSigAlgName().toUpperCase(Locale.US).startsWith("SHA1")) {
                    out.line("❌ توقيع SHA-1 قديم");
                    score.limit(50);
                }
            }
            try (SSLSocket s = (SSLSocket) SSLContext.getDefault().getSocketFactory().createSocket()) {
                s.connect(new InetSocketAddress(ip, port), 5000);
                s.setSoTimeout(5000);
                SSLParameters p = s.getSSLParameters();
                if (sni != null) p.setServerNames(java.util.Collections.singletonList(new SNIHostName(sni)));
                s.setSSLParameters(p);
                s.startHandshake();
                X509Certificate c = (X509Certificate) s.getSession().getPeerCertificates()[0];
                if (matches(c, host)) out.line("✅ السلسلة موثوقة والاسم مطابق");
                else {
                    out.line("❌ اسم الشهادة لا يطابق الموقع");
                    score.limit(30);
                }
            } catch (javax.net.ssl.SSLException e) {
                out.line("❌ الشهادة غير موثوقة: " + e.getMessage());
                score.limit(30);
            }
        } catch (Exception e) {
            out.line("\nتعذر قراءة الشهادة: " + e.getMessage());
        }
    }

    static boolean matches(X509Certificate c, String host) throws Exception {
        if (c.getSubjectAlternativeNames() == null) return false;
        for (List<?> san : c.getSubjectAlternativeNames()) {
            String n = String.valueOf(san.get(1)).toLowerCase(Locale.US), h = host.toLowerCase(Locale.US);
            if (n.equals(h)) return true;
            if (n.startsWith("*.") && h.indexOf('.') > 0 && h.substring(h.indexOf('.')).equals(n.substring(1)))
                return true;
        }
        return false;
    }

    private static void headers(String host, int port, Out out, Score score) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://" + host + ":" + port + "/").openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.getResponseCode();
            out.line("\nترويسات الحماية:");
            String[][] wanted = {{"Strict-Transport-Security", "10"}, {"Content-Security-Policy", "5"},
                    {"X-Content-Type-Options", "3"}, {"X-Frame-Options", "2"}, {"Referrer-Policy", "2"}};
            for (String[] h : wanted) {
                boolean present = c.getHeaderField(h[0]) != null;
                out.line((present ? "✅ " : "⚠️ مفقودة ") + h[0]);
                if (!present) score.cost(Integer.parseInt(h[1]));
            }
            for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet())
                if ("set-cookie".equalsIgnoreCase(e.getKey()))
                    for (String cookie : e.getValue()) {
                        String low = cookie.toLowerCase(Locale.US);
                        if (!low.contains("secure") || !low.contains("httponly"))
                            out.line("⚠️ كوكي بدون Secure أو HttpOnly: " + cookie.split("=")[0]);
                    }
            String server = c.getHeaderField("Server");
            if (server != null && server.matches(".*\\d.*")) out.line("⚠️ الخادم يكشف إصداره: " + server);
            c.disconnect();
        } catch (Exception e) {
            out.line("\nتعذر قراءة الترويسات: " + e.getMessage());
        }
    }
}
