package com.wwgtr.downloader;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.wwgtr.downloader.core.Names;

import java.util.Calendar;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Dialogs {
    private Dialogs() {}

    static int number(EditText e, int fallback, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(e.getText().toString().trim())));
        } catch (NumberFormatException x) {
            return fallback;
        }
    }

    private static LinearLayout form(Activity a) {
        LinearLayout l = Ui.column(a);
        int pad = Ui.dp(a, 20);
        l.setPadding(pad, pad / 2, pad, 0);
        return l;
    }

    /** New download; several addresses can be pasted at once. */
    static void add(Activity a, String text, String cookie, String agent, String referer) {
        Manager m = Manager.get(a);
        LinearLayout form = form(a);
        EditText url = Ui.field(form, "الرابط (أو عدة روابط، كل رابط بسطر)", text);
        url.setMaxLines(5);
        EditText name = Ui.field(form, "اسم الملف (اختياري)", "");
        EditText connections = Ui.field(form, "عدد الاتصالات 1-32", String.valueOf(m.prefs.getInt("connections", 16)));
        connections.setInputType(InputType.TYPE_CLASS_NUMBER);
        long[] startAt = {0};
        CheckBox later = new CheckBox(a);
        later.setText("جدولة وقت البدء");
        later.setOnClickListener(v -> {
            startAt[0] = 0;
            if (!later.isChecked()) {
                later.setText("جدولة وقت البدء");
                return;
            }
            Calendar now = Calendar.getInstance();
            TimePickerDialog picker = new TimePickerDialog(a, (view, hour, minute) -> {
                Calendar c = Calendar.getInstance();
                c.set(Calendar.HOUR_OF_DAY, hour);
                c.set(Calendar.MINUTE, minute);
                c.set(Calendar.SECOND, 0);
                if (c.getTimeInMillis() <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_MONTH, 1);
                startAt[0] = c.getTimeInMillis();
                later.setText("يبدأ الساعة " + hour + ":" + String.format(java.util.Locale.US, "%02d", minute));
            }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true);
            picker.setOnCancelListener(d -> later.setChecked(false));
            picker.show();
        });
        form.addView(later);
        new AlertDialog.Builder(a).setTitle("تحميل جديد").setView(form)
                .setPositiveButton("تحميل", (d, w) -> {
                    Matcher found = Pattern.compile("https?://\\S+").matcher(url.getText());
                    int count = 0;
                    String custom = name.getText().toString().trim();
                    while (found.find()) {
                        Task t = new Task();
                        t.url = found.group();
                        t.name = count == 0 && !custom.isEmpty() ? Names.clean(custom) : "";
                        t.connections = number(connections, 16, 1, 32);
                        t.cookie = cookie;
                        t.agent = agent;
                        t.referer = referer;
                        t.startAt = startAt[0];
                        m.add(t);
                        count++;
                    }
                    if (count == 0) Toast.makeText(a, "لا يوجد رابط صالح", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    static void settings(Activity a) {
        Manager m = Manager.get(a);
        LinearLayout form = form(a);
        EditText connections = Ui.field(form, "الاتصالات لكل ملف (1-32)", String.valueOf(m.prefs.getInt("connections", 16)));
        EditText parallel = Ui.field(form, "التحميلات المتزامنة (1-10)", String.valueOf(m.prefs.getInt("parallel", 3)));
        EditText speed = Ui.field(form, "حد السرعة KB/s (0 = بلا حد)", String.valueOf(m.prefs.getInt("speed", 0)));
        for (EditText e : new EditText[]{connections, parallel, speed}) e.setInputType(InputType.TYPE_CLASS_NUMBER);
        String[] labels = {"الاتصالات لكل ملف", "التحميلات المتزامنة", "حد السرعة KB/s (0 = بلا حد)"};
        EditText[] fields = {connections, parallel, speed};
        for (int i = 2; i >= 0; i--) form.addView(Ui.text(a, labels[i], 12, Ui.MUTED), form.indexOfChild(fields[i]));
        CheckBox wifi = new CheckBox(a);
        wifi.setText("التحميل عبر الواي فاي فقط");
        wifi.setChecked(m.prefs.getBoolean("wifi", false));
        form.addView(wifi);
        new AlertDialog.Builder(a).setTitle("الإعدادات").setView(form)
                .setPositiveButton("حفظ", (d, w) -> {
                    int limit = number(speed, 0, 0, 1_000_000);
                    m.prefs.edit().putInt("connections", number(connections, 16, 1, 32))
                            .putInt("parallel", number(parallel, 3, 1, 10))
                            .putInt("speed", limit).putBoolean("wifi", wifi.isChecked()).apply();
                    m.limiter.set(limit * 1024L);
                })
                .setNegativeButton("إلغاء", null).show();
    }
}
