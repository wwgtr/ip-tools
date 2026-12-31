package com.wwgtr.downloader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaScannerConnection;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import com.wwgtr.downloader.core.Download;
import com.wwgtr.downloader.core.Hls;
import com.wwgtr.downloader.core.Limiter;
import com.wwgtr.downloader.core.Names;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Owns the download list and runs the queue. */
final class Manager {
    private static Manager instance;

    static synchronized Manager get(Context c) {
        if (instance == null) instance = new Manager(c.getApplicationContext());
        return instance;
    }

    private final Context context;
    final SharedPreferences prefs;
    private final List<Task> tasks = new ArrayList<>();
    final Limiter limiter = new Limiter();

    private Manager(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("downloads", 0);
        try {
            JSONArray a = new JSONArray(prefs.getString("tasks", "[]"));
            for (int i = 0; i < a.length(); i++) tasks.add(Task.of(a.getJSONObject(i)));
        } catch (JSONException e) {
            // an unreadable list starts empty
        }
        limiter.set(prefs.getInt("speed", 0) * 1024L);
    }

    synchronized List<Task> list() {
        return new ArrayList<>(tasks);
    }

    synchronized void save() {
        JSONArray a = new JSONArray();
        for (Task t : tasks) {
            if (t.engine != null && t.status == Task.RUNNING) {
                String state = t.engine.save();
                if (!state.isEmpty()) {
                    t.state = state;
                    t.done = t.engine.done();
                }
            }
            try {
                a.put(t.json());
            } catch (JSONException e) {
                // skip the entry
            }
        }
        prefs.edit().putString("tasks", a.toString()).apply();
    }

    synchronized void add(Task t) {
        t.id = System.currentTimeMillis();
        for (Task other : tasks) if (other.id >= t.id) t.id = other.id + 1;
        tasks.add(0, t);
        save();
        wake();
    }

    void wake() {
        Intent i = new Intent(context, DownloadService.class);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
        else context.startService(i);
    }

    synchronized void pause(Task t) {
        if (t.status == Task.DONE) return;
        if (t.engine != null) {
            t.engine.stop();
            String state = t.engine.save();
            if (!state.isEmpty()) {
                t.state = state;
                t.done = t.engine.done();
            }
        }
        if (t.hls != null) t.hls.stop();
        t.status = Task.PAUSED;
        t.speed = 0;
        save();
    }

    synchronized void resume(Task t) {
        t.status = Task.QUEUED;
        t.startAt = 0;
        t.error = "";
        save();
        wake();
    }

    synchronized void remove(Task t, boolean file) {
        if (t.status != Task.DONE) {
            pause(t);
            file = true; // a partial file is useless
        }
        tasks.remove(t);
        if (file && !t.uri.isEmpty()) {
            try {
                context.getContentResolver().delete(Uri.parse(t.uri), null, null);
            } catch (Exception e) {
                // already gone
            }
        }
        if (file && !t.path.isEmpty()) new File(t.path).delete();
        save();
    }

    private boolean allowedNetwork() {
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        return cm.getActiveNetwork() != null && !(prefs.getBoolean("wifi", false) && cm.isActiveNetworkMetered());
    }

    /** Called every second by the service. Returns false when there is nothing left to do. */
    synchronized boolean tick() {
        boolean network = allowedNetwork();
        int running = 0;
        for (Task t : tasks) if (t.thread != null && t.thread.isAlive()) running++;
        boolean pending = false;
        // the oldest entries start first
        for (int i = tasks.size() - 1; i >= 0; i--) {
            Task t = tasks.get(i);
            if (t.status == Task.RUNNING) {
                if (!network && prefs.getBoolean("wifi", false)) {
                    pause(t);
                    t.status = Task.QUEUED;
                } else {
                    long now = t.hls != null ? t.hls.bytes : t.engine != null ? t.engine.done() : 0;
                    t.speed = Math.max(0, now - t.lastDone);
                    t.lastDone = now;
                    t.done = now;
                }
            }
            boolean busy = t.thread != null && t.thread.isAlive();
            if (t.status == Task.QUEUED && !busy && network && t.startAt <= System.currentTimeMillis()
                    && running < prefs.getInt("parallel", 3)) {
                start(t);
                running++;
            }
            pending |= t.status == Task.QUEUED || t.status == Task.RUNNING;
        }
        save();
        return pending;
    }

    private void start(Task t) {
        t.status = Task.RUNNING;
        t.lastDone = t.done;
        Map<String, String> headers = new HashMap<>();
        if (!t.cookie.isEmpty()) headers.put("Cookie", t.cookie);
        if (!t.agent.isEmpty()) headers.put("User-Agent", t.agent);
        if (!t.referer.isEmpty()) headers.put("Referer", t.referer);
        Download engine = new Download(t.url, headers, limiter);
        t.engine = engine;
        t.hls = null;
        t.thread = new Thread(() -> {
            try {
                if (download(t, engine, headers)) finish(t);
            } catch (InterruptedException e) {
                // paused
            } catch (Exception e) {
                synchronized (this) {
                    if (t.status == Task.RUNNING && t.engine == engine) {
                        t.status = Task.ERROR;
                        t.error = String.valueOf(e.getMessage());
                        t.speed = 0;
                        if (t.hls == null && !engine.save().isEmpty()) t.state = engine.save();
                        save();
                    }
                }
            }
        });
        t.thread.start();
    }

    private boolean download(Task t, Download engine, Map<String, String> headers) throws Exception {
        if (t.state.isEmpty()) {
            engine.probe();
            if (t.name.isEmpty()) t.name = Names.pick(t.url, engine.disposition);
            if (Names.hls(t.url, engine.type)) {
                Hls hls = new Hls(headers, limiter);
                synchronized (this) {
                    if (t.status != Task.RUNNING) return false;
                    t.engine = null;
                    t.hls = hls;
                    t.size = -1;
                    t.lastDone = 0;
                }
                if (t.name.toLowerCase().endsWith(".m3u8"))
                    t.name = t.name.substring(0, t.name.length() - 5) + ".ts";
                try (Target target = open(t)) {
                    if (!hls.run(t.url, target.channel, t.connections)) return false;
                    t.done = t.size = hls.bytes;
                }
                return true;
            }
            t.size = engine.size;
            checkSpace(engine.size);
        } else engine.restore(t.state);
        try (Target target = open(t)) {
            if (engine.done() == 0) target.channel.truncate(0);
            if (!engine.run(target.channel, t.connections)) return false;
        }
        t.done = t.size = engine.size;
        return true;
    }

    private void checkSpace(long size) throws IOException {
        StatFs s = new StatFs(Environment.getExternalStorageDirectory().getPath());
        if (size > s.getAvailableBytes()) throw new IOException("لا توجد مساحة كافية");
    }

    private static final class Target implements AutoCloseable {
        FileChannel channel;
        AutoCloseable owner;

        @Override
        public void close() throws Exception {
            channel.close();
            owner.close();
        }
    }

    static String mime(String name) {
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase();
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (ext.equals("ts")) return "video/mp2t";
        return type != null ? type : "application/octet-stream";
    }

    /** The file in the public Downloads folder that the connections write into. */
    private synchronized Target open(Task t) throws IOException, InterruptedException {
        if (t.status != Task.RUNNING || !tasks.contains(t)) throw new InterruptedException();
        Target target = new Target();
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver r = context.getContentResolver();
            if (t.uri.isEmpty()) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, t.name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime(t.name));
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new IOException("تعذر إنشاء الملف");
                t.uri = uri.toString();
            }
            ParcelFileDescriptor fd = r.openFileDescriptor(Uri.parse(t.uri), "rw");
            if (fd == null) throw new IOException("تعذر فتح الملف");
            target.channel = new FileOutputStream(fd.getFileDescriptor()).getChannel();
            target.owner = fd;
        } else {
            if (t.path.isEmpty()) {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                dir.mkdirs();
                File f = new File(dir, t.name);
                for (int i = 1; f.exists(); i++) f = new File(dir, i + "_" + t.name);
                t.path = f.getPath();
            }
            RandomAccessFile f = new RandomAccessFile(t.path, "rw");
            target.channel = f.getChannel();
            target.owner = f;
        }
        return target;
    }

    private void announce(Task t) {
        NotificationManager m = context.getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            m.createNotificationChannel(new NotificationChannel("done", "اكتمال التحميل",
                    NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(context, "done");
        } else b = new Notification.Builder(context);
        m.notify((int) t.id, b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("اكتمل التحميل").setContentText(t.name).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .build());
    }

    private synchronized void finish(Task t) {
        // deleted while the last bytes were arriving
        if (!tasks.contains(t)) return;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            context.getContentResolver().update(Uri.parse(t.uri), v, null, null);
        } else {
            MediaScannerConnection.scanFile(context, new String[]{t.path}, null, (path, uri) -> {
                synchronized (this) {
                    if (uri != null) t.uri = uri.toString();
                    save();
                }
            });
        }
        t.status = Task.DONE;
        t.speed = 0;
        t.state = "";
        save();
        announce(t);
    }
}
