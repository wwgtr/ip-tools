package com.wwgtr.downloader;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Long, Card> cards = new HashMap<>();
    private LinearLayout list;
    private TextView total, empty;
    private Manager manager;

    static String bytes(long n) {
        if (n < 0) return "?";
        if (n < 1024) return n + " B";
        if (n < 1 << 20) return String.format(Locale.US, "%.0f KB", n / 1024.0);
        if (n < 1 << 30) return String.format(Locale.US, "%.1f MB", n / 1048576.0);
        return String.format(Locale.US, "%.2f GB", n / 1073741824.0);
    }

    private final class Card {
        final LinearLayout view = Ui.column(MainActivity.this);
        final TextView name, info;
        final ProgressBar bar;
        final Button toggle;
        final Task task;

        Card(Task task) {
            this.task = task;
            MainActivity a = MainActivity.this;
            view.setBackground(Ui.box(a, Ui.CARD, 16));
            int pad = Ui.dp(a, 14);
            view.setPadding(pad, pad, pad, pad);
            name = Ui.text(a, "", 15, Ui.TEXT);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            view.addView(name);
            bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
            view.addView(bar, -1, Ui.dp(a, 14));
            info = Ui.text(a, "", 12, Ui.MUTED);
            view.addView(info);
            LinearLayout row = new LinearLayout(a);
            toggle = Ui.button(a, "", Ui.BG, Ui.ACCENT, this::toggle);
            row.addView(toggle, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1);
            p.setMarginStart(Ui.dp(a, 8));
            row.addView(Ui.button(a, "حذف", Ui.BG, Ui.ERROR, this::delete), p);
            view.addView(row);
            view.setOnLongClickListener(v -> {
                options();
                return true;
            });
        }

        void toggle() {
            if (task.status == Task.DONE) open();
            else if (task.status == Task.RUNNING || task.status == Task.QUEUED) manager.pause(task);
            else manager.resume(task);
            update();
        }

        void open() {
            if (task.uri.isEmpty()) return;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(Uri.parse(task.uri), Manager.mime(task.name))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(MainActivity.this, "الملف موجود في مجلد التنزيلات", Toast.LENGTH_LONG).show();
            }
        }

        void delete() {
            AlertDialog.Builder b = new AlertDialog.Builder(MainActivity.this)
                    .setMessage("حذف «" + task.name + "»؟")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton(task.status == Task.DONE ? "من القائمة فقط" : "حذف",
                            (d, w) -> manager.remove(task, false));
            if (task.status == Task.DONE) b.setNeutralButton("مع الملف", (d, w) -> manager.remove(task, true));
            b.show();
        }

        void options() {
            new AlertDialog.Builder(MainActivity.this).setItems(new String[]{"نسخ الرابط", "تحديث الرابط المنتهي"},
                    (d, which) -> {
                        if (which == 0) {
                            getSystemService(ClipboardManager.class)
                                    .setPrimaryClip(ClipData.newPlainText("url", task.url));
                        } else {
                            EditText e = new EditText(MainActivity.this);
                            e.setHint("الرابط الجديد لنفس الملف");
                            new AlertDialog.Builder(MainActivity.this).setView(e)
                                    .setPositiveButton("متابعة التحميل", (x, y) -> {
                                        String url = e.getText().toString().trim();
                                        if (!url.startsWith("http") || task.status == Task.DONE) return;
                                        manager.pause(task);
                                        task.url = url;
                                        // the old server's version tag does not apply to a new address
                                        int line = task.state.indexOf('\n');
                                        if (line >= 0) task.state = task.state.substring(0, line + 1);
                                        manager.resume(task);
                                    }).show();
                        }
                    }).show();
        }

        void update() {
            name.setText(task.name.isEmpty() ? task.url : task.name);
            com.wwgtr.downloader.core.Hls hls = task.hls;
            com.wwgtr.downloader.core.Download engine = task.engine;
            int progress = task.status == Task.DONE ? 1000
                    : hls != null && hls.total > 0 ? 1000 * hls.finished / hls.total
                    : task.size > 0 ? (int) (1000 * task.done / task.size) : 0;
            bar.setProgress(progress);
            String s = bytes(task.done) + (task.size > 0 ? " / " + bytes(task.size) : "") + "  •  " + progress / 10 + "%";
            info.setTextColor(Ui.MUTED);
            switch (task.status) {
                case Task.RUNNING:
                    s += "\n⚡ " + bytes(task.speed) + "/s";
                    if (task.speed > 0 && task.size > 0) {
                        long left = (task.size - task.done) / task.speed;
                        s += String.format(Locale.US, "  •  %02d:%02d:%02d", left / 3600, left / 60 % 60, left % 60);
                    }
                    if (engine != null) s += "  •  " + engine.connections() + " 🔗";
                    break;
                case Task.QUEUED:
                    s += task.startAt > System.currentTimeMillis()
                            ? "\nمجدول: " + android.text.format.DateFormat.format("MM-dd HH:mm", task.startAt)
                            : "\nفي الانتظار";
                    break;
                case Task.PAUSED:
                    s += "\nمتوقف";
                    break;
                case Task.DONE:
                    s = bytes(task.size) + "  •  ✅ اكتمل";
                    break;
                default:
                    s += "\nخطأ: " + task.error;
                    info.setTextColor(Ui.ERROR);
            }
            info.setText(s);
            toggle.setText(task.status == Task.DONE ? "فتح"
                    : task.status == Task.RUNNING || task.status == Task.QUEUED ? "إيقاف مؤقت" : "استئناف");
        }
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            show();
            handler.postDelayed(this, 700);
        }
    };

    private void show() {
        List<Task> tasks = manager.list();
        boolean same = tasks.size() == list.getChildCount();
        for (int i = 0; same && i < tasks.size(); i++) same = list.getChildAt(i).getTag() == tasks.get(i);
        if (!same) {
            list.removeAllViews();
            cards.keySet().retainAll(tasks.stream().map(t -> t.id).collect(java.util.stream.Collectors.toSet()));
            for (Task t : tasks) {
                Card c = cards.computeIfAbsent(t.id, k -> new Card(t));
                c.view.setTag(t);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
                p.topMargin = Ui.dp(this, 10);
                list.addView(c.view, p);
            }
        }
        long speed = 0;
        for (Task t : tasks) {
            cards.get(t.id).update();
            if (t.status == Task.RUNNING) speed += t.speed;
        }
        total.setText("⚡ " + bytes(speed) + "/s");
        empty.setVisibility(tasks.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        manager = Manager.get(this);
        LinearLayout root = Ui.column(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = Ui.dp(this, 16);
        root.setPadding(pad, pad, pad, pad);
        root.addView(Ui.text(this, "المحمل السريع", 24, Ui.TEXT));
        total = Ui.text(this, "", 18, Ui.ACCENT);
        root.addView(total);
        LinearLayout row = new LinearLayout(this);
        row.addView(Ui.button(this, "+ تحميل", Ui.ACCENT, Ui.BG, () -> Dialogs.add(this, "", "", "", "")),
                new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 2));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 2);
        p.setMarginStart(Ui.dp(this, 8));
        row.addView(Ui.button(this, "المتصفح", Ui.CARD, Ui.TEXT,
                () -> startActivity(new Intent(this, BrowserActivity.class))), p);
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1);
        q.setMarginStart(Ui.dp(this, 8));
        row.addView(Ui.button(this, "⚙", Ui.CARD, Ui.TEXT, () -> Dialogs.settings(this)), q);
        root.addView(row);
        empty = Ui.text(this, "الصق رابطاً، أو شارك رابطاً إلى التطبيق، أو تصفح من المتصفح المدمج.\n"
                + "اضغط مطولاً على أي تحميل لخيارات أكثر.", 14, Ui.MUTED);
        empty.setPadding(0, pad, 0, 0);
        root.addView(empty);
        list = Ui.column(this);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        else if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        for (Task t : manager.list())
            if (t.status == Task.QUEUED) {
                manager.wake();
                break;
            }
        if (state == null) shared(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        shared(intent);
    }

    private void shared(Intent i) {
        if (!Intent.ACTION_SEND.equals(i.getAction())) return;
        String text = i.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) return;
        Matcher m = Pattern.compile("https?://\\S+").matcher(text);
        if (m.find()) Dialogs.add(this, m.group(), "", "", "");
    }

    /** Offers to download a link that was just copied. The clipboard is readable only with window focus. */
    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus) return;
        ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) return;
        String s = clip.getItemAt(0).getText().toString().trim();
        boolean file = s.matches("(?i)https?://\\S+\\.(apk|zip|rar|7z|mp4|mkv|webm|mp3|m4a|pdf|exe|iso|m3u8)([?#]\\S*)?");
        if (file && !s.equals(manager.prefs.getString("clip", ""))) {
            manager.prefs.edit().putString("clip", s).apply();
            Dialogs.add(this, s, "", "", "");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }
}
