package com.thinkoff.tensorfold;

import android.content.Context;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * Play, pause and position for one sound in the chat. It holds a player and the phone's sound only while it plays or is
 * paused halfway, and one sound plays at a time. It starts only when it is told to.
 */
final class SoundPlayer extends LinearLayout {
    /** The one that plays now. */
    private static SoundPlayer current;

    private final File file;
    private final BooleanSupplier ready;
    private final int length;
    private final ImageButton button;
    private final TextView time;
    private final SeekBar bar;
    private final AudioManager manager;
    private final AudioFocusRequest focus;
    private MediaPlayer player;
    private boolean dragging;
    private final Runnable tick = this::tick;

    /** ready is asked before every start: no microphone may be open then. */
    SoundPlayer(Context c, File file, int color, BooleanSupplier ready) {
        super(c);
        this.ready = ready;
        this.file = file;
        length = AudioFiles.millis(file);
        setGravity(Gravity.CENTER_VERTICAL);
        float dp = getResources().getDisplayMetrics().density;
        int touch = Math.round(48 * dp);

        button = new ImageButton(c);
        button.setColorFilter(Color.WHITE);
        android.graphics.drawable.GradientDrawable round = new android.graphics.drawable.GradientDrawable();
        round.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        round.setColor(color);
        button.setBackground(round);
        button.setOnClickListener(v -> {
            if (playing()) pause(); else play();
        });
        addView(button, new LayoutParams(touch, touch));

        bar = new SeekBar(c);
        bar.setMax(Math.max(1, length));
        bar.setContentDescription("Position");
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(color));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(color));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int at, boolean byUser) { showTime(); }
            @Override public void onStartTrackingTouch(SeekBar b) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar b) {
                dragging = false;
                if (player != null) player.seekTo(b.getProgress());
            }
        });
        addView(bar, new LayoutParams(0, touch, 1));

        time = new TextView(c);
        time.setTextColor(0xffd8d2e2);
        time.setTextSize(13);
        time.setFontFeatureSettings("tnum");
        addView(time);
        manager = c.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes()).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(change -> { if (change < 0) post(this::pause); }).build();
        showButton();
        showTime();
    }

    private static AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }

    /** The app goes away or the microphone opens: whatever plays pauses. */
    static void pauseAny() {
        if (current != null) current.pause();
    }

    private boolean playing() { return current == this; }

    void play() {
        if (playing() || !ready.getAsBoolean()) return;
        pauseAny();
        if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
        try {
            if (player == null) {
                player = new MediaPlayer();
                player.setAudioAttributes(attributes());
                player.setDataSource(file.getPath());
                player.setOnCompletionListener(p -> ended());
                player.setOnErrorListener((p, what, extra) -> {
                    broken();
                    return true;
                });
                player.prepare();   // a short file on this phone
                if (bar.getProgress() < length) player.seekTo(bar.getProgress());
            }
            player.start();
        } catch (IOException | RuntimeException e) {
            broken();
            return;
        }
        current = this;
        showButton();
        tick();
    }

    void pause() {
        if (!playing()) return;
        current = null;
        removeCallbacks(tick);
        try {
            if (player != null) player.pause();
        } catch (IllegalStateException ignored) {
            // It has just ended.
        }
        manager.abandonAudioFocusRequest(focus);
        showButton();
    }

    private void ended() {
        pause();
        release();
        bar.setProgress(0);
    }

    private void broken() {
        pause();
        release();
        manager.abandonAudioFocusRequest(focus);
        time.setText("Can’t be played");
    }

    private void release() {
        if (player != null) player.release();
        player = null;
    }

    private void tick() {
        if (!playing()) return;
        if (!dragging && player != null) bar.setProgress(player.getCurrentPosition());
        postDelayed(tick, 200);
    }

    private void showButton() {
        button.setImageResource(playing() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        button.setContentDescription(playing() ? "Pause" : "Play");
    }

    private void showTime() {
        String now = clock(bar.getProgress()) + " / " + clock(length);
        if (!now.contentEquals(time.getText())) time.setText(now);
    }

    private static String clock(int ms) {
        int s = Math.round(ms / 1000f);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** The chat was closed or drawn again. */
    @Override protected void onDetachedFromWindow() {
        pause();
        release();
        super.onDetachedFromWindow();
    }
}
