package com.wwgtr.iptools;

import android.content.Context;
import android.content.SharedPreferences;

import com.wwgtr.iptools.core.Out;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Runs the bundled Nmap binary. */
final class Nmap {
    private Nmap() {}

    private static File binary(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir, "libnmap.so");
    }

    /** Unpacks the data files and scripts once per app version. */
    private static synchronized File data(Context c) throws IOException {
        File dir = new File(c.getFilesDir(), "nmap");
        SharedPreferences p = c.getSharedPreferences("nmap", 0);
        if (p.getInt("version", 0) == BuildConfig.VERSION_CODE && new File(dir, "nse_main.lua").exists()) return dir;
        String root = dir.getCanonicalPath() + File.separator;
        try (ZipInputStream z = new ZipInputStream(c.getAssets().open("nmap-data.zip"))) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                File f = new File(dir, e.getName());
                if (!f.getCanonicalPath().startsWith(root)) continue;
                if (e.isDirectory()) {
                    f.mkdirs();
                    continue;
                }
                f.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(f)) {
                    int n;
                    while ((n = z.read(buf)) > 0) o.write(buf, 0, n);
                }
            }
        }
        p.edit().putInt("version", BuildConfig.VERSION_CODE).apply();
        return dir;
    }

    /** Splits a command line, keeping quoted parts together. */
    static List<String> split(String line) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("\"([^\"]*)\"|'([^']*)'|(\\S+)").matcher(line);
        while (m.find()) out.add(m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3));
        return out;
    }

    static void run(Context c, String target, String options, Out out) throws Exception {
        if (!binary(c).exists()) {
            out.line("Nmap متوفر لمعالجات arm64 فقط.");
            return;
        }
        List<String> args = split(options);
        if (!args.isEmpty() && args.get(0).equals("nmap")) args.remove(0);
        args.addAll(split(target));
        if (args.isEmpty()) {
            out.line("اكتب الهدف أو الخيارات. مثال: الهدف 192.168.1.1 والخيارات -sV -T4");
            return;
        }
        File dir = data(c);
        List<String> command = new ArrayList<>();
        command.add(binary(c).getPath());
        command.add("--datadir");
        command.add(dir.getPath());
        command.add("--unprivileged"); // Android gives apps no raw sockets
        if (!options.contains("--dns-servers")) command.add("--system-dns");
        command.addAll(args);
        out.line("$ nmap " + String.join(" ", args) + "\n");
        ProcessBuilder b = new ProcessBuilder(command).redirectErrorStream(true).directory(c.getFilesDir());
        b.environment().put("HOME", c.getFilesDir().getPath());
        Process p = b.start();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String l;
                while ((l = r.readLine()) != null) out.line(l);
            } catch (IOException ignored) {
                // the process was stopped
            }
        });
        reader.start();
        try {
            while (!p.waitFor(200, TimeUnit.MILLISECONDS))
                if (out.cancelled()) break;
            reader.join(3000);
        } finally {
            p.destroy();
        }
        if (!out.cancelled() && p.exitValue() != 0) out.line("\nانتهى برمز الخطأ " + p.exitValue());
    }

    /** Name and options of the ready made scans. */
    static final String[][] PRESETS = {
            {"اكتشاف الأجهزة", "-sn"},
            {"سريع", "-T4 -F"},
            {"الخدمات والإصدارات", "-sV -T4"},
            {"كل المنافذ 65535", "-p- -T4 --stats-every 10s"},
            {"شامل مع السكربتات", "-sV -sC -T4"},
            {"فحص الثغرات", "-sV --script \"vuln and safe\" -T4"},
            {"يتجاهل حجب Ping", "-Pn -sV --top-ports 1000"},
            {"قائمة السكربتات", "--script-help default"},
            {"المساعدة", "--help"},
    };
}
