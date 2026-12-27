package com.wwgtr.iptools.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Latency under load and a continuous per hop measurement. */
public final class Lag {
    private Lag() {}

    public static final class Stats {
        public int sent, received;
        final List<Float> times = new ArrayList<>();

        public void add(float ms) {
            sent++;
            if (ms >= 0) {
                received++;
                times.add(ms);
            }
        }

        public float average() {
            float s = 0;
            for (float t : times) s += t;
            return times.isEmpty() ? 0 : s / times.size();
        }

        public float jitter() {
            float s = 0;
            for (int i = 1; i < times.size(); i++) s += Math.abs(times.get(i) - times.get(i - 1));
            return times.size() < 2 ? 0 : s / (times.size() - 1);
        }

        public int loss() {
            return sent == 0 ? 0 : 100 * (sent - received) / sent;
        }
    }

    /** Result of one ping: who answered and how long it took, or -1. */
    static final class Reply {
        String from;
        float ms = -1;
        boolean reached;
    }

    static Reply ping(String ip, int ttl) throws IOException, InterruptedException {
        long start = System.nanoTime();
        Process p = new ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "1", "-t", String.valueOf(ttl), ip)
                .redirectErrorStream(true).start();
        Reply reply = new Reply();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("PING")) continue;
                Matcher from = Pattern.compile("(?i)from\\s+(?:.*?\\()?(\\d+\\.\\d+\\.\\d+\\.\\d+)").matcher(l);
                Matcher time = Pattern.compile("time[=<]\\s*([\\d.]+)").matcher(l);
                if (from.find()) reply.from = from.group(1);
                if (time.find()) {
                    reply.ms = Float.parseFloat(time.group(1));
                    reply.reached = true;
                }
            }
        }
        p.waitFor();
        // hops that answer "time exceeded" report no time, so the wall clock is used
        if (!reply.reached && reply.from != null) reply.ms = (System.nanoTime() - start) / 1e6f;
        return reply;
    }

    private static Stats sample(String ip, int count, Out out) throws Exception {
        Stats s = new Stats();
        for (int i = 0; i < count && !out.cancelled(); i++) {
            float ms = ping(ip, 64).ms;
            s.add(ms);
            out.sample(ms);
            Thread.sleep(250);
        }
        return s;
    }

    private static void load(boolean upload, long end) {
        byte[] buf = new byte[65536];
        while (System.currentTimeMillis() < end) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(upload
                        ? "https://speed.cloudflare.com/__up"
                        : "https://speed.cloudflare.com/__down?bytes=10000000").openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(4000);
                if (upload) {
                    c.setDoOutput(true);
                    c.setFixedLengthStreamingMode(524288);
                    try (OutputStream o = c.getOutputStream()) {
                        for (int i = 0; i < 8; i++) o.write(buf);
                    }
                    c.getResponseCode();
                } else {
                    try (InputStream in = c.getInputStream()) {
                        while (System.currentTimeMillis() < end && in.read(buf) > 0) { /* drain */ }
                    }
                }
                c.disconnect();
            } catch (IOException e) {
                return;
            }
        }
    }

    private static Stats loaded(String ip, boolean upload, Out out) throws Exception {
        long end = System.currentTimeMillis() + 10_000;
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Thread t = new Thread(() -> load(upload, end));
            t.setDaemon(true);
            t.start();
            threads.add(t);
        }
        Thread.sleep(1500);
        Stats s = new Stats();
        while (System.currentTimeMillis() < end && !out.cancelled()) {
            float ms = ping(ip, 64).ms;
            s.add(ms);
            out.sample(ms);
            Thread.sleep(250);
        }
        for (Thread t : threads) t.join(6000);
        return s;
    }

    static String grade(float added) {
        return added < 30 ? "A ممتاز" : added < 60 ? "B جيد" : added < 200 ? "C متوسط" : added < 400 ? "D ضعيف" : "F سيئ جداً";
    }

    /** Voice quality estimate (simplified ITU E-model), from 1 to 4.5. */
    static double mos(float latency, float jitter, int loss) {
        double effective = latency + 2 * jitter + 10;
        double r = effective < 160 ? 93.2 - effective / 40 : 93.2 - (effective - 120) / 10;
        r = Math.max(0, r - 2.5 * loss);
        return Math.max(1, Math.min(4.5, 1 + 0.035 * r + 0.000007 * r * (r - 60) * (100 - r)));
    }

    private static String line(String name, Stats s) {
        return name + ": " + Math.round(s.average()) + " ms، تذبذب " + Math.round(s.jitter()) + "، فقدان " + s.loss() + "%";
    }

    public static void run(String input, Out out) throws Exception {
        String ip = InetAddress.getByName(Tools.host(input.isEmpty() ? "1.1.1.1" : input)).getHostAddress();
        out.line("الهدف: " + ip + "\nيستهلك هذا الفحص بيانات كثيرة، انتبه لباقتك.");
        Stats idle = sample(ip, 20, out);
        if (idle.received == 0) {
            out.line("\nالهدف لا يرد على Ping. جرّب هدفاً آخر.");
            return;
        }
        out.line("\n" + line("بدون ضغط", idle));
        Stats down = loaded(ip, false, out);
        out.line(line("أثناء التنزيل", down));
        Stats up = loaded(ip, true, out);
        out.line(line("أثناء الرفع", up));
        if (out.cancelled()) return;
        float added = Math.max(down.average(), up.average()) - idle.average();
        out.line("\nدرجة Bufferbloat: " + grade(added) + "\nالزيادة تحت الضغط: " + Math.round(Math.max(0, added)) + " ms");
        double mos = mos(idle.average(), idle.jitter(), idle.loss());
        out.line("جودة المكالمات: " + String.format(Locale.US, "%.1f / 4.5", mos));
        out.line("الألعاب: " + (idle.average() < 80 && idle.jitter() < 15 && idle.loss() == 0 ? "✅ مناسب" : "⚠️ قد يحدث تقطيع"));
        if (added >= 60) out.line("الحل: فعّل SQM أو QoS في الراوتر وحدد السرعة عند 90% من سرعة خطك.");
        path(ip, out);
    }

    private static void path(String ip, Out out) throws Exception {
        out.line("\nتتبع المسار المستمر (15 جولة)...");
        List<Integer> ttls = new ArrayList<>();
        List<String> hops = new ArrayList<>();
        for (int ttl = 1; ttl <= 30 && !out.cancelled(); ttl++) {
            Reply r = ping(ip, ttl);
            ttls.add(ttl);
            hops.add(r.from);
            if (r.reached) break;
        }
        Stats[] stats = new Stats[hops.size()];
        for (int i = 0; i < stats.length; i++) stats[i] = new Stats();
        for (int round = 0; round < 15 && !out.cancelled(); round++)
            for (int i = 0; i < hops.size() && !out.cancelled(); i++)
                if (hops.get(i) != null) stats[i].add(ping(ip, ttls.get(i)).ms);
        int firstBad = -1;
        for (int i = 0; i < hops.size(); i++) {
            if (hops.get(i) == null) {
                out.line("\nالمحطة " + (i + 1) + ": لا ترد");
                continue;
            }
            Stats s = stats[i];
            out.line("\nالمحطة " + (i + 1) + ": " + hops.get(i)
                    + "\nالزمن: " + Math.round(s.average()) + " ms، تذبذب " + Math.round(s.jitter()) + "، فقدان " + s.loss() + "%");
        }
        // loss only counts when it carries on to the destination; routers often rate limit replies to themselves
        int last = stats.length - 1;
        if (last >= 0 && stats[last].loss() > 0)
            for (int i = last; i >= 0 && (hops.get(i) == null || stats[i].loss() > 0); i--)
                if (hops.get(i) != null) firstBad = i;
        out.line("\nالخلاصة: " + (firstBad < 0 ? "لا يوجد فقدان يصل إلى الهدف."
                : "الفقدان يبدأ من المحطة " + (firstBad + 1) + (firstBad == 0 ? " (الراوتر أو الواي فاي)." : " (بعد الراوتر، غالباً عند المزود).")));
    }
}
