package io.iftech.healthreminder;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * 竖向拖动排序：长按行进入拖动（略微放大 + 抬到最上层），
 * 拖动过程中实时和上下相邻的行换位置，松手后把移动的格数交给页面保存。
 *
 * 容器里只允许放可排序的行（不要夹分隔线），否则换位会算错。
 */
final class VerticalDragSort implements View.OnTouchListener {

    /** 标记哪一行参与排序。 */
    static final Object TAG_ROW = new Object();

    interface Target {
        /** 轻点。 */
        void onTap();

        /** 拖动结束，steps 负数是往上、正数是往下。 */
        void onDragEnd(int steps);
    }

    private static final long HOLD_DELAY = 320L;

    private final Target target;
    private final float density;
    private final int slop;

    private float downRawY;
    private float startTop;
    private int startIndex;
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
                downRawY = event.getRawY();
                moved = false;
                cancelHold(view);
                hold = () -> beginDrag(view);
                view.postDelayed(hold, HOLD_DELAY);
                // 从按下就接管整段手势，否则后续长按、抬起事件不会回到这里
                return true;

            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    follow(view, event.getRawY());
                    return true;
                }
                if (Math.abs(event.getRawY() - downRawY) > slop) {
                    moved = true;
                    cancelHold(view);
                }
                return true;

            case MotionEvent.ACTION_UP:
                cancelHold(view);
                boolean wasDragging = dragging;
                boolean tapped = !moved && !wasDragging;
                int steps = endDrag(view);
                if (wasDragging) {
                    if (steps != 0) target.onDragEnd(steps);
                    return true;
                }
                if (tapped) {
                    target.onTap();
                    return true;
                }
                return false;

            case MotionEvent.ACTION_CANCEL:
                cancelHold(view);
                endDrag(view);
                return false;

            default:
                return false;
        }
    }

    private void beginDrag(View view) {
        ViewGroup parent = parentOf(view);
        if (parent == null) return;
        dragging = true;
        startTop = view.getTop();
        startIndex = sortableIndex(parent, view);
        parent.requestDisallowInterceptTouchEvent(true);
        view.animate().scaleX(1.03f).scaleY(1.03f).setDuration(90).start();
        // 抬到最上层，拖动时不会被下面几行盖住
        view.setTranslationZ(24f * density);
        view.setAlpha(0.96f);
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    /** 跟随手指，并跨过相邻行中线时立刻换位。 */
    private void follow(View view, float rawY) {
        dragOffset = rawY - downRawY;
        view.setTranslationY(startTop + dragOffset - view.getTop());
        swapIfCrossed(view);
    }

    /** 当前手指相对按下点的位移，换位后靠它重算位置。 */
    private float dragOffset;

    private void swapIfCrossed(View view) {
        ViewGroup parent = parentOf(view);
        if (parent == null) return;
        int index = sortableIndex(parent, view);
        float center = view.getTop() + view.getTranslationY() + view.getHeight() / 2f;

        View below = rowAt(parent, index + 1);
        if (below != null && center > below.getTop() + below.getHeight() / 2f) {
            moveToIndex(parent, view, below);
            return;
        }
        View above = rowAt(parent, index - 1);
        if (above != null && center < above.getTop() + above.getHeight() / 2f) {
            moveToIndex(parent, view, above);
        }
    }

    /** 换位后要按新的布局位置重算位移，行才不会跳。 */
    private void moveToIndex(ViewGroup parent, View view, View target) {
        int index = parent.indexOfChild(view);
        int targetIndex = parent.indexOfChild(target);
        if (index < 0 || targetIndex < 0 || index == targetIndex) return;
        parent.removeViewAt(index);
        // targetIndex 是目标行原本的索引；移除拖动行后，插到该索引即可落在目标行之后。
        parent.addView(view, targetIndex);
        view.setTranslationY(startTop + dragOffset - view.getTop());
    }

    /** 只按可排序行计数，避免卡片里混入非任务子 View 后步数错位。 */
    private int sortableIndex(ViewGroup parent, View target) {
        int index = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getTag() != TAG_ROW) continue;
            if (child == target) return index;
            index++;
        }
        return -1;
    }

    private View rowAt(ViewGroup parent, int index) {
        if (index < 0) return null;
        int current = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getTag() != TAG_ROW) continue;
            if (current == index) return child;
            current++;
        }
        return null;
    }

    /** 结束拖动，返回相对拖动开始时移动了几行。 */
    private int endDrag(View view) {
        boolean wasDragging = dragging;
        settle(view);
        if (!wasDragging) return 0;
        ViewGroup parent = parentOf(view);
        if (parent == null) return 0;
        return sortableIndex(parent, view) - startIndex;
    }

    private void settle(View view) {
        view.setTranslationY(0f);
        view.animate().scaleX(1f).scaleY(1f).setDuration(90).start();
        view.setAlpha(1f);
        view.setTranslationZ(0f);
        dragging = false;
    }

    private ViewGroup parentOf(View view) {
        return view.getParent() instanceof ViewGroup ? (ViewGroup) view.getParent() : null;
    }

    private void cancelHold(View view) {
        if (hold != null) {
            view.removeCallbacks(hold);
            hold = null;
        }
    }
}
