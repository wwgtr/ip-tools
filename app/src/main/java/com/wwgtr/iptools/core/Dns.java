package com.wwgtr.iptools.core;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A small DNS client, because Android's resolver only returns addresses. */
public final class Dns {
    private Dns() {}

    public static final String[] NAMES = {"A", "AAAA", "CNAME", "MX", "NS", "TXT", "SOA", "PTR"};
    public static final int[] TYPES = {1, 28, 5, 15, 2, 16, 6, 12};

    public static List<String> query(String server, String name, int type) throws IOException {
        int id = new Random().nextInt(0x10000);
        byte[] q = build(id, name, type);
        byte[] r;
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(4000);
            s.connect(InetAddress.getByName(server), 53);
            s.send(new DatagramPacket(q, q.length));
            byte[] buf = new byte[4096];
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            s.receive(p);
            r = java.util.Arrays.copyOf(buf, p.getLength());
        }
        if (r.length >= 3 && (r[2] & 0x02) != 0) r = tcp(server, q); // truncated answer
        return parse(r, id);
    }

    private static byte[] tcp(String server, byte[] q) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(server, 53), 4000);
            s.setSoTimeout(4000);
            DataOutputStream o = new DataOutputStream(s.getOutputStream());
            o.writeShort(q.length);
            o.write(q);
            o.flush();
            DataInputStream in = new DataInputStream(s.getInputStream());
            byte[] r = new byte[in.readUnsignedShort()];
            in.readFully(r);
            return r;
        }
    }

    static byte[] build(int id, String name, int type) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(b);
        o.writeShort(id);
        o.writeShort(0x0100);
        o.writeShort(1);
        o.writeShort(0);
        o.writeShort(0);
        o.writeShort(0);
        for (String label : name.split("\\.")) {
            byte[] l = java.net.IDN.toASCII(label).getBytes(StandardCharsets.US_ASCII);
            if (l.length == 0 || l.length > 63) throw new IOException("اسم نطاق غير صحيح");
            o.writeByte(l.length);
            o.write(l);
        }
        o.writeByte(0);
        o.writeShort(type);
        o.writeShort(1);
        return b.toByteArray();
    }

    static List<String> parse(byte[] r, int id) throws IOException {
        if (r.length < 12 || u16(r, 0) != id) throw new IOException("رد DNS غير صالح");
        int code = r[3] & 15;
        if (code == 3) throw new IOException("النطاق غير موجود");
        if (code != 0) throw new IOException("خطأ من خادم DNS: " + code);
        int qd = u16(r, 4), an = u16(r, 6);
        int[] pos = {12};
        for (int i = 0; i < qd; i++) {
            name(r, pos);
            pos[0] += 4;
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < an; i++) {
            name(r, pos);
            int type = u16(r, pos[0]);
            long ttl = ((long) u16(r, pos[0] + 4) << 16) | u16(r, pos[0] + 6);
            int len = u16(r, pos[0] + 8);
            int start = pos[0] + 10;
            int[] p = {start};
            String v;
            String label = "TYPE" + type;
            for (int k = 0; k < TYPES.length; k++) if (TYPES[k] == type) label = NAMES[k];
            if (type == 1 || type == 28) {
                v = InetAddress.getByAddress(java.util.Arrays.copyOfRange(r, start, start + len)).getHostAddress();
            } else if (type == 2 || type == 5 || type == 12) {
                v = name(r, p);
            } else if (type == 15) {
                int pref = u16(r, start);
                p[0] += 2;
                v = pref + " " + name(r, p);
            } else if (type == 16) {
                StringBuilder sb = new StringBuilder();
                for (int j = start; j < start + len; j += (r[j] & 255) + 1)
                    sb.append(new String(r, j + 1, r[j] & 255, StandardCharsets.UTF_8));
                v = sb.toString();
            } else if (type == 6) {
                String m = name(r, p), admin = name(r, p);
                long serial = ((long) u16(r, p[0]) << 16) | u16(r, p[0] + 2);
                v = m + " " + admin + " serial=" + serial;
            } else v = len + " bytes";
            out.add(label + "  " + v + "  (TTL " + ttl + ")");
            pos[0] = start + len;
        }
        return out;
    }

    private static int u16(byte[] b, int i) {
        return ((b[i] & 255) << 8) | (b[i + 1] & 255);
    }

    private static String name(byte[] r, int[] pos) throws IOException {
        StringBuilder sb = new StringBuilder();
        int i = pos[0], end = -1, jumps = 0;
        while (true) {
            int len = r[i] & 255;
            if (len == 0) {
                i++;
                break;
            }
            if ((len & 0xC0) == 0xC0) {
                if (end < 0) end = i + 2;
                i = ((len & 0x3F) << 8) | (r[i + 1] & 255);
                if (++jumps > 20) throw new IOException("رد DNS تالف");
                continue;
            }
            if (sb.length() > 0) sb.append('.');
            sb.append(new String(r, i + 1, len, StandardCharsets.US_ASCII));
            i += len + 1;
        }
        pos[0] = end < 0 ? i : end;
        return sb.toString();
    }
}
