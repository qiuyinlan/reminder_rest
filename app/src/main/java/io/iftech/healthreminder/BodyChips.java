package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 首页身体卡上「蛋糕 / 睡眠」两个小按钮的显示开关，默认都收在「⋯」里不显示。
 * 统计页日历顶上选的是看甜品还是看睡眠，也存在这里。
 */
final class BodyChips {
    static final String SWEET = "sweet";
    static final String SLEEP = "sleep";

    /** 统计页日历展示的模式。 */
    static final int BOARD_SWEET = 0;
    static final int BOARD_SLEEP = 1;

    private static final String PREFS = "body_chips";
    private static final String KEY_BOARD = "board_mode";

    private BodyChips() { }

    static boolean visible(Context context, String chip) {
        return prefs(context).getBoolean("show_" + chip, false);
    }

    static void setVisible(Context context, String chip, boolean on) {
        prefs(context).edit().putBoolean("show_" + chip, on).apply();
    }

    static int boardMode(Context context) {
        return prefs(context).getInt(KEY_BOARD, BOARD_SWEET);
    }

    static void setBoardMode(Context context, int mode) {
        prefs(context).edit().putInt(KEY_BOARD, mode).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
