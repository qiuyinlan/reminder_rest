package io.iftech.healthreminder;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.HorizontalScrollView;

/**
 * 人生看板单行卡片：一次滑动最多只移动到相邻一张卡片，并自动对齐到卡片边界。
 * 纵向手势不拦截，交给外层 ScrollView，保证还能往下滑到支线区域。
 */
final class LifePager extends HorizontalScrollView {
    interface Listener {
        void onPageSettled(int index);
    }

    private final int touchSlop;
    private int pageWidth = 1;
    private int pageCount = 1;
    private int currentIndex;
    private float downX;
    private float downY;
    private int startScrollX;
    private int startIndex;
    private boolean dragging;
    private Listener listener;

    LifePager(Context context) {
        super(context);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setHorizontalScrollBarEnabled(false);
        setFillViewport(true);
        setOverScrollMode(OVER_SCROLL_NEVER);
    }

    void configure(int pageWidth, int pageCount, int initialIndex, Listener listener) {
        this.pageWidth = Math.max(1, pageWidth);
        this.pageCount = Math.max(1, pageCount);
        this.currentIndex = Math.max(0, Math.min(this.pageCount - 1, initialIndex));
        this.listener = listener;
        post(() -> scrollTo(this.currentIndex * this.pageWidth, 0));
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
            startIndex = currentIndex;
            startScrollX = getScrollX();
            dragging = false;
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE && !dragging) {
            float dx = Math.abs(ev.getX() - downX);
            float dy = Math.abs(ev.getY() - downY);
            if (dx > touchSlop && dx > dy * 1.2f && pageCount > 1) {
                dragging = true;
                ViewParent parent = getParent();
                if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            // 不抢 DOWN，竖向滑动仍然交给外层 ScrollView。
            return false;
        }
        if (!dragging) return false;
        if (action == MotionEvent.ACTION_MOVE) {
            float dx = downX - ev.getX();
            int minX = Math.max(0, startIndex - 1) * pageWidth;
            int maxX = Math.min(pageCount - 1, startIndex + 1) * pageWidth;
            int targetX = (int) (startScrollX + dx);
            scrollTo(Math.max(minX, Math.min(maxX, targetX)), 0);
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float dx = downX - ev.getX();
            int target = startIndex;
            if (action == MotionEvent.ACTION_UP && dx > pageWidth * 0.18f) target = startIndex + 1;
            else if (action == MotionEvent.ACTION_UP && dx < -pageWidth * 0.18f) target = startIndex - 1;
            target = Math.max(0, Math.min(pageCount - 1, target));
            smoothScrollTo(target * pageWidth, 0);
            currentIndex = target;
            dragging = false;
            ViewParent parent = getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
            if (listener != null) listener.onPageSettled(target);
            return true;
        }
        return true;
    }
}
