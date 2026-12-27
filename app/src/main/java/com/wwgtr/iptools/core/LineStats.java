package com.wwgtr.iptools.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Summarises the line monitor log. Rows are "P,time,routerMs,internetMs" (-1 is no reply,
 * -2 is not measured) and "S,time,mbps".
 */
public final class LineStats {
    public int samples, lost, routerLost, outages, speedTests;
    public long first, last, downtime;
    public float average, p95, jitter, speedAverage, speedMin = Float.MAX_VALUE, speedMax;
    public final List<String> outageList = new ArrayList<>();
    public final List<Float> latency = new ArrayList<>();
    private final int[] hourSamples = new int[24], hourLost = new int[24];
    private final float[] hourSum = new float[24];

    private static String time(long t) {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(t));
    }

    public static LineStats of(List<String> rows) {
        LineStats s = new LineStats();
        List<Float> ok = new ArrayList<>();
        long downSince = 0, previous = 0;
        int failed = 0;
        boolean routerDown = false;
        float sum = 0, jitter = 0, before = -1, speed = 0;
        int jitters = 0;
        for (String row : rows) {
            String[] p = row.split(",");
            try {
                long t = Long.parseLong(p[1]);
                if (p[0].equals("S")) {
                    float v = Float.parseFloat(p[2]);
                    s.speedTests++;
                    speed += v;
                    s.speedMin = Math.min(s.speedMin, v);
                    s.speedMax = Math.max(s.speedMax, v);
                    continue;
                }
                float router = Float.parseFloat(p[2]), net = Float.parseFloat(p[3]);
                // a long gap means the monitor was not running, so an outage cannot span it
                if (previous > 0 && t - previous > 60_000) {
                    s.close(downSince, previous, failed, routerDown);
                    downSince = 0;
                    failed = 0;
                    routerDown = false;
                }
                previous = t;
                if (s.first == 0) s.first = t;
                s.last = t;
                s.samples++;
                int hour = Integer.parseInt(new SimpleDateFormat("H", Locale.US).format(new Date(t)));
                s.hourSamples[hour]++;
                s.latency.add(net);
                if (router == -1) s.routerLost++;
                if (net < 0) {
                    s.lost++;
                    s.hourLost[hour]++;
                    if (failed++ == 0) downSince = t;
                    routerDown |= router == -1;
                } else {
                    s.close(downSince, t, failed, routerDown);
                    failed = 0;
                    routerDown = false;
                    ok.add(net);
                    sum += net;
                    s.hourSum[hour] += net;
                    if (before >= 0) {
                        jitter += Math.abs(net - before);
                        jitters++;
                    }
                    before = net;
                }
            } catch (RuntimeException ignored) {
                // a half written row
            }
        }
        s.close(downSince, previous, failed, routerDown);
        if (!ok.isEmpty()) {
            s.average = sum / ok.size();
            Collections.sort(ok);
            s.p95 = ok.get(Math.round((ok.size() - 1) * 0.95f));
        }
        if (jitters > 0) s.jitter = jitter / jitters;
        if (s.speedTests > 0) s.speedAverage = speed / s.speedTests;
        return s;
    }

    /** Three or more lost samples in a row count as an outage. */
    private void close(long since, long until, int failed, boolean router) {
        if (failed < 3) return;
        outages++;
        downtime += until - since;
        outageList.add(time(since) + "  المدة " + (until - since) / 1000 + " ثانية  "
                + (router ? "(الراوتر/الواي فاي)" : "(المزود)"));
    }

    public int loss() {
        return samples == 0 ? 0 : Math.round(100f * lost / samples);
    }

    public List<String> summary() {
        List<String> r = new ArrayList<>();
        if (samples == 0) {
            r.add("لا توجد قياسات بعد.");
            return r;
        }
        r.add("الفترة: " + time(first) + "  إلى  " + time(last));
        r.add("عدد القياسات: " + samples);
        r.add("توفر الخدمة: " + String.format(Locale.US, "%.2f%%", 100.0 * (samples - lost) / samples));
        r.add("فقدان الحزم: " + loss() + "%");
        r.add("متوسط الاستجابة: " + Math.round(average) + " ms (95%: " + Math.round(p95) + " ms)");
        r.add("التذبذب: " + Math.round(jitter) + " ms");
        r.add("الانقطاعات: " + outages + " (مجموعها " + downtime / 1000 + " ثانية)");
        r.add("قياسات ضاع فيها الاتصال بالراوتر: " + routerLost);
        if (speedTests > 0)
            r.add(String.format(Locale.US, "سرعة التنزيل: متوسط %.1f، أدنى %.1f، أعلى %.1f Mbps (%d فحص)",
                    speedAverage, speedMin, speedMax, speedTests));
        return r;
    }

    public List<String> hours() {
        List<String> r = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            if (hourSamples[h] == 0) continue;
            int good = hourSamples[h] - hourLost[h];
            r.add(String.format(Locale.US, "%02d:00", h) + "  الاستجابة " + (good == 0 ? "-" : Math.round(hourSum[h] / good))
                    + " ms  الفقدان " + Math.round(100f * hourLost[h] / hourSamples[h]) + "%");
        }
        return r;
    }
}
