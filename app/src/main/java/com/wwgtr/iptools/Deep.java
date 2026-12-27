package com.wwgtr.iptools;

import android.content.Context;

import com.wwgtr.iptools.core.Banner;
import com.wwgtr.iptools.core.IpMath;
import com.wwgtr.iptools.core.Out;
import com.wwgtr.iptools.core.Tools;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deep scan of local devices with known vulnerability lookup. */
final class Deep {
    private Deep() {}

    private static final Map<String, String> CVE_CACHE = new HashMap<>();
    private static long lastQuery;

    static void run(Context c, NetInfo n, String target, Out out) throws Exception {
        List<String> targets = new ArrayList<>();
        if (!target.isEmpty()) {
            InetAddress a = InetAddress.getByName(Tools.host(target));
            if (!a.isSiteLocalAddress()) {
                out.line("هذا الفحص مخصص لأجهزة شبكتك المحلية فقط.");
                return;
            }
            targets.add(a.getHostAddress());
        } else {
            long net = IpMath.parse(n.localIp) & IpMath.mask(Math.max(n.prefix, 24));
            long size = 1L << (32 - Math.max(n.prefix, 24));
            for (long i = 1; i < size - 1; i++)
                if (!IpMath.format(net + i).equals(n.localIp)) targets.add(IpMath.format(net + i));
        }
        out.line("المرحلة 1: فحص " + targets.size() + " عنوان على " + Banner.PORTS.length + " منفذ...");
        Map<String, Map<Integer, String>> hosts = new ConcurrentHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(64);
        for (String ip : targets)
            for (int port : Banner.PORTS)
                pool.execute(() -> {
                    if (out.cancelled()) return;
                    String banner = Banner.grab(ip, port);
                    if (banner != null) hosts.computeIfAbsent(ip, k -> new ConcurrentHashMap<>()).put(port, banner);
                });
        pool.shutdown();
        try {
            while (!pool.awaitTermination(200, TimeUnit.MILLISECONDS))
                if (out.cancelled()) return;
        } finally {
            pool.shutdownNow();
        }

        Map<String, String> macs = new HashMap<>();
        if (Shell.granted()) {
            Matcher m = Pattern.compile("(?m)^(\\S+) .*lladdr (\\S+)").matcher(Shell.run(c, "ip", "neigh", "show"));
            while (m.find()) macs.put(m.group(1), m.group(2).toUpperCase());
        }
        List<String> ips = new ArrayList<>(hosts.keySet());
        ips.sort((a, b) -> Long.compare(IpMath.parse(a), IpMath.parse(b)));
        out.line("المرحلة 2: تحليل " + ips.size() + " جهاز...");
        for (String ip : ips) {
            if (out.cancelled()) return;
            device(ip, new LinkedHashMap<>(new java.util.TreeMap<>(hosts.get(ip))), macs.get(ip), out);
        }
        out.line("\nانتهى الفحص. الثغرات «محتملة» لأن بعض الأنظمة تصلحها دون تغيير رقم الإصدار.");
        if (!Shell.granted()) out.line("فعّل Shizuku لمعرفة الشركة المصنعة من عنوان MAC.");
    }

    private static void device(String ip, Map<Integer, String> ports, String mac, Out out) throws InterruptedException {
        StringBuilder all = new StringBuilder();
        for (String b : ports.values()) all.append(b).append('\n');
        if (ports.containsKey(53)) all.append(Banner.dnsVersion(ip));
        List<Integer> open = new ArrayList<>(ports.keySet());
        Collections.sort(open);
        StringBuilder r = new StringBuilder("\nالجهاز: " + ip);
        r.append("\nالنوع المحتمل: ").append(Banner.type(open, all.toString()));
        if (mac != null) {
            r.append("\nMAC: ").append(mac);
            // only the manufacturer prefix leaves the phone
            String vendor = get("https://api.macvendors.com/" + mac.substring(0, 8));
            if (vendor != null) r.append("\nالشركة: ").append(vendor);
        }
        r.append("\nالمنافذ: ").append(open.toString().replaceAll("[\\[\\]]", ""));
        int risks = 0;
        for (int p : open) {
            String risk = Banner.risk(p);
            if (risk != null) {
                r.append('\n').append(risk);
                risks += risk.startsWith("❌") ? 3 : 1;
            }
        }
        for (Banner.Product p : Banner.identify(all.toString())) {
            r.append("\nالخدمة: ").append(p.name).append(' ').append(p.version);
            String cves = vulnerabilities(p);
            r.append(cves);
            if (cves.contains("🔴")) risks += 3;
            else if (cves.contains("🟠")) risks += 1;
        }
        r.append("\nالخطورة: ").append(risks >= 3 ? "🔴 عالية" : risks > 0 ? "🟠 متوسطة" : "🟢 منخفضة");
        out.line(r.toString());
    }

    private static String get(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(20000);
            if (c.getResponseCode() != 200) return null;
            StringBuilder b = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                String l;
                while ((l = r.readLine()) != null) b.append(l);
            }
            return b.toString();
        } catch (IOException e) {
            return null;
        }
    }

    /** Looks the product version up in the US National Vulnerability Database. */
    private static String vulnerabilities(Banner.Product p) throws InterruptedException {
        synchronized (CVE_CACHE) {
            String cached = CVE_CACHE.get(p.cpe);
            if (cached != null) return cached;
            // without an API key the database allows about five requests in thirty seconds
            long wait = lastQuery + 6500 - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            lastQuery = System.currentTimeMillis();
            String body;
            try {
                body = get("https://services.nvd.nist.gov/rest/json/cves/2.0?resultsPerPage=200&virtualMatchString="
                        + URLEncoder.encode(p.cpe, "UTF-8"));
                if (body == null) return "\nتعذر الاتصال بقاعدة الثغرات";
                JSONObject json = new JSONObject(body);
                JSONArray list = json.getJSONArray("vulnerabilities");
                List<String[]> found = new ArrayList<>();
                for (int i = 0; i < list.length(); i++) {
                    JSONObject cve = list.getJSONObject(i).getJSONObject("cve");
                    double score = 0;
                    JSONObject metrics = cve.optJSONObject("metrics");
                    if (metrics != null)
                        for (String key : new String[]{"cvssMetricV31", "cvssMetricV30", "cvssMetricV2"}) {
                            JSONArray m = metrics.optJSONArray(key);
                            if (m != null) {
                                score = m.getJSONObject(0).getJSONObject("cvssData").optDouble("baseScore");
                                break;
                            }
                        }
                    boolean exploited = cve.has("cisaExploitAdd");
                    found.add(new String[]{cve.getString("id"), String.valueOf(score), exploited ? "1" : "0"});
                }
                // actively exploited first, then by severity
                found.sort((a, b) -> !a[2].equals(b[2]) ? b[2].compareTo(a[2])
                        : Double.compare(Double.parseDouble(b[1]), Double.parseDouble(a[1])));
                StringBuilder r = new StringBuilder("\nالثغرات المعروفة: " + json.optInt("totalResults"));
                for (int i = 0; i < Math.min(5, found.size()); i++) {
                    double s = Double.parseDouble(found.get(i)[1]);
                    r.append("\n").append(s >= 7 ? "🔴 " : s >= 4 ? "🟠 " : "🟡 ").append(found.get(i)[0])
                            .append(" (").append(s).append(")")
                            .append(found.get(i)[2].equals("1") ? " تُستغل فعلياً!" : "");
                }
                if (!found.isEmpty()) r.append("\nالحل: حدّث برنامج الجهاز (Firmware) أو عطّل الخدمة.");
                CVE_CACHE.put(p.cpe, r.toString());
                return r.toString();
            } catch (Exception e) {
                return "\nتعذر قراءة قاعدة الثغرات";
            }
        }
    }
}
