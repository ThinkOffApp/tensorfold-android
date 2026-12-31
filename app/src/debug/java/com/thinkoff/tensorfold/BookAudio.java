package com.thinkoff.tensorfold;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.function.Consumer;

/** Only the book owns this synthesizer, its recorded voice and the ambience. Nothing starts until the listener opts in. */
final class BookAudio {
    /** The page's sound by itself, and under the recorded voice. */
    private static final float FULL = .24f, UNDER = .1f;
    /** The largest step of the volume, 25 times a second: from one to the other in under half a second. */
    private static final float FADE = .014f;
    private final Activity screen;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AudioManager manager;
    private final AudioFocusRequest focus;
    private final AudioAttributes speech = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private TextToSpeech tts;
    private MediaPlayer background, narrator;
    private String cue;
    private int utterance;
    private boolean focused, closed;
    private Runnable complete, failed;
    private float volume = FULL, level = FULL;
    private final Runnable fade = this::fade;

    BookAudio(Activity screen, Runnable pause) {
        this.screen = screen;
        manager = screen.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(speech).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(change -> {
                    if (focused && change < 0) pause.run();
                }, ui).build();
    }

    boolean focus() {
        if (!focused) focused = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        return focused;
    }

    void openVoice(String language, Consumer<Boolean> result) {
        if (tts != null) tts.shutdown();
        tts = new TextToSpeech(screen, status -> ui.post(() -> {
            if (closed) return;
            try {
                Voice voice = status == TextToSpeech.SUCCESS
                        ? SpeechLoop.findOfflineVoice(tts, Locale.forLanguageTag(language).getLanguage()) : null;
                if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS) {
                    result.accept(false);
                    return;
                }
                tts.setSpeechRate(.9f);
                tts.setAudioAttributes(speech);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {}
                    @Override public void onDone(String id) { finished(id, true); }
                    @Override public void onError(String id) { finished(id, false); }
                });
            } catch (RuntimeException e) {
                result.accept(false);
                return;
            }
            result.accept(true);
        }));
    }

    private void finished(String id, boolean ok) {
        ui.post(() -> {
            if (closed || !Integer.toString(utterance).equals(id)) return;
            Runnable then = ok ? complete : failed;
            complete = failed = null;
            if (then != null) then.run();
        });
    }

    void speak(String text, Runnable done, Runnable error) {
        complete = done;
        failed = error;
        String id = Integer.toString(++utterance);
        if (tts == null || tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) {
            finished(id, false);
        }
    }

    void stopVoice() {
        utterance++;
        complete = failed = null;
        if (tts != null) tts.stop();
        if (narrator != null) narrator.release();
        narrator = null;
    }

    /** A recorded page. {@code done} and {@code error} do not come any more after stopVoice(). */
    void play(byte[] bytes, Runnable done, Runnable error) {
        stopVoice();
        if (closed || !focused) return;
        MediaPlayer player = new MediaPlayer();
        narrator = player;
        try {
            player.setAudioAttributes(speech);
            player.setDataSource(memory(bytes));
            player.setOnPreparedListener(p -> { if (p == narrator && focused) p.start(); });
            player.setOnCompletionListener(p -> told(p, done));
            player.setOnErrorListener((p, what, extra) -> {
                told(p, error);
                return true;
            });
            player.prepareAsync();
        } catch (IllegalArgumentException | IllegalStateException e) {
            told(player, error);
        }
    }

    private void told(MediaPlayer player, Runnable then) {
        if (player != narrator) return;
        narrator = null;
        player.release();
        then.run();
    }

    /** The page's sound goes down for the recorded voice, softly while it plays. */
    void under(boolean voice) {
        level = voice ? UNDER : FULL;
        if (background == null) volume = level;
        ui.removeCallbacks(fade);
        fade();
    }

    private void fade() {
        if (background == null || volume == level) return;
        volume += Math.max(-FADE, Math.min(FADE, level - volume));
        background.setVolume(volume, volume);
        ui.postDelayed(fade, 40);
    }

    /** Sound clips are short and looped. Read once off the UI thread, including compressed APK assets. */
    static byte[] read(StoryBook.Source source, String name) throws IOException { return read(source, name, 8 * 1024 * 1024); }

    /** A minute of recorded voice has 6 MB. */
    static byte[] readVoice(StoryBook.Source source, String name) throws IOException { return read(source, name, 32 * 1024 * 1024); }

    private static byte[] read(StoryBook.Source source, String name, int limit) throws IOException {
        try (InputStream input = source.open(name)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = input.read(buf)) != -1;) {
                if (bytes.size() + n > limit) throw new IOException("Sound clip too large");
                bytes.write(buf, 0, n);
            }
            return bytes.toByteArray();
        }
    }

    boolean has(String name) { return name != null && name.equals(cue) && background != null; }

    void loop(String name, byte[] bytes, Runnable error) {
        stopSound();
        if (closed || !focused) return;
        MediaPlayer player = new MediaPlayer();
        background = player;
        cue = name;
        try {
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            player.setDataSource(memory(bytes));
            player.setLooping(true);
            volume = level;
            player.setVolume(volume, volume);
            player.setOnPreparedListener(p -> { if (p == background && focused) p.start(); });
            player.setOnErrorListener((p, what, extra) -> {
                if (p == background) {
                    stopSound();
                    error.run();
                }
                return true;
            });
            player.prepareAsync();
        } catch (RuntimeException e) {
            stopSound();
            error.run();
        }
    }

    private static MediaDataSource memory(byte[] bytes) {
        return new MediaDataSource() {
            @Override public int readAt(long pos, byte[] dst, int offset, int len) {
                if (len == 0) return 0;
                if (pos < 0 || pos >= bytes.length) return -1;
                int count = Math.min(len, bytes.length - (int) pos);
                System.arraycopy(bytes, (int) pos, dst, offset, count);
                return count;
            }
            @Override public long getSize() { return bytes.length; }
            @Override public void close() {}
        };
    }

    void stopSound() {
        if (background != null) background.release();
        background = null;
        cue = null;
    }

    void stop() {
        stopVoice();
        stopSound();
        if (focused) {
            focused = false;
            manager.abandonAudioFocusRequest(focus);
        }
    }

    void close() {
        closed = true;
        stop();
        if (tts != null) tts.shutdown();
        ui.removeCallbacksAndMessages(null);
    }
}
