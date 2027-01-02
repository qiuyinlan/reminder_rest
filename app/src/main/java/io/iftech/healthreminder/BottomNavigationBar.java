package io.iftech.healthreminder;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

final class BottomNavigationBar {
    static final int HOME = 0;
    static final int TASKS = 1;
    static final int RECORDS = 2;
    static final int COMPANION = 3;
    static final int STATS = 4;
    static final int APP_CONTROL = 5;

    private static final String[] LABELS = {"首页", "任务", "记录", "专注", "统计", "管控"};

    private BottomNavigationBar() { }

    static LinearLayout.LayoutParams layout(Activity activity) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(activity, 64));
        params.setMargins(dp(activity, 14), 0, dp(activity, 14), dp(activity, 10));
        return params;
    }

    static LinearLayout create(Activity activity, int selected, Runnable... actions) {
        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(barBackground(activity));
        bar.setElevation(dp(activity, 2));
        for (int i = 0; i < LABELS.length; i++) {
            final int index = i;
            boolean active = i == selected;
            int color = active ? UiPalette.ACCENT : UiPalette.MUTED;
            LinearLayout cell = new LinearLayout(activity);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setFocusable(true);
            cell.setSelected(active);
            cell.setContentDescription(LABELS[i]);
            cell.setClickable(actions != null && i < actions.length && actions[i] != null);

            Icon icon = new Icon(activity, i, color);
            FrameLayout iconStage = new FrameLayout(activity);
            iconStage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            iconStage.setBackground(active
                    ? pill(activity, UiPalette.SOFT, 14)
                    : pill(activity, Color.TRANSPARENT, 14));
            iconStage.addView(icon, new FrameLayout.LayoutParams(-1, -1));
            cell.addView(iconStage, new LinearLayout.LayoutParams(dp(activity, 46), dp(activity, 24)));

            TextView label = new TextView(activity);
            label.setText(LABELS[i]);
            label.setTextSize(11);
            label.setLetterSpacing(0.02f);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setTextColor(color);
            label.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            label.setGravity(Gravity.CENTER);
            label.setIncludeFontPadding(false);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
            labelParams.topMargin = dp(activity, 2);
            cell.addView(label, labelParams);

            if (actions != null && i < actions.length && actions[i] != null) {
                FormKit.pressFeedback(cell, 16);
                cell.setOnClickListener(v -> actions[index].run());
            }
            bar.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
        }
        return bar;
    }

    /** 悬浮玻璃导航条：极淡渐变、四角圆角、极细描边。 */
    private static GradientDrawable barBackground(Activity activity) {
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                UiPalette.glassGradient());
        float radius = dp(activity, 24);
        shape.setCornerRadii(new float[]{radius, radius, radius, radius, radius, radius, radius, radius});
        shape.setStroke(dp(activity, 1), UiPalette.hairline());
        return shape;
    }

    private static GradientDrawable pill(Activity activity, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(UiPalette.surface(color));
        shape.setCornerRadius(dp(activity, radius));
        return shape;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static final class Icon extends View {
        private final int type;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Activity activity, int type, int color) {
            super(activity);
            this.type = type;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.2f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float density = getResources().getDisplayMetrics().density;
            float size = 22 * density;
            canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(density, density);
            switch (type) {
                case HOME: drawHome(canvas); break;
                case TASKS: drawTask(canvas); break;
                case RECORDS: drawRecords(canvas); break;
                case COMPANION: drawFocus(canvas); break;
                case STATS: drawStats(canvas); break;
                default: drawShield(canvas); break;
            }
            canvas.restore();
        }

        private void drawHome(Canvas canvas) {
            Path roof = new Path();
            roof.moveTo(3, 11);
            roof.lineTo(12, 3.5f);
            roof.lineTo(21, 11);
            canvas.drawPath(roof, paint);
            canvas.drawRoundRect(new RectF(5.5f, 10, 18.5f, 21), 1.5f, 1.5f, paint);
            canvas.drawLine(10, 21, 10, 15, paint);
            canvas.drawLine(14, 21, 14, 15, paint);
        }

        private void drawTask(Canvas canvas) {
            canvas.drawRoundRect(new RectF(4, 3.5f, 20, 20.5f), 2.2f, 2.2f, paint);
            canvas.drawLine(7.5f, 9, 10, 11.2f, paint);
            canvas.drawLine(10, 11.2f, 13.5f, 7, paint);
            canvas.drawLine(14.8f, 9.2f, 17.5f, 9.2f, paint);
            canvas.drawLine(7.5f, 15, 10, 17.2f, paint);
            canvas.drawLine(10, 17.2f, 13.5f, 13, paint);
            canvas.drawLine(14.8f, 15.2f, 17.5f, 15.2f, paint);
        }

        private void drawRecords(Canvas canvas) {
            canvas.drawLine(6, 5, 6, 19, paint);
            for (int y = 5; y <= 19; y += 7) {
                canvas.drawCircle(6, y, 1.5f, paint);
                canvas.drawLine(11, y, 21, y, paint);
            }
        }

        private void drawFocus(Canvas canvas) {
            canvas.drawCircle(12, 12, 9, paint);
            canvas.drawCircle(12, 12, 4.8f, paint);
            canvas.drawCircle(12, 12, 1.2f, paint);
        }

        private void drawStats(Canvas canvas) {
            canvas.drawCircle(12, 12, 9, paint);
            canvas.drawLine(12, 6.5f, 12, 12, paint);
            canvas.drawLine(12, 12, 16.5f, 14.5f, paint);
            canvas.drawCircle(12, 12, 1, paint);
        }

        private void drawShield(Canvas canvas) {
            Path shield = new Path();
            shield.moveTo(12, 3);
            shield.lineTo(20, 6);
            shield.lineTo(20, 12);
            shield.cubicTo(20, 17, 16.5f, 20, 12, 21.5f);
            shield.cubicTo(7.5f, 20, 4, 17, 4, 12);
            shield.lineTo(4, 6);
            shield.close();
            canvas.drawPath(shield, paint);
            canvas.drawLine(9.2f, 12.2f, 11.2f, 14.2f, paint);
            canvas.drawLine(11.2f, 14.2f, 15.4f, 9.6f, paint);
        }
    }
}
