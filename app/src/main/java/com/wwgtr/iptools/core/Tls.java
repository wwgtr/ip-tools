package com.wwgtr.iptools.core;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** Sends hand built ClientHello messages, so results do not depend on what the phone's TLS stack allows. */
public final class Tls {
    private Tls() {}

    public static final int SSL3 = 0x0300, TLS10 = 0x0301, TLS11 = 0x0302, TLS12 = 0x0303, TLS13 = 0x0304;

    /** Common suites that a normal client offers. */
    public static final int[] NORMAL = {0x1301, 0x1302, 0x1303, 0xC02B, 0xC02F, 0xC02C, 0xC030, 0xCCA9, 0xCCA8,
            0xC013, 0xC014, 0xC009, 0xC00A, 0x009C, 0x009D, 0x002F, 0x0035, 0x000A};

    public enum Kind { HELLO, ALERT, RESET, TIMEOUT, CLOSED, NO_CONNECT }

    public static final class Result {
        public Kind kind;
        public int version, cipher;

        Result(Kind kind) {
            this.kind = kind;
        }

        /** The server answered at the TLS level, so the path let the message through. */
        public boolean answered() {
            return kind == Kind.HELLO || kind == Kind.ALERT;
        }
    }

    private static void u16(ByteArrayOutputStream b, int v) {
        b.write(v >> 8);
        b.write(v);
    }

    private static void extension(ByteArrayOutputStream b, int type, byte[] data) throws IOException {
        u16(b, type);
        u16(b, data.length);
        b.write(data);
    }

    static byte[] hello(String sni, int version, int[] ciphers) throws IOException {
        SecureRandom random = new SecureRandom();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        u16(body, Math.min(version, TLS12));
        byte[] r = new byte[32];
        random.nextBytes(r);
        body.write(r);
        body.write(0); // no session id
        u16(body, ciphers.length * 2);
        for (int c : ciphers) u16(body, c);
        body.write(1);
        body.write(0); // no compression

        ByteArrayOutputStream ext = new ByteArrayOutputStream();
        if (sni != null && version > SSL3) {
            byte[] name = sni.getBytes(StandardCharsets.US_ASCII);
            ByteArrayOutputStream s = new ByteArrayOutputStream();
            u16(s, name.length + 3);
            s.write(0);
            u16(s, name.length);
            s.write(name);
            extension(ext, 0, s.toByteArray());
        }
        if (version > SSL3) {
            extension(ext, 10, new byte[]{0, 6, 0, 29, 0, 23, 0, 24}); // groups
            extension(ext, 11, new byte[]{1, 0}); // point formats
            extension(ext, 13, new byte[]{0, 16, 4, 3, 5, 3, 8, 4, 8, 5, 4, 1, 5, 1, 2, 1, 2, 3}); // signatures
        }
        if (version == TLS13) {
            extension(ext, 43, new byte[]{2, 3, 4});
            // an empty key share makes the server answer with HelloRetryRequest, which is enough here
            extension(ext, 51, new byte[]{0, 0});
        }
        if (ext.size() > 0) {
            u16(body, ext.size());
            body.write(ext.toByteArray());
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(22);
        u16(out, version > SSL3 ? TLS10 : SSL3);
        u16(out, body.size() + 4);
        out.write(1);
        out.write(0);
        u16(out, body.size());
        out.write(body.toByteArray());
        return out.toByteArray();
    }

    public static Result probe(String ip, int port, String sni, int version, int[] ciphers) {
        try (Socket s = new Socket()) {
            try {
                s.connect(new InetSocketAddress(ip, port), 5000);
            } catch (IOException e) {
                return new Result(Kind.NO_CONNECT);
            }
            s.setSoTimeout(5000);
            DataOutputStream o = new DataOutputStream(s.getOutputStream());
            o.write(hello(sni, version, ciphers));
            o.flush();
            DataInputStream in = new DataInputStream(s.getInputStream());
            int type = in.read();
            if (type < 0) return new Result(Kind.CLOSED);
            in.readUnsignedShort();
            byte[] record = new byte[in.readUnsignedShort()];
            in.readFully(record);
            if (type == 21) return new Result(Kind.ALERT);
            if (type != 22 || record.length < 39 || record[0] != 2) return new Result(Kind.CLOSED);
            return parse(record);
        } catch (SocketTimeoutException e) {
            return new Result(Kind.TIMEOUT);
        } catch (IOException e) {
            String m = String.valueOf(e.getMessage()).toLowerCase();
            return new Result(m.contains("reset") ? Kind.RESET : Kind.CLOSED);
        }
    }

    private static int at(byte[] b, int i) {
        return ((b[i] & 255) << 8) | (b[i + 1] & 255);
    }

    private static Result parse(byte[] h) {
        Result r = new Result(Kind.HELLO);
        r.version = at(h, 4);
        int p = 38;
        p += 1 + (h[p] & 255);
        if (p + 2 > h.length) return new Result(Kind.CLOSED);
        r.cipher = at(h, p);
        p += 3;
        if (p + 2 <= h.length) {
            int end = Math.min(h.length, p + 2 + at(h, p));
            p += 2;
            while (p + 4 <= end) {
                int type = at(h, p), len = at(h, p + 2);
                if (type == 43 && len == 2) r.version = at(h, p + 4);
                p += 4 + len;
            }
        }
        return r;
    }

    /** True when the server agrees to speak exactly this version. */
    public static boolean supports(String ip, int port, String sni, int version) {
        int[] offer = version == TLS13 ? new int[]{0x1301, 0x1302, 0x1303} : NORMAL;
        Result r = probe(ip, port, sni, version, offer);
        return r.kind == Kind.HELLO && r.version == version;
    }
}
