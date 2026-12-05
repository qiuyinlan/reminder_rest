package io.iftech.healthreminder;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * 极简日历图标：圆角方框 + 顶部两个挂环 + 一根横线。
 * 不用 emoji——不同机型上 📅 会自带「17」这种日期，看起来像有数字。
 */
final class CalendarIconView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    CalendarIconView(Context context) {
        super(context);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float stroke = Math.max(dp(1.4f), w * 0.075f);
        paint.setStrokeWidth(stroke);
        paint.setColor(UiPalette.ACCENT);

        float inset = stroke / 2f;
        box.set(w * 0.10f, h * 0.24f, w * 0.90f, h - inset);
        float radius = w * 0.16f;
        canvas.drawRoundRect(box, radius, radius, paint);

        // 两个挂环
        canvas.drawLine(w * 0.32f, h * 0.08f, w * 0.32f, h * 0.30f, paint);
        canvas.drawLine(w * 0.68f, h * 0.08f, w * 0.68f, h * 0.30f, paint);

        // 表头横线
        canvas.drawLine(w * 0.16f, h * 0.44f, w * 0.84f, h * 0.44f, paint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
