package com.wwgtr.iptools;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.ImageView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import rikka.shizuku.Shizuku;

/** Extra buttons of the tools that do something besides showing a report. */
final class Actions {
    private Actions() {}

    static final class Action {
        final String label;
        final Runnable run;

        Action(String label, Runnable run) {
            this.label = label;
            this.run = run;
        }
    }

    private static void open(Activity a, Intent i) {
        try {
            a.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "غير متاح على هذا الجهاز", Toast.LENGTH_SHORT).show();
        }
    }

    private static void confirm(Activity a, String message, Runnable yes) {
        new AlertDialog.Builder(a).setMessage(message)
                .setPositiveButton("نعم", (d, w) -> yes.run())
                .setNegativeButton("إلغاء", null).show();
    }

    static List<Action> of(ToolActivity a, Tool tool) {
        List<Action> list = new ArrayList<>();
        switch (tool) {
            case NMAP:
                for (String[] preset : Nmap.PRESETS)
                    list.add(new Action(preset[0] + "   " + preset[1], () -> a.setOptions(preset[1])));
                break;
            case LINE:
                list.add(new Action("بدء المراقبة", () -> {
                    if (Build.VERSION.SDK_INT >= 33)
                        a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
                    Intent i = new Intent(a, LineService.class);
                    if (Build.VERSION.SDK_INT >= 26) a.startForegroundService(i);
                    else a.startService(i);
                    a.show("🟢 بدأت المراقبة. اترك التطبيق يعمل، واضغط «ابدأ» لتحديث النتائج.");
                }));
                list.add(new Action("إيقاف المراقبة", () -> {
                    a.stopService(new Intent(a, LineService.class));
                    a.show("⚪ توقفت المراقبة.");
                }));
                list.add(new Action("تقرير PDF", () -> {
                    try {
                        Report.share(a);
                    } catch (Exception e) {
                        a.show("تعذر إنشاء التقرير: " + e.getMessage());
                    }
                }));
                list.add(new Action("السماح بالعمل في الخلفية",
                        () -> open(a, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))));
                list.add(new Action("مسح القياسات", () -> confirm(a, "مسح كل قياسات الخط؟", () -> {
                    LineService.log(a).delete();
                    a.begin();
                })));
                break;
            case HISTORY:
                list.add(new Action("إعدادات الواي فاي (الشبكات المحفوظة)",
                        () -> open(a, new Intent(Settings.ACTION_WIFI_SETTINGS))));
                list.add(new Action("مسح السجل", () -> confirm(a, "مسح سجل الشبكات؟", () -> {
                    a.getSharedPreferences("history", 0).edit().clear().apply();
                    a.begin();
                })));
                break;
            case USAGE:
                list.add(new Action("منح إذن الاستخدام",
                        () -> open(a, new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))));
                break;
            case SHIZUKU:
                list.add(new Action("تنزيل Shizuku",
                        () -> open(a, new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))));
                list.add(new Action("خيارات المطور", () ->
                        open(a, new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))));
                list.add(new Action("طلب الإذن", () -> {
                    if (!Shell.running()) a.show("شغّل Shizuku أولاً.");
                    else if (Shell.granted()) a.show("✅ الإذن ممنوح.");
                    else Shizuku.requestPermission(2);
                }));
                break;
            case CONTROL:
                list.add(new Action("تشغيل الواي فاي", () -> a.shell("svc", "wifi", "enable")));
                list.add(new Action("إطفاء الواي فاي", () -> confirm(a, "إطفاء الواي فاي؟",
                        () -> a.shell("svc", "wifi", "disable"))));
                list.add(new Action("تشغيل البيانات", () -> a.shell("svc", "data", "enable")));
                list.add(new Action("إطفاء البيانات", () -> a.shell("svc", "data", "disable")));
                list.add(new Action("تشغيل وضع الطيران", () -> confirm(a, "تشغيل وضع الطيران؟",
                        () -> a.shell("cmd", "connectivity", "airplane-mode", "enable"))));
                list.add(new Action("إيقاف وضع الطيران",
                        () -> a.shell("cmd", "connectivity", "airplane-mode", "disable")));
                list.add(new Action("DNS مشفر: Cloudflare", () -> privateDns(a, "one.one.one.one")));
                list.add(new Action("DNS مانع الإعلانات: AdGuard", () -> privateDns(a, "dns.adguard-dns.com")));
                list.add(new Action("DNS تلقائي", () ->
                        a.shell("settings", "put", "global", "private_dns_mode", "opportunistic")));
                break;
            case SAVED:
                list.add(new Action("حذف شبكة محفوظة برقمها", () -> {
                    String id = a.value();
                    if (!id.matches("\\d+")) a.show("اكتب رقم الشبكة (العمود الأول) في الحقل.");
                    else confirm(a, "حذف الشبكة رقم " + id + "؟",
                            () -> a.shell("cmd", "wifi", "forget-network", id));
                }));
                break;
            case FIREWALL:
                list.add(new Action("حجب تطبيق", () -> pickApp(a)));
                list.add(new Action("رفع الحجب عن الكل", () -> {
                    for (String pkg : blocked(a))
                        a.shell("cmd", "connectivity", "set-package-networking-enabled", "true", pkg);
                    a.getSharedPreferences("firewall", 0).edit().clear().apply();
                    a.shell("cmd", "connectivity", "set-chain3-enabled", "false");
                }));
                break;
            case QR:
                list.add(new Action("إنشاء رمز QR", () -> qr(a, a.value(), a.extraValue())));
                break;
            case MONITOR:
                list.add(new Action("إضافة الموقع للمراقبة", () -> {
                    if (a.value().isEmpty()) return;
                    if (Build.VERSION.SDK_INT >= 33)
                        a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
                    Set<String> s = MonitorJob.sites(a);
                    s.add(a.value());
                    MonitorJob.save(a, s);
                    a.show("✅ أضيف. يُفحص مرتين يومياً.");
                }));
                list.add(new Action("حذف الموقع", () -> {
                    Set<String> s = MonitorJob.sites(a);
                    s.remove(a.value());
                    MonitorJob.save(a, s);
                    a.show("المواقع المراقبة: " + s);
                }));
                break;
            default:
                break;
        }
        return list;
    }

    private static void privateDns(ToolActivity a, String host) {
        a.shell("settings", "put", "global", "private_dns_specifier", host);
        a.shell("settings", "put", "global", "private_dns_mode", "hostname");
    }

    static Set<String> blocked(Activity a) {
        Map<String, ?> all = a.getSharedPreferences("firewall", 0).getAll();
        return new HashSet<>(all.keySet());
    }

    private static void pickApp(ToolActivity a) {
        PackageManager pm = a.getPackageManager();
        List<ApplicationInfo> apps = new ArrayList<>();
        for (ApplicationInfo i : pm.getInstalledApplications(0))
            // system apps and the tools needed to undo the block are left alone
            if ((i.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && !i.packageName.equals(a.getPackageName())
                    && !i.packageName.equals("moe.shizuku.privileged.api"))
                apps.add(i);
        apps.sort((x, y) -> pm.getApplicationLabel(x).toString().compareToIgnoreCase(pm.getApplicationLabel(y).toString()));
        CharSequence[] names = new CharSequence[apps.size()];
        for (int i = 0; i < names.length; i++) names[i] = pm.getApplicationLabel(apps.get(i));
        new AlertDialog.Builder(a).setTitle("اختر التطبيق").setItems(names, (d, w) -> {
            String pkg = apps.get(w).packageName;
            SharedPreferences p = a.getSharedPreferences("firewall", 0);
            p.edit().putBoolean(pkg, true).apply();
            a.shell("cmd", "connectivity", "set-chain3-enabled", "true");
            a.shell("cmd", "connectivity", "set-package-networking-enabled", "false", pkg);
            a.show("طُلب حجب: " + names[w]);
        }).show();
    }

    private static String escape(String s) {
        return s.replaceAll("([\\\\;,:\"])", "\\\\$1");
    }

    private static void qr(ToolActivity a, String ssid, String password) {
        if (ssid.isEmpty()) {
            a.show("اكتب اسم الشبكة.");
            return;
        }
        String data = "WIFI:T:" + (password.isEmpty() ? "nopass" : "WPA") + ";S:" + escape(ssid)
                + ";P:" + escape(password) + ";;";
        try {
            BitMatrix m = new QRCodeWriter().encode(data, BarcodeFormat.QR_CODE, 600, 600,
                    java.util.Collections.singletonMap(EncodeHintType.CHARACTER_SET, "UTF-8"));
            Bitmap b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888);
            for (int x = 0; x < 600; x++)
                for (int y = 0; y < 600; y++) b.setPixel(x, y, m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
            ImageView v = new ImageView(a);
            v.setImageBitmap(b);
            v.setAdjustViewBounds(true);
            new AlertDialog.Builder(a).setTitle(ssid).setView(v).setPositiveButton("إغلاق", null).show();
        } catch (Exception e) {
            a.show("تعذر إنشاء الرمز: " + e.getMessage());
        }
    }
}
