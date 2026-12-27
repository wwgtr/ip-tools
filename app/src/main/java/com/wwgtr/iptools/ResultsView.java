package com.wwgtr.iptools;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Shows tool output as cards: a blank line starts a new card, "label: value" becomes a row. */
final class ResultsView extends ScrollView {
    private final LinearLayout list;
    private final StringBuilder raw = new StringBuilder();
    private LinearLayout card;
    private TextView terminal;

    ResultsView(Context c) {
        super(c);
        list = Ui.column(c);
        addView(list);
    }

    String text() {
        return raw.toString();
    }

    void clear() {
        raw.setLength(0);
        list.removeAllViews();
        card = null;
        terminal = null;
    }

    /** Appends a line to one monospace block, as a terminal would. */
    void console(String line) {
        raw.append(line).append('\n');
        // a new block every so often keeps long outputs responsive
        if (terminal == null || terminal.getLineCount() > 200) {
            card = null;
            terminal = value("", 11);
            terminal.setTypeface(Typeface.MONOSPACE);
            terminal.setTextDirection(View.TEXT_DIRECTION_LTR);
            card().addView(terminal);
        }
        terminal.append(terminal.length() == 0 ? line : "\n" + line);
    }

    void add(String chunk) {
        raw.append(chunk).append('\n');
        String[] lines = chunk.split("\n", -1);
        if (lines.length > 25) { // long free text such as Whois
            card = null;
            TextView t = value(chunk.trim(), 12);
            t.setTypeface(Typeface.MONOSPACE);
            card().addView(t);
            card = null;
            return;
        }
        for (String line : lines) {
            if (line.trim().isEmpty()) card = null;
            else row(line.trim());
        }
    }

    private LinearLayout card() {
        if (card == null) {
            Context c = getContext();
            card = Ui.column(c);
            card.setBackground(Ui.box(c, Ui.CARD, 16));
            card.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
            list.addView(card, Ui.params(c, -1, -2, 10));
        }
        return card;
    }

    private TextView value(String s, float sp) {
        TextView t = Ui.text(getContext(), s, sp, Ui.TEXT);
        t.setTextIsSelectable(true);
        t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_LTR);
        return t;
    }

    private void row(String line) {
        Context c = getContext();
        LinearLayout box = card();
        if (box.getChildCount() > 0) {
            View divider = new View(c);
            divider.setBackgroundColor(Ui.LINE);
            box.addView(divider, -1, 1);
        }
        int at = line.indexOf(": ");
        View row;
        if (at > 0 && at < 30) {
            String label = line.substring(0, at), v = line.substring(at + 2).trim();
            LinearLayout pair = new LinearLayout(c);
            boolean stacked = v.length() > 22;
            if (stacked) pair.setOrientation(LinearLayout.VERTICAL);
            pair.addView(Ui.text(c, label, 13, Ui.MUTED), stacked ? -2 : 0, -2);
            if (!stacked) ((LinearLayout.LayoutParams) pair.getChildAt(0).getLayoutParams()).weight = 1;
            pair.addView(value(v, 15), -2, -2);
            row = pair;
        } else if (line.endsWith(":")) {
            row = Ui.text(c, line.substring(0, line.length() - 1), 13, Ui.ACCENT);
        } else if (line.startsWith("http://") || line.startsWith("https://")) {
            TextView t = Ui.text(c, line + "  ↗", 16, Ui.ACCENT);
            t.setTextDirection(View.TEXT_DIRECTION_LTR);
            t.setOnClickListener(v -> {
                try {
                    c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(line)));
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(c, "لا يوجد متصفح", Toast.LENGTH_SHORT).show();
                }
            });
            row = t;
        } else {
            TextView t = value(line, 15);
            t.setGravity(Gravity.START);
            row = t;
        }
        row.setPadding(0, Ui.dp(c, 9), 0, Ui.dp(c, 9));
        box.addView(row, -1, -2);
    }
}
