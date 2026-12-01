package io.iftech.healthreminder;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * 实心月牙：自己画形状再填色，比字体里的 ☾（只有描边）更实。
 * 颜色和透明度都能设，统计日历靠 alpha 表示睡眠分数深浅。
 */
final class MoonView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF outer = new RectF();
    private final RectF inner = new RectF();

    MoonView(Context context) {
        super(context);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiPalette.SLEEP_BLUE);
    }

    void setMoonColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        if (width <= 0 || height <= 0) return;

        float radius = Math.min(width, height) * 0.46f;
        float cx = width / 2f;
        float cy = height / 2f;

        path.reset();
        // 外边：左半圆，从底部经左侧绕到顶部
        outer.set(cx - radius, cy - radius, cx + radius, cy + radius);
        path.addArc(outer, 90f, 180f);
        // 内边：偏右一点的小圆，反向回来，挖出月牙的缺口
        float innerRadius = radius * 0.84f;
        float shift = radius * 0.44f;
        inner.set(cx - innerRadius + shift, cy - innerRadius,
                cx + innerRadius + shift, cy + innerRadius);
        path.arcTo(inner, 270f, -180f);
        path.close();

        canvas.drawPath(path, paint);
    }
}
