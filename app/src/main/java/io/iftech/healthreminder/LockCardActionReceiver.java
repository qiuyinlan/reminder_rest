package io.iftech.healthreminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 锁屏通知里点某一行时进来：改完成状态，再把通知刷新一遍。 */
public final class LockCardActionReceiver extends BroadcastReceiver {

    static final String ACTION_TOGGLE = "io.iftech.healthreminder.action.LOCK_CARD_TOGGLE";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_TOGGLE.equals(intent.getAction())) return;
        int kind = intent.getIntExtra("kind", 0);
        int id = intent.getIntExtra("id", -1);
        if (id < 0) return;
        LockCardActions.toggle(context, kind, id);
        LockCardNotification.refresh(context);
    }
}
