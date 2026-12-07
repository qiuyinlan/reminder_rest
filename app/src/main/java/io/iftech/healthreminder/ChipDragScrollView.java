package io.iftech.healthreminder;

import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.HorizontalScrollView;

/**
 * 顶部分类条：长按胶囊后左右拖动排序。
 *
 * 长按检测放在滚动容器自己身上，而不是挂在胶囊上：
 * 胶囊是子 View，横向滚动容器会抢触摸，长按经常直接被打断。
 */
final class ChipDragScrollView extends HorizontalScrollView {

    interface Callback {
        /** 长按命中了某个分类胶囊时返回 true。 */
        boolean onLongPressChip(float rawX, float rawY);

        /** 拖动过程中，手指当前的屏幕 X。 */
        void onDragChip(float rawX);

        /** 松手，保存顺序。 */
        void onReleaseChip();
    }

    private static final long HOLD_DELAY = 300L;

    private final int slop;
    private final int edge;
    private final Callback callback;
    private final Runnable hold;

    private float downX;
    private float downY;
    private boolean dragging;

    ChipDragScrollView(Context context, Callback callback) {
        super(context);
        this.callback = callback;
        float density = getResources().getDisplayMetrics().density;
        this.slop = (int) (8 * density);
        this.edge = (int) (48 * density);
        this.hold = () -> {
            if (callback.onLongPressChip(downX, downY)) {
                dragging = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
        };
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        // 已经进入拖动：所有事件都由自己接管，不再给子 View
        if (dragging) return true;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getRawX();
                downY = ev.getRawY();
                removeCallbacks(hold);
                postDelayed(hold, HOLD_DELAY);
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(ev.getRawX() - downX) > slop
                        || Math.abs(ev.getRawY() - downY) > slop) {
                    removeCallbacks(hold);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(hold);
                break;
            default:
                break;
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!dragging) return super.onTouchEvent(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                callback.onDragChip(ev.getRawX());
                autoScroll(ev.getRawX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                callback.onReleaseChip();
                return true;
            default:
                return true;
        }
    }

    /** 拖到左右边缘时自动滚一下，分类多的时候也能拖到头。 */
    private void autoScroll(float rawX) {
        int[] location = new int[2];
        getLocationOnScreen(location);
        if (rawX < location[0] + edge) {
            scrollBy(-14, 0);
        } else if (rawX > location[0] + getWidth() - edge) {
            scrollBy(14, 0);
        }
    }
}
