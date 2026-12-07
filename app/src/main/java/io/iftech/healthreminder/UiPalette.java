package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;

/**
 * 主题调色板：支持「深绿」（原版磨砂深绿）与「浅绿」（清新薄荷绿）两套主题。
 * 所有颜色字段都是可变静态字段，切换主题时会整体替换；各页面在构建 UI 时
 * 读取当前值，所以切换后需要重建界面（设置页会自动重启到主页）。
 */
final class UiPalette {
    static final String THEME_DARK = "deep_green";
    static final String THEME_LIGHT = "light_green";
    private static final String KEY_THEME = "theme_palette";
    private static final String PREFS = "reminder_settings";

    // ---- 当前生效颜色（由 applyTheme 整体替换）----
    static int ACCENT = 0xff1f8a5f;
    static int PAGE = 0xffeef8f1;
    static int PAGE_LIGHT = 0xfff6fcf8;
    static int SOFT = 0xffd7f0e1;
    static int PALE = 0xffe7f7ee;
    static int SURFACE = 0xffffffff;
    static int INK = 0xff133226;
    static int MUTED = 0xff5c7c6e;
    static int BORDER = 0xffcfe9da;
    static int DISABLED = 0xffbcd3c7;
    static int WARN = 0xffa4672a;
    /** 睡眠专用蓝：月亮和分数都用它。 */
    static final int SLEEP_BLUE = 0xff4f8fd8;
    static int WARN_SOFT = 0xfffff2e2;
    static int WARN_BORDER = 0xffeccba2;
    /** 陪伴类目色（统计页汇总、时间线）。 */
    static int COMPANION = 0xff8a5bab;
    /** 经期在日历上的粉色连线与文字色。 */
    static int PERIOD_FILL = 0xfff8d3e1;
    static int PERIOD_INK = 0xffb04570;
    static int PERIOD_STRONG = 0xffd8739b;
    /** 倒计时数字色（比主色更深/更亮，保证数字醒目）。 */
    static int COUNTDOWN_INK = 0xff125f45;

    private static boolean darkTheme;
    private static int[] pageGradient = {0xfff6fcf8, 0xffeef8f1, 0xffe9f6ef};
    private static int[] headGradient = {0xffe6f7ee, 0xffddf1ea, 0xffe9f6f2};
    /** 玻璃卡片：极淡渐变白，营造磨砂玻璃的柔光感。 */
    private static int[] glassGradient = {0xffffffff, 0xfff2faf5};
    /** 主状态卡：带一点点主题色的柔光渐变。 */
    private static int[] heroGradient = {0xffdaf3e7, 0xfff4fcf9};
    /** 卡片内的极细分隔线/描边。 */
    private static int hairlineColor = 0x66b9dfcd;
    private static int[] catInk = {0xff247a88, 0xff4859b0, 0xff1f7d55, 0xff94650f, 0xff76439a, 0xffaa4a3d, 0xff0f6b4b, 0xffa3239c};
    private static int[] catFill = {0xffd9f0f3, 0xffe3e8fb, 0xffd8f2e4, 0xfffdeed2, 0xfff0e2f7, 0xfffbe3e1, 0xffcdf1de, 0xfff8ddf7};
    private static int[] catStroke = {0xffa8dbe2, 0xffb8c3ee, 0xffa7dfc2, 0xffeed0a2, 0xffdbbfe9, 0xfff0beb8, 0xffa9dfc4, 0xffeeb3ea};

    private UiPalette() { }

    static void load(Context context) {
        applyTheme(prefs(context).getString(KEY_THEME, THEME_LIGHT));
    }

    static String theme(Context context) {
        return prefs(context).getString(KEY_THEME, THEME_LIGHT);
    }

    static void setTheme(Context context, String theme) {
        prefs(context).edit().putString(KEY_THEME, theme).apply();
        applyTheme(theme);
    }

    static boolean isDark() {
        return darkTheme;
    }

    static void applyTheme(String theme) {
        if (THEME_DARK.equals(theme)) {
            darkTheme = true;
            ACCENT = 0xff00d78a;
            PAGE = 0xff031d17;
            PAGE_LIGHT = 0xff073126;
            SOFT = 0xff124635;
            PALE = 0xff0c382b;
            SURFACE = 0xe61a3a30;
            INK = 0xfff2f8f3;
            MUTED = 0xffb0c8ba;
            BORDER = 0x667de1b1;
            DISABLED = 0xff537568;
            WARN = 0xffe8987f;
            WARN_SOFT = 0xff402c24;
            WARN_BORDER = 0xffaa7152;
            COMPANION = 0xffd7a6eb;
            PERIOD_FILL = 0xff4a2534;
            PERIOD_INK = 0xfff7b6cd;
            PERIOD_STRONG = 0xffc46a92;
            COUNTDOWN_INK = 0xff8cecc0;
            pageGradient = new int[]{PAGE_LIGHT, PAGE, 0xff02140f};
            headGradient = new int[]{0xff0b3e2a, 0xff12352c, 0xff072b1d};
            glassGradient = new int[]{0xff1c3d33, 0xff0f2b23};
            heroGradient = new int[]{0xff0f4d35, 0xff06291b};
            hairlineColor = 0x33a5e8c0;
            catInk = new int[]{0xff2ec4d6, 0xff7f9cff, 0xff34d399, 0xffffc247, 0xffc084fc, 0xffff8a80, 0xff1fbf8f, 0xffe879c8};
            catFill = new int[]{0xff23565e, 0xff343c66, 0xff20553f, 0xff5c4526, 0xff4d3560, 0xff5c3733, 0xff1f4a3c, 0xff5a2b56};
            catStroke = new int[]{0xff4d8f99, 0xff6a78b5, 0xff4a8f6b, 0xffa3823f, 0xff8c64a8, 0xffa0655b, 0xff3d8a6c, 0xff9c5a96};
        } else {
            darkTheme = false;
            ACCENT = 0xff4caf7d;
            PAGE = 0xffffffff;
            PAGE_LIGHT = 0xffffffff;
            SOFT = 0xffddf2e6;
            PALE = 0xffe8f5ee;
            SURFACE = 0xfff2fbf6;
            INK = 0xff3d5a4c;
            MUTED = 0xff8faa9c;
            BORDER = 0xffddede3;
            DISABLED = 0xffc4d8cc;
            WARN = 0xffa97545;
            WARN_SOFT = 0xfffdf4e6;
            WARN_BORDER = 0xffefdcc0;
            COMPANION = 0xff8a5bab;
            PERIOD_FILL = 0xfff2dfe6;
            PERIOD_INK = 0xff9a6379;
            PERIOD_STRONG = 0xffc1849b;
            COUNTDOWN_INK = 0xff3d8a63;
            pageGradient = new int[]{0xffffffff, 0xfffbfefc, 0xfff6fcf9};
            headGradient = new int[]{0xffe4f6ec, 0xfff2fbf6, 0xfffbfefc};
            glassGradient = new int[]{0xffeefaf3, 0xffe2f5ea};
            heroGradient = new int[]{0xffd9f2e4, 0xffeefaf3};
            hairlineColor = 0x55b9dcc8;
            catInk = new int[]{0xff0ea5b7, 0xff5b7cfa, 0xff12b76a, 0xffd99a00, 0xff9b51e0, 0xfff0645a, 0xff0b8f63, 0xffd946ef};
            catFill = new int[]{0xffd6f6fb, 0xffe0e8ff, 0xffd9fbe7, 0xfffff3d1, 0xfff3e4ff, 0xffffe0dc, 0xffcbf0dd, 0xfff9dcff};
            catStroke = new int[]{0xff9fe6f0, 0xffb9c8ff, 0xffa9f0c8, 0xfff7d98a, 0xffdfc2fb, 0xfffbbfb8, 0xffa5dfc4, 0xffeeb6f8};
        }
    }

    /** 白色/近白色统一映射为当前主题的卡片底色（浅绿=白，深绿=深玻璃）。 */
    static int surface(int color) {
        return color == 0xffffffff || color == 0xfffefefe ? SURFACE : color;
    }

    /** Readable input surface shared by editable fields across screens and dialogs. */
    static GradientDrawable inputBackground(Context context, int lightFill, int radiusDp) {
        float density = context.getResources().getDisplayMetrics().density;
        GradientDrawable background = new GradientDrawable();
        background.setColor(darkTheme ? 0xff1b493b : surface(lightFill));
        background.setCornerRadius(Math.round(radiusDp * density));
        background.setStroke(Math.max(1, Math.round(density)), darkTheme ? ACCENT : BORDER);
        return background;
    }

    /** 页面渐变背景。 */
    static GradientDrawable page() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, pageGradient.clone());
    }

    /** 头部/汇总卡渐变颜色（浅绿为薄荷白渐变，深绿为深绿玻璃渐变）。 */
    static int[] headGradient() {
        return headGradient.clone();
    }

    /** 玻璃卡片渐变（极淡的上下渐变，制造柔光玻璃质感）。 */
    static int[] glassGradient() {
        return glassGradient.clone();
    }

    /** 主状态卡渐变（比普通卡片多一点主题色调）。 */
    static int[] heroGradient() {
        return heroGradient.clone();
    }

    /** 卡片内部极细分隔线颜色。 */
    static int hairline() {
        return hairlineColor;
    }

    /** 颜色混合：以 base 为底、按比例混入 overlay，用于给卡片叠一层极淡的类目色。 */
    static int blend(int base, int overlay, float overlayAmount) {
        float keep = 1f - overlayAmount;
        int r = Math.round(((base >> 16) & 0xff) * keep + ((overlay >> 16) & 0xff) * overlayAmount);
        int g = Math.round(((base >> 8) & 0xff) * keep + ((overlay >> 8) & 0xff) * overlayAmount);
        int b = Math.round((base & 0xff) * keep + (overlay & 0xff) * overlayAmount);
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    // ---- 分类颜色（事项图标/时间线）----
    static int categoryKind(String title) {
        if (title == null) return CAT_OTHER;
        if (title.contains("水") || title.contains("喝")) return CAT_WATER;
        if (title.contains("眼") || title.contains("看")) return CAT_EYES;
        if (title.contains("专注陪伴")) return CAT_FOCUS;
        if (title.contains("陪伴")) return CAT_COMPANION;
        if (title.contains("走") || title.contains("活动")) return CAT_WALK;
        if (title.contains("颈") || title.contains("肩")) return CAT_NECK;
        if (title.contains("放松") || title.contains("呼吸")) return CAT_RELAX;
        return CAT_OTHER;
    }

    static int categoryInk(int kind) {
        return kind < catInk.length ? catInk[kind] : catInk[CAT_OTHER];
    }

    static int categoryFill(int kind) {
        return kind < catFill.length ? catFill[kind] : catFill[CAT_OTHER];
    }

    /**
     * 分类分组卡片底色：很淡的分类色（beta227 那一版）。
     * 不要用 categoryStroke 那种中等粉彩，出来很艳、很丑。
     */
    static int categoryCard(int kind) {
        return cardAlpha(categoryFill(kind));
    }

    /** 子任务底带：只比卡片深一点点，同色相，看得出来但不抢眼。 */
    static int categoryBand(int kind) {
        return mix(categoryFill(kind), categoryStroke(kind), 0.40f);
    }

    /** 分类标签/胶囊的淡色底，比卡片再轻一档，但同样保留自身色相。 */
    static int categoryTint(int kind) {
        int base = darkTheme ? SURFACE : 0xffffffff;
        return mix(base, categoryFill(kind), 0.70f);
    }

    /** 卡片底色统一加透明度：深色主题更透，浅色主题几乎实心。 */
    private static int cardAlpha(int color) {
        int alpha = darkTheme ? 0xD0 : 0xE6;
        return (alpha << 24) | (color & 0xffffff);
    }

    /** 两种颜色按比例混合。 */
    private static int mix(int base, int overlay, float ratio) {
        int r = Math.round(((base >> 16) & 0xff) * (1 - ratio) + ((overlay >> 16) & 0xff) * ratio);
        int g = Math.round(((base >> 8) & 0xff) * (1 - ratio) + ((overlay >> 8) & 0xff) * ratio);
        int b = Math.round((base & 0xff) * (1 - ratio) + (overlay & 0xff) * ratio);
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    /** 子任务底带：比卡片底色再深一点，保留原透明度。 */
    static int deepen(int color, float amount) {
        int a = (color >>> 24) & 0xff;
        int r = Math.round(((color >> 16) & 0xff) * (1 - amount));
        int g = Math.round(((color >> 8) & 0xff) * (1 - amount));
        int b = Math.round((color & 0xff) * (1 - amount));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** 微习惯卡片底色：很淡的紫（白底 20%），和 beta227 一致。 */
    static int habitCard() {
        int base = darkTheme ? SURFACE : 0xffffffff;
        return cardAlpha(mix(base, 0xffa56bff, darkTheme ? 0.30f : 0.20f));
    }

    /** 不区分配色时的统一卡底色：淡主题绿，代替原来的紫卡。 */
    static int accentCard() {
        int base = darkTheme ? SURFACE : 0xffffffff;
        return cardAlpha(mix(base, ACCENT, darkTheme ? 0.34f : 0.22f));
    }

    /** 微习惯子任务底带：紫卡再深一点点。 */
    static int habitBand() {
        int base = darkTheme ? SURFACE : 0xffffffff;
        // 子任务只比微习惯卡片略深，用于表示层级；不再造成整块发暗的错觉。
        return mix(base, 0xffa56bff, darkTheme ? 0.36f : 0.25f);
    }

    /** 不区分配色时的统一子任务底带：淡绿再深一点点。 */
    static int accentBand() {
        int base = darkTheme ? SURFACE : 0xffffffff;
        return mix(base, ACCENT, darkTheme ? 0.46f : 0.34f);
    }

    static int categoryStroke(int kind) {
        return kind < catStroke.length ? catStroke[kind] : catStroke[CAT_OTHER];
    }

    /** 可选的类目色数量（事项自选颜色的取值范围）。 */
    static final int COLOR_COUNT = 8;

    /**
     * 事项颜色的最终类目编号：用户在事项里选过就用自选色，否则按标题自动归类。
     */
    static int colorKind(int overrideKind, String title) {
        return overrideKind >= 0 && overrideKind < COLOR_COUNT ? overrideKind : categoryKind(title);
    }

    /** 应用系统栏外观：浅色主题用深色图标，深色主题用浅色图标。 */
    static void applyWindow(Window window) {
        window.setStatusBarColor(PAGE);
        window.setNavigationBarColor(PAGE);
        window.setBackgroundDrawable(page());
        int lightIcons = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        window.getDecorView().setSystemUiVisibility(darkTheme ? 0 : lightIcons);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            // Android 15 enforces edge-to-edge for targetSdk 35. Protect the
            // stable content container so replacing a page keeps its safe area.
            window.setDecorFitsSystemWindows(false);
            View content = window.getDecorView().findViewById(android.R.id.content);
            if (content != null) {
                content.setOnApplyWindowInsetsListener((view, insets) -> {
                    android.graphics.Insets safe = insets.getInsets(
                            android.view.WindowInsets.Type.systemBars()
                                    | android.view.WindowInsets.Type.displayCutout()
                                    | android.view.WindowInsets.Type.ime());
                    view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                    return android.view.WindowInsets.CONSUMED;
                });
                content.requestApplyInsets();
            }
        }
    }

    static final int CAT_WATER = 0;
    static final int CAT_EYES = 1;
    static final int CAT_WALK = 2;
    static final int CAT_NECK = 3;
    static final int CAT_RELAX = 4;
    static final int CAT_OTHER = 5;
    static final int CAT_COMPANION = 6;
    static final int CAT_FOCUS = 7;

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, 0);
    }
}
