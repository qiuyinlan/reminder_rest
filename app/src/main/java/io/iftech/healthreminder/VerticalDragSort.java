package io.iftech.healthreminder;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * 竖向拖动排序：长按行进入拖动，往上/下拖到目标位置松手。
 * 长按但没拖动 = 打开长按菜单；轻点 = 正常点击。
 * 行在 ScrollView 里，所以长按后要先禁止父容器拦截触摸。
 */
final class VerticalDragSort implements View.OnTouchListener {

    interface Target {
        /** 轻点。 */
        void onTap();

        /** 长按但没拖动。 */
        void onHoldMenu();

        /** 拖动结束，steps 负数是往上、正数是往下。 */
        void onDragEnd(int steps);
    }

    private static final long HOLD_DELAY = 380L;

    private final Target target;
    private final float density;
    private final int slop;

    private float downY;
    private boolean moved;
    private boolean dragging;
    private Runnable hold;

    VerticalDragSort(View host, Target target) {
        this.target = target;
        this.density = host.getResources().getDisplayMetrics().density;
        this.slop = (int) (10 * density);
    }

    @Override
    public boolean onTouch(final View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downY = event.getY();
                moved = false;
                dragging = false;
                cancelHold(view);
                hold = () -> {
                    dragging = true;
                    view.getParent().requestDisallowInterceptTouchEvent(true);
                    view.animate().scaleX(1.02f).scaleY(1.02f).setDuration(90).start();
                    view.setAlpha(0.9f);
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                };
                view.postDelayed(hold, HOLD_DELAY);
                // 从按下开始接管整段手势，否则 View 不会把后续长按/抬起事件继续交回来。
                return true;

            case MotionEvent.ACTION_MOVE:
                float dy = event.getY() - downY;
                if (dragging) {
                    view.setTranslationY(dy);
                    return true;
                }
                if (Math.abs(dy) > slop) {
                    moved = true;
                    cancelHold(view);
                }
                return true;

            case MotionEvent.ACTION_UP:
                cancelHold(view);
                float total = event.getY() - downY;
                boolean wasDragging = dragging;
                settle(view);
                if (wasDragging) {
                    int rowHeight = view.getHeight() > 0 ? view.getHeight() : (int) (54 * density);
                    int steps = Math.round(total / Math.max(1, rowHeight));
                    if (steps != 0) target.onDragEnd(steps);
                    else target.onHoldMenu();
                    return true;
                }
                if (!moved) {
                    target.onTap();
                    return true;
                }
                return false;

            case MotionEvent.ACTION_CANCEL:
                cancelHold(view);
                settle(view);
                return false;

            default:
                return false;
        }
    }

    private void settle(View view) {
        view.setTranslationY(0f);
        view.animate().scaleX(1f).scaleY(1f).setDuration(90).start();
        view.setAlpha(1f);
        dragging = false;
    }

    private void cancelHold(View view) {
        if (hold != null) {
            view.removeCallbacks(hold);
            hold = null;
        }
    }
}
