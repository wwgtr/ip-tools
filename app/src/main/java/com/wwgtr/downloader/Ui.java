package com.wwgtr.downloader;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int BG = 0xFF0B1220, CARD = 0xFF162033;
    static final int TEXT = 0xFFF1F5F9, MUTED = 0xFF94A3B8, ACCENT = 0xFF22D3EE, ERROR = 0xFFF87171;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static GradientDrawable box(Context c, int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    static Button button(Context c, String label, int background, int color, Runnable action) {
        Button b = new Button(c);
        b.setText(label);
        b.setTextColor(color);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), box(c, background, 12), null));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static EditText field(LinearLayout parent, String hint, String value) {
        EditText e = new EditText(parent.getContext());
        e.setHint(hint);
        e.setText(value);
        parent.addView(e);
        return e;
    }
}
