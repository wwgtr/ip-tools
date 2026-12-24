package com.wwgtr.iptools;

import android.app.AppOpsManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Process;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoWcdma;
import android.telephony.TelephonyManager;

import com.wwgtr.iptools.core.Out;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Network history, data usage, mobile cells and Shizuku based reports. */
final class Extras {
    private Extras() {}

    static void record(Context c) {
        NetInfo n = NetInfo.read(c);
        if (!n.type.equals("Wi-Fi") || n.localIp == null) return;
        String name = Diag.info(c).getSSID();
        if (name == null || name.contains("unknown ssid")) name = "شبكة " + n.gateway;
        String when = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        c.getSharedPreferences("history", 0).edit()
                .putString(name, when + "\nIP: " + n.localIp + "\nالبوابة: " + n.gateway
                        + "\nالإشارة: " + Diag.info(c).getRssi() + " dBm").apply();
    }

    static void history(Context c, Out out) {
        SharedPreferences p = c.getSharedPreferences("history", 0);
        List<Map.Entry<String, ?>> all = new ArrayList<>(p.getAll().entrySet());
        all.sort((a, b) -> String.valueOf(b.getValue()).compareTo(String.valueOf(a.getValue())));
        out.line("يسجل التطبيق الشبكة المتصلة عند فتحه.");
        for (Map.Entry<String, ?> e : all) out.line("\n" + e.getKey() + "\nآخر اتصال: " + e.getValue());
    }

    static boolean usageAllowed(Context c) {
        return c.getSystemService(AppOpsManager.class).checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    static String appName(Context c, int uid) {
        PackageManager pm = c.getPackageManager();
        String[] names = pm.getPackagesForUid(uid);
        if (names == null || names.length == 0) return uid == 0 ? "النظام (root)" : "UID " + uid;
        try {
            ApplicationInfo a = pm.getApplicationInfo(names[0], 0);
            return pm.getApplicationLabel(a).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return names[0];
        }
    }

    @SuppressWarnings("deprecation")
    static void usage(Context c, Out out) {
        NetworkStatsManager m = c.getSystemService(NetworkStatsManager.class);
        long now = System.currentTimeMillis(), start = now - 30L * 86_400_000L;
        int[] types = {ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE};
        String[] titles = {"الواي فاي", "بيانات الهاتف"};
        for (int i = 0; i < types.length; i++) {
            Map<Integer, Long> total = new HashMap<>();
            try (NetworkStats s = m.querySummary(types[i], null, start, now)) {
                NetworkStats.Bucket b = new NetworkStats.Bucket();
                while (s.hasNextBucket()) {
                    s.getNextBucket(b);
                    total.merge(b.getUid(), b.getRxBytes() + b.getTxBytes(), Long::sum);
                }
            } catch (Exception e) {
                out.line(titles[i] + ": غير متاح على هذا الجهاز");
                continue;
            }
            List<Map.Entry<Integer, Long>> list = new ArrayList<>(total.entrySet());
            list.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            out.line("\n" + titles[i] + " (آخر 30 يوم):");
            for (int k = 0; k < Math.min(15, list.size()); k++)
                out.line(appName(c, list.get(k).getKey()) + ": "
                        + String.format(Locale.US, "%.1f MB", list.get(k).getValue() / 1048576.0));
        }
    }

    static void mobile(Context c, Out out) {
        TelephonyManager t = c.getSystemService(TelephonyManager.class);
        out.line("المشغل: " + t.getNetworkOperatorName());
        out.line("رمز الشبكة: " + t.getNetworkOperator());
        out.line("الدولة: " + t.getSimCountryIso());
        out.line("التجوال: " + (t.isNetworkRoaming() ? "نعم" : "لا"));
        List<CellInfo> cells = t.getAllCellInfo();
        if (cells == null) return;
        for (CellInfo i : cells) {
            String s;
            if (i instanceof CellInfoLte) {
                CellInfoLte x = (CellInfoLte) i;
                s = "4G LTE\nالإشارة: " + x.getCellSignalStrength().getDbm() + " dBm\nPCI: " + x.getCellIdentity().getPci();
            } else if (i instanceof CellInfoWcdma) {
                s = "3G\nالإشارة: " + ((CellInfoWcdma) i).getCellSignalStrength().getDbm() + " dBm";
            } else if (i instanceof CellInfoGsm) {
                s = "2G\nالإشارة: " + ((CellInfoGsm) i).getCellSignalStrength().getDbm() + " dBm";
            } else s = i.getClass().getSimpleName().replace("CellInfo", "") + " (5G أو أخرى)";
            out.line("\n" + (i.isRegistered() ? "البرج الحالي: " : "برج مجاور: ") + s);
        }
    }

    /** Active TCP connections per app, readable only with shell identity. */
    static void connections(Context c, Out out) throws Exception {
        String raw = Shell.run(c, "cat", "/proc/net/tcp", "/proc/net/tcp6");
        Pattern row = Pattern.compile("^\\s*\\d+:\\s+\\S+\\s+([0-9A-F]+):([0-9A-F]{4})\\s+01\\s+\\S+\\s+\\S+\\s+\\S+\\s+(\\d+)");
        Map<String, List<String>> apps = new HashMap<>();
        for (String line : raw.split("\n")) {
            Matcher m = row.matcher(line);
            if (!m.find()) continue;
            String ip = address(m.group(1));
            if (ip.startsWith("127.") || ip.equals("::1")) continue;
            apps.computeIfAbsent(appName(c, Integer.parseInt(m.group(3))), k -> new ArrayList<>())
                    .add(ip + ":" + Integer.parseInt(m.group(2), 16));
        }
        if (apps.isEmpty()) out.line("لا توجد اتصالات نشطة.");
        for (Map.Entry<String, List<String>> e : apps.entrySet())
            out.line("\n" + e.getKey() + ":\n" + String.join("\n", e.getValue()));
    }

    /** /proc prints addresses as little endian 32 bit words. */
    private static String address(String hex) throws java.net.UnknownHostException {
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) {
            int word = i / 4, at = word * 4 + (3 - i % 4);
            b[i] = (byte) Integer.parseInt(hex.substring(at * 2, at * 2 + 2), 16);
        }
        return java.net.InetAddress.getByAddress(b).getHostAddress();
    }
}
