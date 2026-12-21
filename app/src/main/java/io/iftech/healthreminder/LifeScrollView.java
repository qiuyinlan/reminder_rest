package io.iftech.healthreminder;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.ScrollView;

/** 「现在」页的竖向滚动容器：额外把手指按下/抬起状态告诉页面，用于两页停靠。 */
final class LifeScrollView extends ScrollView {
    interface TouchListener {
        void onTouch(boolean touching);
    }

    private TouchListener listener;
    private boolean touching;

    LifeScrollView(Context context) {
        super(context);
    }

    void setTouchListener(TouchListener listener) {
        this.listener = listener;
    }

    private void track(MotionEvent ev) {
        int action = ev.getActionMasked();
        boolean now;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) now = false;
        else now = true;
        if (now != touching) {
            touching = now;
            if (listener != null) listener.onTouch(now);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        track(ev);
        return super.dispatchTouchEvent(ev);
    }
}
