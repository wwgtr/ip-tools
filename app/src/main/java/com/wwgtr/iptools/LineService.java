package com.wwgtr.iptools;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keeps measuring the connection in the background and appends to a log file. */
public class LineService extends Service {
    static volatile boolean running;
    private Thread thread;
    private PowerManager.WakeLock lock;

    static File log(Context c) {
        return new File(c.getFilesDir(), "line.csv");
    }

    static List<String> rows(Context c) {
        List<String> rows = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new FileReader(log(c)))) {
            String l;
            while ((l = r.readLine()) != null) rows.add(l);
        } catch (IOException ignored) {
            // nothing recorded yet
        }
        return rows;
    }

    private static float ping(String ip) {
        try {
            Process p = new ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "2", ip).redirectErrorStream(true).start();
            float ms = -1;
            try (BufferedReader r = new BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
                String l;
                while ((l = r.readLine()) != null) {
                    Matcher m = Pattern.compile("time[=<]\\s*([\\d.]+)").matcher(l);
                    if (m.find()) ms = Float.parseFloat(m.group(1));
                }
            }
            p.waitFor();
            return ms;
        } catch (Exception e) {
            return -1;
        }
    }

    private static float speed() {
        try {
            HttpURLConnection c = (HttpURLConnection)
                    new URL("https://speed.cloudflare.com/__down?bytes=5000000").openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            long bytes = 0, start = System.nanoTime();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[65536];
                int n;
                while (System.nanoTime() - start < 10_000_000_000L && (n = in.read(buf)) > 0) bytes += n;
            }
            return bytes * 8000f / (System.nanoTime() - start);
        } catch (IOException e) {
            return -1;
        }
    }

    private synchronized void write(String row) {
        // about three weeks of samples; older data is dropped when the file grows past this
        File f = log(this);
        if (f.length() > 8_000_000) f.delete();
        try (FileWriter w = new FileWriter(f, true)) {
            w.write(row + "\n");
        } catch (IOException ignored) {
            // the next sample tries again
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager m = getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            m.createNotificationChannel(new NotificationChannel("line", "مراقب الخط", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "line");
        } else b = new Notification.Builder(this);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, LineService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        startForeground(2, b.setSmallIcon(R.drawable.ic_ping).setContentTitle("مراقب الخط يعمل")
                .setContentText("قياس كل 10 ثوانٍ").setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "إيقاف", stop).build()).build());
        if (thread == null) {
            running = true;
            lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "iptools:line");
            lock.acquire(72 * 3600_000L);
            thread = new Thread(() -> {
                long lastSpeed = 0;
                while (!Thread.currentThread().isInterrupted()) {
                    long now = System.currentTimeMillis();
                    NetInfo n = NetInfo.read(this);
                    float router = n.gateway != null && n.type.equals("Wi-Fi") ? ping(n.gateway) : -2;
                    float net = ping("1.1.1.1");
                    if (Thread.currentThread().isInterrupted()) break;
                    write("P," + now + "," + router + "," + net);
                    // a small speed test every two hours, on Wi-Fi only to protect mobile data
                    if (now - lastSpeed > 2 * 3600_000L && n.type.equals("Wi-Fi") && net >= 0) {
                        float v = speed();
                        if (v >= 0) write("S," + now + "," + v);
                        lastSpeed = now;
                    }
                    try {
                        Thread.sleep(Math.max(1000, 10_000 - (System.currentTimeMillis() - now)));
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            });
            thread.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (thread != null) thread.interrupt();
        if (lock != null && lock.isHeld()) lock.release();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
