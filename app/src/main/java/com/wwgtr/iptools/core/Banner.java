package com.wwgtr.iptools.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads what services say about themselves. No logins and no exploit traffic. */
public final class Banner {
    private Banner() {}

    public static final int[] PORTS = {21, 22, 23, 25, 53, 80, 81, 110, 139, 143, 443, 445, 515, 548, 554, 631, 1883,
            2323, 3306, 3389, 5000, 5432, 5555, 5900, 6379, 7547, 8000, 8008, 8080, 8443, 8888, 9100, 27017, 37777, 62078};

    /** Returns the reply text, "" for an open silent port, or null for a closed one. */
    public static String grab(String ip, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), 800);
            s.setSoTimeout(1500);
            try {
                if (port == 80 || port == 81 || port == 631 || port == 5000 || port == 7547 || (port >= 8000 && port < 8100)
                        || port == 8888)
                    s.getOutputStream().write(("GET / HTTP/1.0\r\nHost: " + ip + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                else if (port == 554)
                    s.getOutputStream().write("OPTIONS * RTSP/1.0\r\nCSeq: 1\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                InputStream in = s.getInputStream();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[1024];
                int n;
                while (b.size() < 8192 && (n = in.read(buf)) > 0) {
                    b.write(buf, 0, n);
                    if (port == 21 || port == 22 || port == 25) break;
                }
                return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
            } catch (IOException e) {
                return "";
            }
        } catch (IOException e) {
            return null;
        }
    }

    private static final String[][] PRODUCTS = {
            {"OpenSSH", "OpenSSH[_/]([\\d.]+)", "openbsd:openssh"},
            {"Dropbear SSH", "dropbear[_/]([\\d.]+)", "dropbear_ssh_project:dropbear_ssh"},
            {"nginx", "nginx/([\\d.]+)", "f5:nginx"},
            {"Apache", "Apache/([\\d.]+)", "apache:http_server"},
            {"lighttpd", "lighttpd/([\\d.]+)", "lighttpd:lighttpd"},
            {"Microsoft IIS", "Microsoft-IIS/([\\d.]+)", "microsoft:internet_information_services"},
            {"vsftpd", "vsFTPd ([\\d.]+)", "vsftpd_project:vsftpd"},
            {"ProFTPD", "ProFTPD ([\\d.]+[a-z]?)", "proftpd:proftpd"},
            {"Exim", "Exim ([\\d.]+)", "exim:exim"},
            {"MiniUPnPd", "MiniUPnPd/([\\d.]+)", "miniupnp_project:miniupnpd"},
            {"dnsmasq", "dnsmasq-([\\d.]+)", "thekelleys:dnsmasq"},
            {"Boa", "Boa/([\\d.]+[a-z0-9]*)", "boa:boa"},
            {"GoAhead", "GoAhead[^/\\r\\n]*/([\\d.]+)", "embedthis:goahead"},
            {"mini_httpd", "mini_httpd/([\\d.]+)", "acme:mini_httpd"},
    };

    public static final class Product {
        public final String name, version, cpe;

        Product(String name, String version, String vendorProduct) {
            this.name = name;
            this.version = version;
            this.cpe = "cpe:2.3:a:" + vendorProduct + ":" + version.toLowerCase(Locale.US);
        }
    }

    public static List<Product> identify(String banner) {
        List<Product> found = new ArrayList<>();
        for (String[] p : PRODUCTS) {
            Matcher m = Pattern.compile("(?i)" + p[1]).matcher(banner);
            if (m.find()) found.add(new Product(p[0], m.group(1).replaceAll("\\.$", ""), p[2]));
        }
        return found;
    }

    /** dnsmasq answers the CHAOS version.bind query with its name and version. */
    public static String dnsVersion(String ip) {
        try (DatagramSocket s = new DatagramSocket()) {
            byte[] q = Dns.build(7, "version.bind", 16);
            q[q.length - 1] = 3; // class CHAOS
            s.setSoTimeout(1200);
            s.send(new DatagramPacket(q, q.length, InetAddress.getByName(ip), 53));
            DatagramPacket p = new DatagramPacket(new byte[512], 512);
            s.receive(p);
            return new String(p.getData(), 0, p.getLength(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            return "";
        }
    }

    public static String risk(int port) {
        switch (port) {
            case 23: case 2323: return "❌ Telnet: كلمة المرور بلا تشفير. عطّله.";
            case 5555: return "❌ ADB مفتوح: يمكن التحكم بالجهاز. عطّله فوراً إن لم تكن تستخدمه.";
            case 21: return "⚠️ FTP غير مشفر";
            case 445: case 139: return "⚠️ مشاركة ملفات SMB: تأكد من كلمة مرور وتحديثات";
            case 3389: return "⚠️ سطح مكتب بعيد (RDP) مكشوف على الشبكة";
            case 5900: return "⚠️ VNC: تأكد من كلمة مرور قوية";
            case 3306: case 5432: case 6379: case 27017: return "⚠️ قاعدة بيانات مكشوفة على الشبكة";
            case 7547: return "⚠️ TR-069: منفذ إدارة المزود. عطّله إن أمكن.";
            case 554: return "⚠️ بث كاميرا (RTSP): تأكد من كلمة المرور";
            default: return null;
        }
    }

    public static String type(List<Integer> open, String text) {
        String t = text.toLowerCase(Locale.US);
        if (open.contains(9100) || open.contains(515)) return "طابعة";
        if (open.contains(37777) || open.contains(554) || t.contains("camera") || t.contains("dvr")) return "كاميرا أو مسجل";
        if (open.contains(62078)) return "iPhone أو iPad";
        if (open.contains(3389) || (open.contains(445) && open.contains(139))) return "حاسوب Windows";
        if (open.contains(8008)) return "تلفزيون أو Chromecast";
        if (open.contains(548)) return "Mac أو تخزين شبكي";
        if (t.contains("router") || t.contains("openwrt") || (open.contains(53) && open.contains(80))) return "راوتر";
        if (open.contains(22)) return "خادم أو جهاز Linux";
        return "غير معروف";
    }
}
