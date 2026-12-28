package com.wwgtr.downloader.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Downloads an unencrypted HLS stream: segments arrive in parallel and are written in order. */
public final class Hls {
    public volatile int total, finished;
    public volatile long bytes;
    private volatile boolean stopped;
    private final Map<String, String> headers;
    private final Limiter limiter;

    public Hls(Map<String, String> headers, Limiter limiter) {
        this.headers = headers;
        this.limiter = limiter;
    }

    public void stop() {
        stopped = true;
    }

    private byte[] read(String url) throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < 5 && !stopped; attempt++) {
            try {
                HttpURLConnection c = Http.get(url, headers, null);
                try (InputStream in = c.getInputStream()) {
                    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        limiter.take(n);
                        b.write(buf, 0, n);
                        if (b.size() > 100_000_000) throw new IOException("مقطع أكبر من المتوقع");
                    }
                    return b.toByteArray();
                } finally {
                    c.disconnect();
                }
            } catch (IOException e) {
                last = e;
                Thread.sleep(1000L * (attempt + 1));
            }
        }
        throw last != null ? last : new IOException("توقف");
    }

    private static String resolve(String base, String link) throws IOException {
        return new URL(new URL(base), link).toString();
    }

    /** Returns the segment addresses, choosing the best quality from a master playlist. */
    List<String> segments(String url) throws IOException, InterruptedException {
        for (int depth = 0; depth < 4; depth++) {
            List<String> lines = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    new java.io.ByteArrayInputStream(read(url)), StandardCharsets.UTF_8))) {
                String l;
                while ((l = r.readLine()) != null) lines.add(l.trim());
            }
            if (lines.isEmpty() || !lines.get(0).startsWith("#EXTM3U")) throw new IOException("ليست قائمة HLS");
            String best = null;
            long bandwidth = -1;
            List<String> out = new ArrayList<>();
            boolean ended = false;
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                if (l.startsWith("#EXT-X-KEY") && !l.contains("METHOD=NONE"))
                    throw new IOException("الفيديو مشفر، لا يمكن تحميله");
                if (l.startsWith("#EXT-X-BYTERANGE")) throw new IOException("هذا النوع من HLS غير مدعوم");
                if (l.startsWith("#EXT-X-MEDIA:") && l.contains("TYPE=AUDIO") && l.contains("URI="))
                    throw new IOException("الصوت منفصل عن الفيديو، غير مدعوم بعد");
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    Matcher m = Pattern.compile("[:,]BANDWIDTH=(\\d+)").matcher(l);
                    long b = m.find() ? Long.parseLong(m.group(1)) : 0;
                    if (b > bandwidth && i + 1 < lines.size()) {
                        bandwidth = b;
                        best = lines.get(i + 1);
                    }
                } else if (l.startsWith("#EXT-X-MAP")) {
                    Matcher m = Pattern.compile("URI=\"([^\"]+)\"").matcher(l);
                    if (m.find()) out.add(resolve(url, m.group(1)));
                } else if (l.equals("#EXT-X-ENDLIST")) ended = true;
                else if (!l.isEmpty() && !l.startsWith("#")) out.add(resolve(url, l));
            }
            if (best != null) {
                url = resolve(url, best);
                continue;
            }
            if (!ended) throw new IOException("البث المباشر غير مدعوم");
            return out;
        }
        throw new IOException("قائمة غير صالحة");
    }

    /** Returns false when stopped. An interrupted stream starts again from the beginning. */
    public boolean run(String url, FileChannel out, int connections) throws IOException, InterruptedException {
        List<String> list = segments(url);
        total = list.size();
        finished = 0;
        bytes = 0;
        int threads = Math.max(1, Math.min(16, connections));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            out.truncate(0);
            List<Future<byte[]>> window = new ArrayList<>();
            int next = 0;
            long at = 0;
            while (finished < total && !stopped) {
                // only a few segments are held in memory at once
                while (next < total && window.size() < threads + 2) {
                    String segment = list.get(next++);
                    window.add(pool.submit(() -> read(segment)));
                }
                byte[] data = window.remove(0).get();
                ByteBuffer b = ByteBuffer.wrap(data);
                while (b.hasRemaining()) at += out.write(b, at);
                bytes = at;
                finished++;
            }
        } catch (ExecutionException e) {
            throw new IOException(e.getCause().getMessage());
        } finally {
            pool.shutdownNow();
        }
        return !stopped;
    }
}
