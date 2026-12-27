package com.wwgtr.iptools;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import androidx.core.content.FileProvider;

import com.wwgtr.iptools.core.LineStats;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** A4 PDF of the line monitor, to hand to the internet provider. */
final class Report {
    private Report() {}

    private static final class Writer {
        final PdfDocument doc = new PdfDocument();
        final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        PdfDocument.Page page;
        Canvas canvas;
        int y, number;

        void newPage() {
            if (page != null) doc.finishPage(page);
            page = doc.startPage(new PdfDocument.PageInfo.Builder(595, 842, ++number).create());
            canvas = page.getCanvas();
            y = 40;
        }

        void text(String s, float size, int color) {
            paint.setTextSize(size);
            paint.setColor(color);
            StaticLayout l = StaticLayout.Builder.obtain(s, 0, s.length(), paint, 515)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(android.text.TextDirectionHeuristics.RTL).build();
            if (y + l.getHeight() > 802) newPage();
            canvas.save();
            canvas.translate(40, y);
            l.draw(canvas);
            canvas.restore();
            y += l.getHeight() + 5;
        }

        /** Latency over time, each column is the average of its samples and red marks loss. */
        void chart(LineStats s) {
            if (y + 140 > 802) newPage();
            int columns = Math.min(515, s.latency.size());
            float top = 1;
            float[] values = new float[columns];
            boolean[] lost = new boolean[columns];
            for (int i = 0; i < columns; i++) {
                int from = i * s.latency.size() / columns, to = (i + 1) * s.latency.size() / columns, count = 0;
                for (int k = from; k < to; k++) {
                    float v = s.latency.get(k);
                    if (v < 0) lost[i] = true;
                    else {
                        values[i] += v;
                        count++;
                    }
                }
                if (count > 0) values[i] /= count;
                top = Math.max(top, values[i]);
            }
            Paint p = new Paint();
            float width = 515f / columns;
            for (int i = 0; i < columns; i++) {
                p.setColor(lost[i] ? 0xFFD32F2F : 0xFF0E7490);
                float h = lost[i] ? 110 : 110 * values[i] / top;
                canvas.drawRect(40 + i * width, y + 110 - h, 40 + (i + 1) * width, y + 110, p);
            }
            y += 115;
            text("الاستجابة عبر الزمن، أعلى قيمة " + Math.round(top) + " ms، الأحمر فقدان اتصال", 9, 0xFF555555);
        }
    }

    static void share(Context c) throws IOException {
        LineStats s = LineStats.of(LineService.rows(c));
        Writer w = new Writer();
        w.newPage();
        w.text("تقرير جودة خط الإنترنت", 20, 0xFF0D5C75);
        for (String line : s.summary()) w.text(line, 12, 0xFF000000);
        if (!s.latency.isEmpty()) w.chart(s);
        w.text("حسب ساعة اليوم", 15, 0xFF0D5C75);
        for (String line : s.hours()) w.text(line, 11, 0xFF000000);
        w.text("سجل الانقطاعات", 15, 0xFF0D5C75);
        if (s.outageList.isEmpty()) w.text("لم تُسجل انقطاعات.", 11, 0xFF000000);
        for (String line : s.outageList) w.text(line, 11, 0xFF000000);
        w.text("طريقة القياس: Ping إلى 1.1.1.1 وإلى الراوتر كل 10 ثوانٍ من هاتف عبر الشبكة.", 9, 0xFF555555);
        w.doc.finishPage(w.page);
        File file = new File(c.getCacheDir(), "line-report.pdf");
        try (FileOutputStream o = new FileOutputStream(file)) {
            w.doc.writeTo(o);
        } finally {
            w.doc.close();
        }
        Uri uri = FileProvider.getUriForFile(c, c.getPackageName() + ".files", file);
        c.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("application/pdf")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "تقرير الخط"));
    }
}
