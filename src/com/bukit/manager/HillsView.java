package com.bukit.manager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/**
 * Header dashboard: gradasi hijau zamrud, matahari terakota,
 * dan tiga lapis bukit bergelombang di bagian bawah.
 */
public class HillsView extends View {

    private final Store.Theme theme;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public HillsView(Context ctx, Store.Theme theme) {
        super(ctx);
        this.theme = theme;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return;

        // Langit: gradasi zamrud tua -> hijau bukit.
        paint.setShader(new LinearGradient(0, 0, w, h,
                theme.headerDark, theme.header, Shader.TileMode.CLAMP));
        paint.setStyle(Paint.Style.FILL);
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        // Matahari terakota di kanan atas.
        paint.setColor(theme.accent);
        canvas.drawCircle(w * 0.86f, h * 0.30f, h * 0.16f, paint);
        paint.setColor(Color.argb(60, 255, 255, 255));
        canvas.drawCircle(w * 0.86f, h * 0.30f, h * 0.23f, paint);

        // Tiga lapis bukit.
        drawHill(canvas, w, h, 0.62f, 0.16f, theme.hillLight, 0.55f);
        drawHill(canvas, w, h, 0.74f, 0.15f, theme.hillMid, 0.80f);
        drawHill(canvas, w, h, 0.86f, 0.13f, theme.headerDark, 1.0f);
    }

    private void drawHill(Canvas canvas, int w, int h, float baseY, float amp,
                          int color, float alpha) {
        Path p = new Path();
        p.moveTo(0, h);
        p.lineTo(0, h * baseY);
        // Gelombang halus dua punuk memakai kurva kuadratik.
        p.quadTo(w * 0.25f, h * (baseY - amp), w * 0.52f, h * baseY);
        p.quadTo(w * 0.78f, h * (baseY + amp * 0.55f), w, h * (baseY - amp * 0.35f));
        p.lineTo(w, h);
        p.close();
        paint.setColor(color);
        paint.setAlpha((int) (alpha * 255));
        canvas.drawPath(p, paint);
        paint.setAlpha(255);
    }
}
