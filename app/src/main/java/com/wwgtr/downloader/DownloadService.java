package com.wwgtr.downloader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** Keeps downloads alive in the background while anything is queued. */
public class DownloadService extends Service {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private boolean looping;

    private Notification notification(String text) {
        NotificationManager m = getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            m.createNotificationChannel(new NotificationChannel("downloads", "التحميلات", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "downloads");
        } else b = new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("المحمل السريع")
                .setContentText(text).setOnlyAlertOnce(true).setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .build();
    }

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            Manager m = Manager.get(DownloadService.this);
            if (!m.tick()) {
                looping = false;
                stopForeground(true);
                stopSelf();
                return;
            }
            long speed = 0;
            int running = 0;
            for (Task t : m.list())
                if (t.status == Task.RUNNING) {
                    running++;
                    speed += t.speed;
                }
            getSystemService(NotificationManager.class)
                    .notify(1, notification(running + " تحميل، " + MainActivity.bytes(speed) + "/s"));
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    @SuppressWarnings("deprecation")
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, notification("جارٍ التحضير"));
        if (wake == null) {
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "downloader:run");
            wake.acquire(24 * 3600_000L);
            wifi = getApplicationContext().getSystemService(WifiManager.class)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "downloader");
            wifi.acquire();
        }
        if (!looping) {
            looping = true;
            handler.post(loop);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(loop);
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
