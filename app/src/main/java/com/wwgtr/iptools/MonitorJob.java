package com.wwgtr.iptools;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;

import com.wwgtr.iptools.core.Net;
import com.wwgtr.iptools.core.Out;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Checks the watched sites twice a day and notifies about problems. */
public class MonitorJob extends JobService {
    static Set<String> sites(Context c) {
        return new HashSet<>(c.getSharedPreferences("monitor", 0).getStringSet("sites", new HashSet<>()));
    }

    static void save(Context c, Set<String> sites) {
        c.getSharedPreferences("monitor", 0).edit().putStringSet("sites", sites).apply();
        JobScheduler s = c.getSystemService(JobScheduler.class);
        if (sites.isEmpty()) s.cancel(1);
        else s.schedule(new JobInfo.Builder(1, new ComponentName(c, MonitorJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(12 * 3600_000L)
                .setPersisted(true)
                .build());
    }

    /** Returns the report and appends one line per problem to alerts. */
    static String check(String site, StringBuilder alerts) {
        StringBuilder r = new StringBuilder(site);
        try {
            Net.expiry(site, new Out() {
                public void line(String s) {
                    r.append('\n').append(s);
                }

                public boolean cancelled() {
                    return false;
                }
            });
            Matcher m = Pattern.compile("(انتهاء[^\n]*?)بعد (-?\\d+) يوم").matcher(r);
            while (m.find())
                if (Long.parseLong(m.group(2)) < 14) alerts.append(site).append(": ").append(m.group()).append('\n');
            if (r.indexOf("مشكلة في HTTPS") >= 0) alerts.append(site).append(": لا يستجيب عبر HTTPS\n");
        } catch (Exception e) {
            r.append("\n⚠️ تعذر الفحص: ").append(e.getMessage());
            alerts.append(site).append(": تعذر الفحص\n");
        }
        return r.toString();
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            StringBuilder alerts = new StringBuilder();
            for (String s : sites(this)) check(s, alerts);
            if (alerts.length() > 0) notify(alerts.toString().trim());
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    private void notify(String text) {
        NotificationManager m = getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            m.createNotificationChannel(new NotificationChannel("monitor", "مراقبة المواقع",
                    NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(this, "monitor");
        } else b = new Notification.Builder(this);
        m.notify(1, b.setSmallIcon(R.drawable.ic_web).setContentTitle("تنبيه من مراقب المواقع")
                .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).build());
    }
}
