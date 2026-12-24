package com.wwgtr.iptools.core;

import java.math.BigInteger;

public final class IpMath {
    private IpMath() {}

    public static long parse(String ip) {
        String[] p = ip.trim().split("\\.", -1);
        if (p.length != 4) throw new IllegalArgumentException("عنوان IPv4 غير صحيح: " + ip);
        long v = 0;
        for (String s : p) {
            if (!s.matches("\\d{1,3}") || Integer.parseInt(s) > 255)
                throw new IllegalArgumentException("عنوان IPv4 غير صحيح: " + ip);
            v = (v << 8) | Integer.parseInt(s);
        }
        return v;
    }

    public static String format(long v) {
        return ((v >> 24) & 255) + "." + ((v >> 16) & 255) + "." + ((v >> 8) & 255) + "." + (v & 255);
    }

    public static long mask(int prefix) {
        if (prefix < 0 || prefix > 32) throw new IllegalArgumentException("البادئة يجب أن تكون بين 0 و 32");
        return prefix == 0 ? 0 : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
    }

    /** Accepts a prefix ("24") or a dotted mask ("255.255.255.0"). */
    public static int prefix(String s) {
        s = s.trim().replace("/", "");
        if (!s.contains(".")) {
            int p = Integer.parseInt(s);
            mask(p);
            return p;
        }
        long m = parse(s);
        int p = Long.bitCount(m);
        if (mask(p) != m) throw new IllegalArgumentException("قناع الشبكة غير متصل: " + s);
        return p;
    }

    public static String subnet(String ip, int prefix) {
        long a = parse(ip), m = mask(prefix);
        long net = a & m, bc = net | (~m & 0xFFFFFFFFL);
        long hosts = prefix >= 31 ? (1L << (32 - prefix)) : (1L << (32 - prefix)) - 2;
        long first = prefix >= 31 ? net : net + 1;
        long last = prefix >= 31 ? bc : bc - 1;
        return "الشبكة: " + format(net) + "/" + prefix
                + "\nالقناع: " + format(m)
                + "\nالقناع العكسي: " + format(~m & 0xFFFFFFFFL)
                + "\nعنوان البث: " + format(bc)
                + "\nأول مضيف: " + format(first)
                + "\nآخر مضيف: " + format(last)
                + "\nعدد المضيفين: " + hosts;
    }

    /** Converts a dotted address, a decimal number or a 0x hex number. */
    public static String convert(String input) {
        String s = input.trim();
        long v;
        if (s.contains(".")) v = parse(s);
        else v = s.toLowerCase().startsWith("0x")
                ? new BigInteger(s.substring(2), 16).longValueExact()
                : Long.parseLong(s);
        if (v < 0 || v > 0xFFFFFFFFL) throw new IllegalArgumentException("الرقم خارج نطاق IPv4");
        String bin = String.format("%32s", Long.toBinaryString(v)).replace(' ', '0');
        return "العشري المنقط: " + format(v)
                + "\nالرقم العشري: " + v
                + "\nالست عشري: 0x" + String.format("%08X", v)
                + "\nالثنائي: " + bin.substring(0, 8) + "." + bin.substring(8, 16) + "."
                + bin.substring(16, 24) + "." + bin.substring(24)
                + "\nIPv6 المقابل: ::ffff:" + format(v);
    }
}
