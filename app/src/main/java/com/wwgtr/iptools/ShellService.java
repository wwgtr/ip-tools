package com.wwgtr.iptools;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Runs inside the Shizuku process with shell (ADB) identity. */
public class ShellService extends IShell.Stub {
    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public String run(String[] command) {
        try {
            Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[4096];
                int n;
                // binder transactions are limited in size
                while ((n = in.read(buf)) > 0) if (b.size() < 200_000) b.write(buf, 0, n);
            }
            p.waitFor();
            return new String(b.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
    }
}
