package io.iftech.healthreminder;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.HorizontalScrollView;

/**
 * 人生看板单行卡片：保留系统横向拖动的顺滑手感，
 * 松手时最多只对齐到相邻一张卡片，不会一次滑过好几张。
 */
final class LifePager extends HorizontalScrollView {
    interface Listener {
        void onPageSettled(int index);
    }

    private int pageWidth = 1;
    private int pageCount = 1;
    private int currentIndex;
    private float downX;
    private int startIndex;
    private int startScrollX;
    private Listener listener;

    LifePager(Context context) {
        super(context);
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
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            startIndex = currentIndex;
            startScrollX = getScrollX();
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        boolean handled = super.onTouchEvent(ev);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float dx = ev.getX() - downX;
            int scrolled = getScrollX() - startScrollX;
            int threshold = Math.max(1, Math.round(pageWidth * 0.12f));
            int target = startIndex;
            if (dx < -threshold || scrolled > threshold) target = startIndex + 1;
            else if (dx > threshold || scrolled < -threshold) target = startIndex - 1;
            target = Math.max(0, Math.min(pageCount - 1, target));
            if (getScrollX() != target * pageWidth) smoothScrollTo(target * pageWidth, 0);
            currentIndex = target;
            if (listener != null) listener.onPageSettled(target);
        }
        return handled;
    }

    @Override
    public void fling(int velocityX) {
        // 不使用默认 fling，松手后统一对齐到相邻一张卡片。
    }
}
