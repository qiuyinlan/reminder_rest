package io.iftech.healthreminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.res.AssetFileDescriptor;
import android.content.Intent;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.IBinder;

import java.io.IOException;

import androidx.core.app.NotificationCompat;

public final class CompanionAudioService extends Service {
    static final String ACTION_START = "io.iftech.healthreminder.companion.START";
    static final String ACTION_TOGGLE_MUSIC = "io.iftech.healthreminder.companion.TOGGLE_MUSIC";
    static final String ACTION_SET_MUSIC = "io.iftech.healthreminder.companion.SET_MUSIC";
    static final String ACTION_SET_SOUND = "io.iftech.healthreminder.companion.SET_SOUND";
    static final String ACTION_STOP = "io.iftech.healthreminder.companion.STOP";
    static final String EXTRA_SOUND_ID = "sound_id";
    static final String EXTRA_MUSIC_PLAYING = "music_playing";
    static final String EXTRA_FOCUS_MINUTES = "focus_minutes";
    static final String EXTRA_SESSION_NOTE = "session_note";
    private static final String PREFS = "companion_session";
    private static final String KEY_STARTED_AT = "started_at";
    private static final String KEY_MUSIC = "music_playing";
    private static final String KEY_SOUND = "sound_id";
    private static final String KEY_FOCUS_MODE = "focus_mode";
    private static final String KEY_DEADLINE = "focus_deadline";
    private static final String CHANNEL_ID = "companion_audio";
    private static final int NOTIFICATION_ID = 4102;
    private MediaPlayer player;
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable checkDeadline = this::scheduleDeadline;

    static FocusDeadline focusDeadline(Context context) {
        return FocusDeadline.read(context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_DEADLINE, null));
    }

    static boolean blocking(Context context) {
        FocusDeadline deadline = focusDeadline(context);
        return deadline != null && deadline.remaining(context) > 0;
    }

    static CompanionSubject subject(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, MODE_PRIVATE);
        return new CompanionSubject(prefs.getString(CompanionSubject.TITLE, ""),
                prefs.getInt(CompanionSubject.SOURCE, -1), prefs.getInt(CompanionSubject.COLOR, -1));
    }

    static boolean updateSubject(Context context, CompanionSubject value) {
        if (!hasActiveSession(context) || !isFocusSession(context)) return false;
        putSubject(context.getSharedPreferences(PREFS, MODE_PRIVATE).edit(), value).apply();
        return true;
    }

    private static android.content.SharedPreferences.Editor putSubject(
            android.content.SharedPreferences.Editor edit, CompanionSubject value) {
        return edit.putString(CompanionSubject.TITLE, value.title)
                .putInt(CompanionSubject.SOURCE, value.source).putInt(CompanionSubject.COLOR, value.color);
    }

    static boolean hasActiveSession(Context context) {
        FocusDeadline deadline = focusDeadline(context);
        return startedAt(context) > 0 && (deadline == null || deadline.remaining(context) > 0);
    }

    private void scheduleDeadline() {
        clock.removeCallbacks(checkDeadline);
        FocusDeadline deadline = focusDeadline(this);
        if (deadline == null) return;
        long remaining = deadline.remaining(this);
        if (remaining == 0) stopSession("");
        else clock.postDelayed(checkDeadline, Math.min(remaining, 1000));
    }

    static long startedAt(android.content.Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getLong(KEY_STARTED_AT, 0L);
    }

    static boolean isFocusSession(android.content.Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_FOCUS_MODE, false);
    }

    static boolean isMusicPlaying(android.content.Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_MUSIC, false);
    }

    static void setMusicPlaying(android.content.Context context, boolean playing) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_MUSIC, playing).apply();
    }

    static String selectedSound(android.content.Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_SOUND, "river");
    }

    static void selectSound(android.content.Context context, String sound) {
        if (isSupportedSound(sound)) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_SOUND, sound).apply();
        }
    }

    private static boolean isSupportedSound(String sound) {
        return "river".equals(sound) || "rain".equals(sound) || "birds".equals(sound)
                || "wind".equals(sound) || "waves".equals(sound) || "trees".equals(sound);
    }

    static String soundName(String id) {
        if ("rain".equals(id)) return "细雨";
        if ("birds".equals(id)) return "鸟鸣";
        if ("wind".equals(id)) return "风声";
        if ("waves".equals(id)) return "海浪";
        if ("trees".equals(id)) return "风吹树叶声";
        return "溪水";
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Android may redeliver a sticky service with a null intent after the
        // process is reclaimed. Resume only an existing session; never create
        // a new session as a side effect of that system restart.
        if (intent == null && startedAt(this) == 0L) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSession(intent == null ? "" : intent.getStringExtra(EXTRA_SESSION_NOTE));
            return START_NOT_STICKY;
        }

        boolean newSessionRequest = intent != null && intent.hasExtra(EXTRA_FOCUS_MINUTES);
        if (startedAt(this) > 0 && !hasActiveSession(this)) {
            if (!newSessionRequest) {
                stopSession("");
                return START_NOT_STICKY;
            }
            saveSession("");
            releasePlayer();
        }
        if (startedAt(this) == 0L) {
            int minutes = newSessionRequest ? intent.getIntExtra(EXTRA_FOCUS_MINUTES, 0) : 0;
            ActivityTimeStore.Span timer = minutes > 0 ? ActivityTimeStore.running(this) : null;
            if (minutes > 0 && (!AppWatchService.connected() || (timer != null && timer.focus != null))) {
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            long startedAt = System.currentTimeMillis();
            FocusDeadline deadline = minutes > 0 ? FocusDeadline.start(this, startedAt, minutes) : null;
            android.content.SharedPreferences.Editor edit = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putLong(KEY_STARTED_AT, startedAt).putBoolean(KEY_MUSIC, false)
                    .putBoolean(KEY_FOCUS_MODE, deadline != null)
                    .putString(KEY_DEADLINE, deadline == null ? null : deadline.encode());
            putSubject(edit, deadline == null ? CompanionSubject.EMPTY : CompanionSubject.read(intent)).apply();
        }
        startForeground(NOTIFICATION_ID, notification());
        scheduleDeadline();
        AppWatchService.refreshSleep();

        if (ACTION_TOGGLE_MUSIC.equals(action)) {
            boolean next = !isMusicPlaying(this);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_MUSIC, next).apply();
        }
        if (ACTION_SET_MUSIC.equals(action) && intent != null) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(KEY_MUSIC, intent.getBooleanExtra(EXTRA_MUSIC_PLAYING, false)).apply();
        }
        if (ACTION_SET_SOUND.equals(action) && intent != null) {
            String sound = intent.getStringExtra(EXTRA_SOUND_ID);
            if (isSupportedSound(sound)) {
                selectSound(this, sound);
                releasePlayer();
            }
        }
        if (isMusicPlaying(this)) startMusic(); else pauseMusic();
        return START_STICKY;
    }

    private void startMusic() {
        if (player == null) {
            try {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build());
                String sound = selectedSound(this);
                int soundResource = "rain".equals(sound) ? R.raw.ambient_rain
                        : "birds".equals(sound) ? R.raw.ambient_birds
                        : "wind".equals(sound) ? R.raw.ambient_wind
                        : "waves".equals(sound) ? R.raw.ambient_waves
                        : "trees".equals(sound) ? R.raw.ambient_trees : R.raw.stream_river;
                try (AssetFileDescriptor audio = getResources().openRawResourceFd(soundResource)) {
                    player.setDataSource(audio.getFileDescriptor(), audio.getStartOffset(), audio.getLength());
                }
                player.setLooping(true);
                player.prepare();
            } catch (IOException | RuntimeException error) {
                if (player != null) player.release();
                player = null;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_MUSIC, false).apply();
                return;
            }
        }
        if (!player.isPlaying()) player.start();
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification());
    }

    private void pauseMusic() {
        if (player != null && player.isPlaying()) player.pause();
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification());
    }

    private void releasePlayer() {
        if (player == null) return;
        if (player.isPlaying()) player.stop();
        player.release();
        player = null;
    }

    private void stopSession(String note) {
        saveSession(note);
        releasePlayer();
        clock.removeCallbacks(checkDeadline);
        AppWatchService.refreshSleep();
        stopForeground(true);
        stopSelf();
    }

    private void saveSession(String note) {
        long start = startedAt(this);
        boolean focus = isFocusSession(this);
        FocusDeadline deadline = focusDeadline(this);
        CompanionSubject subject = subject(this);
        if (start > 0L) {
            long now = System.currentTimeMillis();
            long end = deadline == null ? Math.max(start, now) : deadline.recordedEnd(start, now);
            ReminderRecord.finish(this, (focus ? "focus-" : "companion-") + start,
                    focus ? "专注陪伴" : "轻松陪伴", focus ? ReminderRecord.KIND_FOCUS : ReminderRecord.KIND_COMPANION,
                    start, end, note == null ? "" : note.trim());
            if (focus) {
                String title = subject.title.isEmpty() ? "专注陪伴" : subject.title;
                ActivityTimeStore.save(this, new ActivityTimeStore.Span("companion-focus-" + start,
                        title, subject.source, subject.color, start, end));
            }
        }
        putSubject(getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .remove(KEY_STARTED_AT).remove(KEY_DEADLINE)
                .putBoolean(KEY_MUSIC, false).putBoolean(KEY_FOCUS_MODE, false), CompanionSubject.EMPTY).apply();
    }

    private Notification notification() {
        Intent open = new Intent(this, CompanionActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, CompanionAudioService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = isFocusSession(this) ? "专注陪伴正在进行"
                : isMusicPlaying(this) ? "轻松陪伴中 · " + soundName(selectedSound(this)) + "播放中" : "轻松陪伴计时正在进行";
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setColor(UiPalette.ACCENT)
                .setContentTitle(title)
                .setContentText("点击返回陪伴页面，或停止本次陪伴")
                .setContentIntent(openPending)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        builder.addAction(android.R.drawable.ic_media_pause, "结束陪伴", stopPending);
        return builder.build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "陪伴与环境音",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("显示正在进行的陪伴计时和停止操作");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    @Override
    public void onDestroy() {
        clock.removeCallbacks(checkDeadline);
        releasePlayer();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
