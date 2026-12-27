package io.iftech.healthreminder;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.text.InputType;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

public final class CompanionActivity extends Activity {
    private int ACCENT = UiPalette.ACCENT;
    private int MINT_LIGHT = UiPalette.SOFT;
    private int MINT_PALE = UiPalette.PALE;
    private int INK = UiPalette.INK;
    private int MUTED = UiPalette.MUTED;
    private int PAPER = UiPalette.PAGE;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView currentTime;
    private TextView timer;
    private TextView musicButton;
    private TextView subjectLabel;
    private boolean focusMode;
    private boolean awaitingStart;
    private long launchTime;
    private long startWaitUntil;
    private FocusDeadline launchDeadline;
    private final java.util.ArrayList<TextView> soundOptions = new java.util.ArrayList<>();
    private ObjectAnimator breatheX;
    private ObjectAnimator breatheY;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (CompanionAudioService.hasActiveSession(CompanionActivity.this)) {
                awaitingStart = false;
                renderClock();
                handler.postDelayed(this, 1000);
            } else if (awaitingStart
                    && android.os.SystemClock.elapsedRealtime() < startWaitUntil) {
                renderClock();
                handler.postDelayed(this, 80);
            } else {
                if (awaitingStart) android.widget.Toast.makeText(CompanionActivity.this,
                        "陪伴未能开始，请重试", android.widget.Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    };

    private void renderClock() {
        long now = System.currentTimeMillis();
        long started = awaitingStart ? 0 : CompanionAudioService.startedAt(this);
        currentTime.setText("现在 " + new java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
        FocusDeadline deadline = started > 0 ? CompanionAudioService.focusDeadline(this) : launchDeadline;
        if (deadline == null) {
            timer.setText(formatDuration(Math.max(0, now - (started > 0 ? started : launchTime)) / 1000));
        } else {
            timer.setText("还剩 " + clockText((deadline.remaining(this) + 999) / 1000));
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        boolean existingSession = CompanionAudioService.hasActiveSession(this);
        awaitingStart = !existingSession && getIntent().hasExtra(CompanionAudioService.EXTRA_FOCUS_MINUTES);
        if (!existingSession && !awaitingStart) {
            finish();
            return;
        }
        int focusMinutes = getIntent().getIntExtra(CompanionAudioService.EXTRA_FOCUS_MINUTES, 0);
        getIntent().removeExtra(CompanionAudioService.EXTRA_FOCUS_MINUTES);
        focusMode = existingSession ? CompanionAudioService.isFocusSession(this) : focusMinutes > 0;
        launchTime = System.currentTimeMillis();
        startWaitUntil = android.os.SystemClock.elapsedRealtime() + 3000;
        if (awaitingStart && focusMinutes > 0) {
            launchDeadline = FocusDeadline.start(this, launchTime, focusMinutes);
        }
        if (focusMode) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (focusMode) hideSystemBars();
        Intent service = new Intent(this, CompanionAudioService.class)
                .setAction(CompanionAudioService.ACTION_START);
        if (awaitingStart) {
            service.putExtra(CompanionAudioService.EXTRA_FOCUS_MINUTES, focusMinutes);
            CompanionSubject.read(getIntent()).put(service);
        }
        render();
        startService(service);
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        handler.removeCallbacks(ticker);
        ticker.run();
        updateMusicButton();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            AppWatchService.focusActivityVisible();
            if (focusMode) hideSystemBars();
        }
    }

    @Override protected void onDestroy() {
        if (breatheX != null) breatheX.cancel();
        if (breatheY != null) breatheY.cancel();
        super.onDestroy();
    }

    private void render() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(UiPalette.page());

        LinearLayout content = new LinearLayout(this);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(10), dp(20), dp(16));
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content, new android.widget.ScrollView.LayoutParams(-1, -2));
        FrameLayout.LayoutParams scrollParams = new FrameLayout.LayoutParams(-1, -1);
        scrollParams.bottomMargin = dp(76);
        root.addView(scroll, scrollParams);

        TextView title = text(focusMode ? "专注陪伴" : "轻松陪伴", 22, INK, true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setMinHeight(dp(48));
        title.setPadding(0, 0, dp(56), 0);
        FormKit.heading(title);
        content.addView(title, new LinearLayout.LayoutParams(-1, -2));

        ImageView face = new ImageView(this);
        face.setImageResource(focusMode ? R.drawable.companion_reading : R.drawable.beans_relax);
        face.setScaleType(ImageView.ScaleType.FIT_CENTER);
        face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout faceStage = new FrameLayout(this);
        faceStage.setBackground(round(UiPalette.blend(UiPalette.PAGE, UiPalette.SOFT, 0.32f), 20));
        FrameLayout.LayoutParams faceParams = new FrameLayout.LayoutParams(dp(152), dp(160), Gravity.CENTER);
        faceStage.addView(face, faceParams);
        LinearLayout.LayoutParams faceStageParams = new LinearLayout.LayoutParams(-1, dp(170));
        faceStageParams.topMargin = dp(12);
        content.addView(faceStage, faceStageParams);
        breatheX = ObjectAnimator.ofFloat(face, View.SCALE_X, 1f, 1.1f, 1f);
        breatheX.setDuration(4200);
        breatheX.setRepeatCount(ValueAnimator.INFINITE);
        breatheX.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        breatheX.start();
        breatheY = ObjectAnimator.ofFloat(face, View.SCALE_Y, 1f, 1.1f, 1f);
        breatheY.setDuration(4200);
        breatheY.setRepeatCount(ValueAnimator.INFINITE);
        breatheY.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        breatheY.start();

        LinearLayout clockPanel = new LinearLayout(this);
        clockPanel.setOrientation(LinearLayout.VERTICAL);
        clockPanel.setGravity(Gravity.CENTER);
        clockPanel.setPadding(dp(12), dp(22), dp(12), dp(18));
        timer = text("", focusMode ? 28 : 25, INK, true);
        timer.setGravity(Gravity.CENTER);
        clockPanel.addView(timer);
        currentTime = text("", 12, MUTED, false);
        currentTime.setGravity(Gravity.CENTER);
        currentTime.setPadding(0, dp(7), 0, 0);
        clockPanel.addView(currentTime);
        renderClock();
        content.addView(clockPanel, new LinearLayout.LayoutParams(-1, -2));
        if (focusMode) {
            CompanionSubject initial = awaitingStart ? CompanionSubject.read(getIntent())
                    : CompanionAudioService.subject(this);
            subjectLabel = text(initial.label(), 14, ACCENT, true);
            subjectLabel.setGravity(Gravity.CENTER_VERTICAL);
            subjectLabel.setMinHeight(dp(48));
            subjectLabel.setPadding(dp(2), dp(8), dp(10), dp(8));
            subjectLabel.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, android.R.drawable.ic_menu_edit, 0);
            subjectLabel.setCompoundDrawablePadding(dp(8));
            subjectLabel.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(MUTED));
            FormKit.pressFeedback(subjectLabel, 12);
            subjectLabel.setOnClickListener(v -> CompanionSubject.choose(this,
                    CompanionAudioService.subject(this), picked -> {
                        if (CompanionAudioService.updateSubject(this, picked)) {
                            renderSubjectLabel();
                            AppWatchService.refreshSleep();
                        }
                    }));
            content.addView(subjectLabel, new LinearLayout.LayoutParams(-1, -2));
            View divider = new View(this);
            divider.setBackgroundColor(UiPalette.hairline());
            content.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        }

        TextView soundLabel = text("环境音", 13, MUTED, true);
        soundLabel.setPadding(dp(2), dp(20), 0, 0);
        content.addView(soundLabel);
        soundLabel.setTextColor(MUTED);
        HorizontalScrollView soundScroll = new HorizontalScrollView(this);
        soundScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout soundPicker = new LinearLayout(this);
        soundPicker.setGravity(Gravity.CENTER_VERTICAL);
        soundPicker.setOrientation(LinearLayout.HORIZONTAL);
        soundPicker.setPadding(0, dp(8), 0, dp(8));
        soundScroll.addView(soundPicker, new HorizontalScrollView.LayoutParams(-2, dp(56)));
        content.addView(soundScroll, new LinearLayout.LayoutParams(-1, dp(56)));
        addSoundOption(soundPicker, "溪水", "river");
        addSoundOption(soundPicker, "细雨", "rain");
        addSoundOption(soundPicker, "鸟鸣", "birds");
        addSoundOption(soundPicker, "风声", "wind");
        addSoundOption(soundPicker, "海浪", "waves");
        addSoundOption(soundPicker, "风吹树叶", "trees");
        updateSoundOptions();

        TextView end = text("结束陪伴", 16, Color.WHITE, true);
        end.setGravity(Gravity.CENTER);
        end.setBackground(round(ACCENT, 16));
        FormKit.pressFeedback(end, 16);
        end.setElevation(dp(1));
        end.setOnClickListener(v -> endSession());
        FrameLayout.LayoutParams endParams = new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM);
        endParams.setMargins(dp(20), 0, dp(20), dp(14));
        root.addView(end, endParams);

        musicButton = text("♫", 22, MUTED, true);
        musicButton.setGravity(Gravity.CENTER);
        musicButton.setContentDescription("播放" + CompanionAudioService.soundName(
                CompanionAudioService.selectedSound(this)));
        musicButton.setBackground(round(Color.WHITE, 16));
        FormKit.pressFeedback(musicButton, 16);
        musicButton.setOnClickListener(v -> {
            boolean play = !CompanionAudioService.isMusicPlaying(this);
            CompanionAudioService.setMusicPlaying(this, play);
            updateMusicButton();
            startService(new Intent(this, CompanionAudioService.class)
                    .setAction(CompanionAudioService.ACTION_SET_MUSIC)
                    .putExtra(CompanionAudioService.EXTRA_MUSIC_PLAYING, play));
        });
        FrameLayout.LayoutParams musicParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.RIGHT);
        musicParams.setMargins(0, dp(10), dp(20), 0);
        root.addView(musicButton, musicParams);
        setContentView(root);
    }

    private void addSoundOption(LinearLayout row, String label, String id) {
        TextView option = text(label, 14, MUTED, true);
        option.setGravity(Gravity.CENTER);
        option.setMinWidth(dp(72));
        option.setPadding(dp(14), 0, dp(14), 0);
        FormKit.pressFeedback(option, 12);
        option.setOnClickListener(v -> {
            if (id.equals(CompanionAudioService.selectedSound(this))) return;
            CompanionAudioService.selectSound(this, id);
            updateSoundOptions();
            updateMusicButton();
            startService(new Intent(this, CompanionAudioService.class)
                    .setAction(CompanionAudioService.ACTION_SET_SOUND)
                    .putExtra(CompanionAudioService.EXTRA_SOUND_ID, id));
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(40));
        params.setMargins(dp(4), 0, dp(4), 0);
        row.addView(option, params);
        soundOptions.add(option);
    }

    private void updateSoundOptions() {
        String selected = CompanionAudioService.selectedSound(this);
        String[] ids = {"river", "rain", "birds", "wind", "waves", "trees"};
        for (int i = 0; i < soundOptions.size(); i++) {
            boolean active = ids[i].equals(selected);
            soundOptions.get(i).setTextColor(active ? ACCENT : MUTED);
            soundOptions.get(i).setBackground(round(active ? UiPalette.PALE : Color.TRANSPARENT, 12));
        }
    }

    private void updateMusicButton() {
        if (musicButton == null) return;
        boolean playing = CompanionAudioService.isMusicPlaying(this);
        musicButton.setText("♫");
        musicButton.setTextColor(playing ? ACCENT : MUTED);
        musicButton.setBackground(round(playing ? MINT_LIGHT : MINT_PALE, 24));
        String sound = CompanionAudioService.soundName(CompanionAudioService.selectedSound(this));
        musicButton.setContentDescription((playing ? "暂停" : "播放") + sound);
    }

    private void renderSubjectLabel() {
        if (subjectLabel != null) subjectLabel.setText(CompanionAudioService.subject(this).label());
    }

    private void endSession() {
        EditText note = FormKit.input(this, InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        note.setMinLines(2);
        note.setMaxLines(4);
        note.setHint("备注（选填）");
        note.setGravity(Gravity.TOP | Gravity.START);
        LinearLayout noteContainer = new LinearLayout(this);
        noteContainer.setOrientation(LinearLayout.VERTICAL);
        noteContainer.setPadding(dp(24), 0, dp(24), dp(8));
        if (focusMode) {
            TextView subject = text(CompanionAudioService.subject(this).label(), 14, ACCENT, true);
            subject.setMinHeight(dp(44));
            subject.setGravity(Gravity.CENTER_VERTICAL);
            FormKit.pressFeedback(subject, 12);
            subject.setOnClickListener(v -> CompanionSubject.choose(this,
                    CompanionAudioService.subject(this), picked -> {
                        if (CompanionAudioService.updateSubject(this, picked)) {
                            subject.setText(picked.label());
                            renderSubjectLabel();
                        }
                    }));
            noteContainer.addView(subject, new LinearLayout.LayoutParams(-1, -2));
        }
        noteContainer.addView(note, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog confirmDialog = new AlertDialog.Builder(this)
                .setTitle("结束陪伴？")
                .setView(noteContainer)
                .setNegativeButton("继续", null)
                .setPositiveButton("结束", (dialog, which) -> stopCompanionSession(note.getText().toString().trim()))
                .create();
        FormKit.showStyled(this, confirmDialog);
    }

    private void stopCompanionSession(String note) {
        startService(new Intent(this, CompanionAudioService.class)
                .setAction(CompanionAudioService.ACTION_STOP)
                .putExtra(CompanionAudioService.EXTRA_SESSION_NOTE, note));
        finish();
        overridePendingTransition(0, 0);
    }

    private String formatDuration(long seconds) {
        return (focusMode ? "已专注 " : "已陪伴 ") + clockText(seconds);
    }

    private String clockText(long seconds) {
        return String.format(Locale.getDefault(), "%02d:%02d:%02d",
                seconds / 3600, (seconds % 3600) / 60, seconds % 60);
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onBackPressed() {
        if (focusMode) endSession();
        else super.onBackPressed();
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(UiPalette.surface(color));
        shape.setCornerRadius(dp(radius));
        if (color == Color.WHITE) shape.setStroke(dp(1), UiPalette.BORDER);
        return shape;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
