package com.wwgtr.iptools;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView type, address;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = Ui.column(this);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = Ui.dp(this, 16);
        page.setPadding(pad, pad, pad, pad);

        TextView title = Ui.text(this, "أدوات الشبكة", 26, Ui.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(title);
        page.addView(Ui.text(this, "تحليل وتشخيص شامل", 14, Ui.MUTED));

        LinearLayout hero = Ui.column(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF0E7490, 0xFF3730A3});
        g.setCornerRadius(Ui.dp(this, 22));
        hero.setBackground(Ui.touchable(this, g));
        hero.setPadding(pad + 4, pad + 4, pad + 4, pad + 4);
        type = Ui.text(this, "", 14, 0xFFCFFAFE);
        address = Ui.text(this, "", 28, Ui.TEXT);
        address.setTypeface(Typeface.DEFAULT_BOLD);
        address.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_LTR);
        hero.addView(type);
        hero.addView(address);
        hero.addView(Ui.text(this, "اضغط لعرض تفاصيل الشبكة", 12, 0xFFCFFAFE));
        hero.setOnClickListener(v -> open(Tool.INFO));
        page.addView(hero, Ui.params(this, -1, -2, 16));

        LinearLayout row = null;
        int column = 0;
        String group = "";
        for (Tool t : Tool.values()) {
            if (t == Tool.INFO) continue;
            if (!t.group.equals(group)) {
                pad(row, column);
                group = t.group;
                TextView head = Ui.text(this, group, 16, Ui.ACCENT);
                head.setTypeface(Typeface.DEFAULT_BOLD);
                page.addView(head, Ui.params(this, -1, -2, 22));
                column = 0;
            }
            if (column % 2 == 0) {
                row = new LinearLayout(this);
                page.addView(row, Ui.params(this, -1, -2, 12));
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            if (column % 2 == 1) p.setMarginStart(Ui.dp(this, 12));
            row.addView(tile(t), p);
            column++;
        }
        pad(row, column);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
    }

    /** Keeps a lone tile at half width. */
    private void pad(LinearLayout row, int column) {
        if (row == null || column % 2 == 0) return;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, 1, 1);
        p.setMarginStart(Ui.dp(this, 12));
        row.addView(new View(this), p);
    }

    @Override
    protected void onResume() {
        super.onResume();
        NetInfo n = NetInfo.read(this);
        type.setText(n.type);
        address.setText(n.localIp == null ? "—" : n.localIp);
        Extras.record(this);
    }

    private View tile(Tool t) {
        LinearLayout tile = Ui.column(this);
        tile.setBackground(Ui.touchable(this, Ui.box(this, Ui.CARD, 18)));
        int pad = Ui.dp(this, 14);
        tile.setPadding(pad, pad, pad, pad);
        tile.setGravity(Gravity.START);
        ImageView icon = new ImageView(this);
        icon.setImageResource(t.icon());
        icon.setImageTintList(ColorStateList.valueOf(t.color));
        icon.setBackground(Ui.box(this, (t.color & 0x00FFFFFF) | 0x26000000, 14));
        int inner = Ui.dp(this, 10);
        icon.setPadding(inner, inner, inner, inner);
        tile.addView(icon, Ui.dp(this, 46), Ui.dp(this, 46));
        tile.addView(Ui.text(this, t.title, 14, Ui.TEXT), Ui.params(this, -2, -2, 10));
        tile.setOnClickListener(v -> open(t));
        return tile;
    }

    private void open(Tool t) {
        startActivity(new Intent(this, ToolActivity.class).putExtra("tool", t.name()));
    }
}
