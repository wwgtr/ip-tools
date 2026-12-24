package com.wwgtr.iptools;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Bar chart of the last 60 ping times; a red bar is a lost packet. */
final class PingGraph extends View {
    private final List<Float> samples = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final String unit;

    PingGraph(Context c, String unit) {
        super(c);
        this.unit = unit;
    }

    void add(float ms) {
        samples.add(ms);
        if (samples.size() > 60) samples.remove(0);
        invalidate();
    }

    void clear() {
        samples.clear();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float max = 10;
        for (float s : samples) max = Math.max(max, s);
        float inset = 12 * getResources().getDisplayMetrics().density;
        float w = (getWidth() - 2 * inset) / 60f, h = getHeight() - inset;
        float text = 12 * getResources().getDisplayMetrics().scaledDensity;
        for (int i = 0; i < samples.size(); i++) {
            float s = samples.get(i);
            paint.setColor(s < 0 ? 0xFFF87171 : Ui.ACCENT);
            float bar = s < 0 ? h - text * 1.5f : (h - text * 1.5f) * s / max;
            canvas.drawRect(inset + i * w + 1, h - bar, inset + (i + 1) * w - 1, h, paint);
        }
        paint.setColor(Ui.MUTED);
        paint.setTextSize(text);
        canvas.drawText((int) max + " " + unit, inset, text + inset / 2, paint);
    }
}
