package com.wwgtr.downloader.core;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Downloads one file over many connections. A connection that runs out of work takes half of the
 * largest remaining part, so all of them stay busy until the end.
 */
public final class Download {
    private static final long MIN_SPLIT = 512 * 1024;
    private static final int RETRIES = 8;

    /** Bytes [pos, end) are still missing; end is -1 when the size is unknown. */
    static final class Part {
        long pos, end;
        int writing;
        boolean taken;

        Part(long pos, long end) {
            this.pos = pos;
            this.end = end;
        }
    }

    private final String url;
    private final Map<String, String> headers;
    private final Limiter limiter;
    private final List<Part> parts = new ArrayList<>();
    private final List<Thread> workers = new ArrayList<>();
    private final List<HttpURLConnection> open = new ArrayList<>();

    public volatile long size = -1;
    public volatile String disposition = "", type = "";
    public volatile boolean ranges;
    public volatile String validator = "";
    private volatile long done;
    private volatile boolean stopped, changed;
    private volatile String failure;
    private volatile int active;

    public Download(String url, Map<String, String> headers, Limiter limiter) {
        this.url = url;
        this.headers = headers;
        this.limiter = limiter;
    }

    public long done() {
        return done;
    }

    public int connections() {
        return active;
    }

    /** Asks the server for the size and whether it accepts ranges. */
    public void probe() throws IOException {
        HttpURLConnection c = Http.get(url, headers, "bytes=0-");
        try {
            int code = c.getResponseCode();
            if (code == 206) {
                String r = c.getHeaderField("Content-Range");
                if (r != null && r.matches("bytes \\d+-\\d+/\\d+")) {
                    size = Long.parseLong(r.substring(r.indexOf('/') + 1));
                    ranges = true;
                }
            } else if (code == 200) {
                size = c.getContentLengthLong();
            } else throw new IOException("رد الخادم: " + code);
            if (c.getHeaderField("Content-Disposition") != null) disposition = c.getHeaderField("Content-Disposition");
            if (c.getContentType() != null) type = c.getContentType().split(";")[0].trim();
            String tag = c.getHeaderField("ETag");
            // weak tags cannot be used with If-Range
            validator = tag != null && !tag.startsWith("W/") ? tag : "";
            if (validator.isEmpty() && c.getHeaderField("Last-Modified") != null)
                validator = c.getHeaderField("Last-Modified");
        } finally {
            c.disconnect();
        }
        synchronized (parts) {
            parts.clear();
            parts.add(new Part(0, size));
            done = 0;
        }
    }

    public String save() {
        synchronized (parts) {
            if (parts.isEmpty()) return "";
            StringBuilder b = new StringBuilder();
            b.append(size).append('|').append(ranges).append('|').append(done);
            for (Part p : parts) b.append('|').append(p.pos).append(':').append(p.end);
            return b.append('\n').append(validator).toString();
        }
    }

    public void restore(String state) {
        String[] lines = state.split("\n", -1);
        String[] f = lines[0].split("\\|");
        synchronized (parts) {
            size = Long.parseLong(f[0]);
            ranges = Boolean.parseBoolean(f[1]);
            done = Long.parseLong(f[2]);
            parts.clear();
            for (int i = 3; i < f.length; i++) {
                String[] p = f[i].split(":");
                parts.add(new Part(Long.parseLong(p[0]), Long.parseLong(p[1])));
            }
            validator = lines.length > 1 ? lines[1] : "";
            // without ranges the server can only start over
            if (!ranges) {
                parts.clear();
                parts.add(new Part(0, size));
                done = 0;
            }
        }
    }

    /** Blocks until the file is complete. Returns false when stopped. */
    public boolean run(FileChannel out, int connections) throws IOException, InterruptedException {
        int count = ranges && size > 0 ? Math.max(1, Math.min(32, connections)) : 1;
        synchronized (workers) {
            if (stopped) return false;
            for (int i = 0; i < count; i++) {
                Thread t = new Thread(() -> work(out));
                workers.add(t);
                t.start();
            }
        }
        for (Thread t : workers) t.join();
        if (changed) throw new IOException(failure);
        if (stopped) return false;
        if (failure != null && !complete()) throw new IOException(failure);
        if (!complete()) throw new IOException("لم يكتمل التحميل");
        return true;
    }

    private boolean complete() {
        synchronized (parts) {
            for (Part p : parts) if (p.end < 0 || p.pos < p.end) return false;
            return true;
        }
    }

    public void stop() {
        stopped = true;
        synchronized (workers) {
            for (Thread t : workers) t.interrupt();
        }
        List<HttpURLConnection> copy;
        synchronized (open) {
            copy = new ArrayList<>(open);
        }
        // disconnecting can block on the network, so it happens off the caller's thread
        new Thread(() -> {
            for (HttpURLConnection c : copy) c.disconnect();
        }).start();
    }

    private Part take() {
        synchronized (parts) {
            for (Part p : parts)
                if (!p.taken && (p.end < 0 || p.pos < p.end)) {
                    p.taken = true;
                    return p;
                }
            if (!ranges) return null;
            Part largest = null;
            for (Part p : parts)
                if (p.taken && (largest == null || p.end - p.pos > largest.end - largest.pos)) largest = p;
            if (largest == null || largest.end - largest.pos - largest.writing < 2 * MIN_SPLIT) return null;
            long middle = largest.pos + largest.writing + (largest.end - largest.pos - largest.writing) / 2;
            Part half = new Part(middle, largest.end);
            largest.end = middle;
            half.taken = true;
            parts.add(half);
            return half;
        }
    }

    private void work(FileChannel out) {
        synchronized (parts) {
            active++;
        }
        int errors = 0;
        Part part = null;
        try {
            while (!stopped) {
                if (part == null) part = take();
                if (part == null) break;
                long before = part.pos;
                try {
                    if (fetch(part, out)) part = null;
                    errors = 0;
                } catch (IOException e) {
                    if (stopped) break;
                    errors = part.pos > before ? 1 : errors + 1;
                    if (errors > RETRIES) {
                        failure = e.getMessage();
                        break;
                    }
                    Thread.sleep(Math.min(10000, 500L << errors));
                }
            }
        } catch (InterruptedException ignored) {
            // stopped
        } finally {
            synchronized (parts) {
                // another connection can pick up what is left of this part
                if (part != null) part.taken = false;
                active--;
            }
        }
    }

    /** Returns true when the part is finished. */
    private boolean fetch(Part part, FileChannel out) throws IOException, InterruptedException {
        long from, to;
        synchronized (parts) {
            from = part.pos;
            to = part.end;
        }
        java.util.Map<String, String> h = new java.util.HashMap<>(headers);
        String range = null;
        if (ranges) {
            range = "bytes=" + from + "-" + (to - 1);
            if (!validator.isEmpty()) h.put("If-Range", validator);
        } else {
            synchronized (parts) {
                part.pos = from = 0;
                done = 0;
            }
        }
        HttpURLConnection c = Http.get(url, h, range);
        synchronized (open) {
            open.add(c);
        }
        try {
            int code = c.getResponseCode();
            if (ranges && code == 200) {
                failure = "تغير الملف على الخادم، احذف التحميل وأعده";
                changed = true;
                stop();
                throw new IOException(failure);
            }
            if (code != (ranges ? 206 : 200)) throw new IOException("رد الخادم: " + code);
            if (ranges) {
                String r = c.getHeaderField("Content-Range");
                if (r == null || !r.startsWith("bytes " + from + "-")) throw new IOException("جزء غير متوقع من الخادم");
            }
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[65536];
                while (!stopped) {
                    int n = in.read(buf);
                    if (n < 0) break;
                    limiter.take(n);
                    long at;
                    synchronized (parts) {
                        // the end moves back when another connection takes half of this part
                        if (part.end >= 0) n = (int) Math.min(n, part.end - part.pos);
                        at = part.pos;
                        part.writing = Math.max(n, 0);
                    }
                    ByteBuffer b = ByteBuffer.wrap(buf, 0, Math.max(n, 0));
                    while (b.hasRemaining()) at += out.write(b, at);
                    synchronized (parts) {
                        part.pos = at;
                        part.writing = 0;
                        done += Math.max(n, 0);
                        if (part.end >= 0 && part.pos >= part.end) return true;
                    }
                }
            }
            if (stopped) return false;
            synchronized (parts) {
                if (part.end < 0) {
                    part.end = part.pos;
                    size = part.pos;
                    return true;
                }
            }
            throw new IOException("انقطع الاتصال");
        } finally {
            synchronized (open) {
                open.remove(c);
            }
            c.disconnect();
        }
    }
}
