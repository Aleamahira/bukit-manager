package com.bukit.manager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * Dekorasi header dashboard: dua garis kurva bukit tipis (sage & emerald
 * transparan) di bagian bawah header. Tenang, tanpa gradasi mencolok.
 */
public class HillsView extends View {

    private final Store.Theme theme;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public HillsView(Context ctx, Store.Theme theme) {
        super(ctx);
        this.theme = theme;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return;
        float density = getResources().getDisplayMetrics().density;

        // Kurva bukit belakang (sage).
        paint.setColor(withAlpha(theme.sage, 150));
        paint.setStrokeWidth(1.6f * density);
        canvas.drawPath(wave(w, h, 0.58f, 0.20f, 0.30f), paint);

        // Kurva bukit depan (emerald/primary transparan).
        paint.setColor(withAlpha(theme.primary, 90));
        paint.setStrokeWidth(1.6f * density);
        canvas.drawPath(wave(w, h, 0.74f, 0.16f, 0.68f), paint);
    }

    private Path wave(int w, int h, float baseY, float amp, float peakX) {
        Path p = new Path();
        p.moveTo(-w * 0.05f, h * (baseY + amp * 0.35f));
        p.quadTo(w * peakX, h * (baseY - amp), w * 0.62f, h * baseY);
        p.quadTo(w * 0.86f, h * (baseY + amp * 0.55f), w * 1.05f, h * (baseY - amp * 0.15f));
        return p;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
