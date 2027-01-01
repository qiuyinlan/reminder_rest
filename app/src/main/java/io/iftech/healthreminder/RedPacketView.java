package io.iftech.healthreminder;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** 悬浮红包：环形进度一圈一圈转，结算时金币洒出 + 数字跳出来。 */
final class RedPacketView extends View {
    private static final int RED = 0xffE64340;
    private static final int BLACK = 0xff2B2B2B;
    private static final int GOLD = 0xffFFC93C;

    private final Paint ringBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringFg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint packet = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coin = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final List<Coin> coins = new ArrayList<>();
    private final Runnable animate = new Runnable() {
        @Override public void run() {
            boolean alive = false;
            for (Coin c : coins) {
                c.x += c.vx;
                c.y += c.vy;
                c.vy += 0.35f;
                c.alpha = Math.max(0f, c.alpha - 0.028f);
                if (c.alpha > 0.01f) alive = true;
            }
            if (celebrateAlpha > 0f) {
                celebrateAlpha = Math.max(0f, celebrateAlpha - 0.022f);
                celebrateY -= 1.1f;
                if (celebrateAlpha > 0.01f) alive = true;
            }
            invalidate();
            if (alive) handler.postDelayed(this, 30L);
            else coins.clear();
        }
    };

    private int kind;
    private float progress;
    private int balance;
    private String celebrateText;
    private float celebrateAlpha;
    private float celebrateY;

    RedPacketView(Context context) {
        super(context);
        ringBg.setStyle(Paint.Style.STROKE);
        // 半透明深灰底圈：浅色 App 上也能看清进度圈轮廓
        ringBg.setColor(0x44000000);
        ringFg.setStyle(Paint.Style.STROKE);
        ringFg.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        coin.setStyle(Paint.Style.FILL);
        coin.setColor(GOLD);
    }

    void update(int kind, float progress, int balance) {
        this.kind = kind;
        this.progress = Math.max(0f, Math.min(1f, progress));
        this.balance = balance;
        invalidate();
    }

    /** 转满一圈：金币从中心向四周洒出，同时跳出 +N / -N。 */
    void celebrate(int delta) {
        celebrateText = delta >= 0 ? "+" + delta + " 经验" : delta + " 余额";
        celebrateAlpha = 1f;
        celebrateY = 0f;
        coins.clear();
        int count = delta >= 0 ? 18 : 8;
        for (int i = 0; i < count; i++) {
            Coin c = new Coin();
            c.vx = (random.nextFloat() - 0.5f) * 9f;
            c.vy = -random.nextFloat() * 8f - 2f;
            c.radius = 3f + random.nextFloat() * 3f;
            c.alpha = 1f;
            coins.add(c);
        }
        handler.removeCallbacks(animate);
        handler.post(animate);
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacks(animate);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f;
        float cy = h / 2f;
        float stroke = Math.max(4f, w * 0.045f);
        ringBg.setStrokeWidth(stroke);
        ringFg.setStrokeWidth(stroke);
        float radius = Math.min(w, h) / 2f - stroke - 2f;
        arc.set(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.drawArc(arc, 0f, 360f, false, ringBg);
        if (kind != 0 && progress > 0f) {
            ringFg.setColor(kind > 0 ? GOLD : 0xffB0B0B0);
            canvas.drawArc(arc, -90f, 360f * progress, false, ringFg);
        }

        float pw = w * 0.62f;
        float ph = h * 0.62f;
        // 细白描边：深色 App 上红包也不会和背景粘成一片
        float border = Math.max(1.5f, w * 0.018f);
        packet.setColor(0xCCFFFFFF);
        canvas.drawRoundRect(cx - pw / 2f - border, cy - ph / 2f - border,
                cx + pw / 2f + border, cy + ph / 2f + border,
                w * 0.10f, w * 0.10f, packet);
        packet.setColor(kind < 0 ? BLACK : RED);
        canvas.drawRoundRect(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f,
                w * 0.09f, w * 0.09f, packet);

        // 红包上的金币与「¥」
        float cr = w * 0.115f;
        canvas.drawCircle(cx, cy - h * 0.08f, cr, coin);
        text.setColor(kind < 0 ? 0xff333333 : 0xffB32E2B);
        text.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        text.setTextSize(cr * 1.25f);
        canvas.drawText("¥", cx, cy - h * 0.08f + cr * 0.42f, text);

        text.setColor(Color.WHITE);
        text.setTextSize(Math.max(10f, w * 0.115f));
        canvas.drawText(kind < 0 ? "扣除" : "红包", cx, cy + h * 0.14f, text);
        text.setTextSize(Math.max(9f, w * 0.10f));
        canvas.drawText("余 " + balance, cx, cy + h * 0.275f, text);

        for (Coin c : coins) {
            int a = Math.round(c.alpha * 255);
            coin.setColor((a << 24) | (GOLD & 0x00FFFFFF));
            canvas.drawCircle(cx + c.x, cy + c.y, c.radius, coin);
        }
        coin.setColor(GOLD);
        if (celebrateText != null && celebrateAlpha > 0.01f) {
            int a = Math.round(celebrateAlpha * 255);
            text.setColor((a << 24) | (GOLD & 0x00FFFFFF));
            text.setTextSize(Math.max(12f, w * 0.14f));
            canvas.drawText(celebrateText, cx, cy - h * 0.28f + celebrateY, text);
        }
    }

    private static final class Coin {
        float x;
        float y;
        float vx;
        float vy;
        float radius;
        float alpha = 1f;
    }
}
