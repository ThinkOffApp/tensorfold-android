package com.thinkoff.tensorfold;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Foreground-only, half-duplex loop: listen -> generate -> speak -> listen. */
final class SpeechLoop {
    static final int MICROPHONE_REQUEST = 41;
    interface Host {
        void transcript(String text);
        void voiceStatus(String text);
        void stageState(String state);
        void selectVoice(TextToSpeech tts, Voice normal);
        void voiceActive(boolean active);
    }
    private final Activity activity;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable listenTask = this::listen;
    /** A whole phone command heard before the recognizer ended the line: it runs when nothing is added for a moment. */
    private String early = "";
    private final Runnable runEarly = this::runEarly;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private Voice normalVoice;
    private boolean active, foreground, generating, ready, initializing, destroyed;
    private boolean permissionPending;
    private int silenceMillis = 1500;
    private SpeechText.Stream stream = new SpeechText.Stream();
    private int recognitionEpoch, speechEpoch, pending, silenceRetries;
    /** Voice pauses after this much quiet in a row, not after a number of tries: once Android honoured our 1.5 s
     *  silence setting (f63b5bf) a quiet try lasted 1.5 to 3.5 s, and three of them paused voice after about 8 s
     *  (Fold8, 19 Dec 2026). The try cap stops a recognizer that fails at once from spinning for 20 s. */
    static final long QUIET_PAUSE_MS = 20_000;
    static final int QUIET_MAX_TRIES = 30;
    /** When the current run of quiet tries began (elapsedRealtime), or -1 when nothing quiet has happened yet. */
    private long quietSince = -1;

    SpeechLoop(Activity activity, Host host) { this.activity = activity; this.host = host; }
    boolean active() { return active; }
    void silenceMillis(int value) { silenceMillis = Math.max(500, Math.min(5000, value)); }
    void foreground() { foreground = true; if (active && ready && !permissionPending) listenLater(); }
    void toggle() {
        if (active) { stop(); return; }
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
            host.voiceStatus("On-device speech recognition is unavailable. Text chat still works.");
            return;
        }
        active = true;
        silenceRetries = 0; busyRetries = 0; quietSince = -1;   // a fresh Mic tap starts its own count (codexmb)
        host.voiceActive(true);
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionPending = true;
            activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE_REQUEST);
            return;
        }
        prepareSpeech();
    }
    void permissionResult(boolean granted) {
        permissionPending = false;
        if (!active) return;
        if (!granted) { fail("Microphone permission denied. Text chat still works."); return; }
        prepareSpeech();
    }
    private void prepareSpeech() {
        if (ready) { listenLater(); return; }
        if (initializing) return;
        initializing = true;
        host.voiceStatus("Preparing on-device voice…");
        if (tts != null) tts.shutdown();
        tts = new TextToSpeech(activity, status -> main.post(() -> {
            initializing = false;
            if (destroyed) { if (tts != null) tts.shutdown(); return; }
            if (status != TextToSpeech.SUCCESS) { fail("Speech output is unavailable."); return; }
            // Never silently fall back to a voice that requires a network connection.
            String lang = Locale.getDefault().getLanguage();
            Voice chosen = null;
            Voice def = tts.getDefaultVoice();
            if (def != null && !def.isNetworkConnectionRequired()
                    && def.getLocale() != null && lang.equals(def.getLocale().getLanguage())) {
                chosen = def;
            }
            if (chosen == null && tts.getVoices() != null) {
                for (Voice v : tts.getVoices()) {
                    if (v == null || v.isNetworkConnectionRequired()
                            || v.getLocale() == null || !lang.equals(v.getLocale().getLanguage())) {
                        continue;
                    }
                    if (chosen == null
                            || v.getQuality() > chosen.getQuality()
                            || (v.getQuality() == chosen.getQuality() && v.getLatency() < chosen.getLatency())) {
                        chosen = v;
                    }
                }
            }
            if (chosen == null || tts.setVoice(chosen) != TextToSpeech.SUCCESS) {
                fail("Install an offline voice for your device language, then try Voice again.");
                return;
            }
            normalVoice = chosen;
            ready = true;
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                public void onStart(String id) {
                    main.post(() -> {
                        if (active && id != null && id.startsWith(speechEpoch + ":")) host.stageState("speaking");
                    });
                }
                public void onDone(String id) { main.post(() -> completed(id, false)); }
                public void onError(String id) { main.post(() -> completed(id, true)); }
            });
            listenLater();
        }));
    }
    private void runEarly() {
        String l = early;
        early = "";
        if (l.isEmpty() || !active || !foreground || recognizer == null) return;
        disposeRecognizer();
        silenceRetries = 0;
        quietSince = -1;
        host.transcript(l);
    }
    private int busyRetries = 0;
    private void listenLater() { listenLater(650); }

    /** 650 ms after our own voice, so its last sound is not heard as the user. After a quiet try nothing of ours is
     *  playing, and words said in that wait were lost: the Duo's "Draw a cat" fell between two tries twice (Fold8,
     *  19 Dec 2026). */
    private void listenLater(long ms) {
        main.removeCallbacks(listenTask);
        if (active && foreground && ready && !generating && pending == 0)
            main.postDelayed(listenTask, ms);
    }
    /** Why voice stopped, in words: "recognition error 7" told nobody that it had only heard nothing (Fold8,
     *  19 Dec 2026). About 20 s of quiet in a row ends it, so the microphone is not left open. */
    static String pausedLine(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "Voice paused: I heard nothing for 20 seconds. Tap Mic to talk.";
            case SpeechRecognizer.ERROR_AUDIO: return "Voice paused: the microphone gave no sound. Tap Mic to try again.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Voice paused: LocalFrontier may not use the microphone. Allow it in Settings.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "Voice paused: another app is listening. Tap Mic to try again.";
            case 13: return "Voice paused: on-device speech for this language is not installed.";
            default: return "Voice paused (speech error " + error + "). Tap Mic to try again.";
        }
    }

    private void listen() {
        if (Build.VERSION.SDK_INT < 31) { fail("On-device voice requires Android 12 or later."); return; }
        if (!active || !foreground || generating || pending != 0 || destroyed) return;
        disposeRecognizer();
        if (quietSince < 0) quietSince = SystemClock.elapsedRealtime();
        final int epoch = recognitionEpoch;
        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity);
            recognizer.setRecognitionListener(new RecognitionListener() {
                private boolean valid() { return epoch == recognitionEpoch && active && foreground && !destroyed; }
                public void onReadyForSpeech(Bundle b) { if (valid()) { busyRetries = 0; host.stageState("listening"); host.voiceStatus("Listening… tap Voice off to pause"); } }
                public void onBeginningOfSpeech() { }
                public void onRmsChanged(float rms) { }
                public void onBufferReceived(byte[] bytes) { }
                public void onEndOfSpeech() { if (valid()) { host.stageState("idle"); host.voiceStatus("Recognizing on device…"); } }
                public void onPartialResults(Bundle b) {
                    if (!valid()) return;
                    ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String l = r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
                    if (l.isEmpty() || l.equals(early)) return;
                    main.removeCallbacks(runEarly);
                    long ms = PhoneControl.settleMs(activity, l);
                    early = ms > 0 ? l : "";
                    if (ms > 0) main.postDelayed(runEarly, ms);
                }
                public void onEvent(int type, Bundle b) { }
                public void onError(int error) {
                    if (!valid()) return;
                    disposeRecognizer();
                    boolean quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
                    if (quiet && ++silenceRetries < QUIET_MAX_TRIES && SystemClock.elapsedRealtime() - quietSince < QUIET_PAUSE_MS) {
                        listenLater(150);
                    } else if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && ++busyRetries < 4) {
                        // The last recognizer may not have let go yet when the next one starts this soon (codexmb).
                        listenLater(350);
                    } else fail(pausedLine(error));
                }
                public void onResults(Bundle b) {
                    if (!valid()) return;
                    ArrayList<String> results = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (results == null || results.isEmpty() || results.get(0) == null || results.get(0).trim().isEmpty()) {
                        onError(SpeechRecognizer.ERROR_NO_MATCH);
                        return;
                    }
                    disposeRecognizer();
                    silenceRetries = 0;
                    busyRetries = 0;
                    quietSince = -1;
                    host.transcript(PhoneControl.pick(activity, results));
                }
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            PhoneControl.expect(activity, intent);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            // No silence-length extras. Sent as an int (f63b5bf) the on-device service honoured them, but it counts the quiet
            // BEFORE speech too: each try closed 1.3-1.9 s after the mic opened and then stayed deaf for about 1.8 s
            // while it finished, so words that started a second late were never heard, by a tester or by the Duo (Fold8,
            // 19 Dec 2026). The service's own end-of-speech default is what worked all along (our long was ignored).
            recognizer.startListening(intent);
        } catch (RuntimeException e) { fail("On-device recognition could not start: " + e.getMessage()); }
    }
    void generationStarted() {
        generating = true;
        main.removeCallbacks(listenTask);
        disposeRecognizer();
        speechEpoch++;
        pending = 0;
        stream = new SpeechText.Stream();
        if (tts != null) tts.stop();
    }
    void generationText(String cumulative) {
        if (!active || !foreground || !ready || destroyed) return;
        try { enqueue(stream.update(cumulative, false)); }
        catch (IllegalArgumentException e) { fail("Voice paused: streamed reply was revised."); }
    }
    void generationFinished(String answer, boolean success) {
        generating = false;
        if (!active || !foreground || !ready || destroyed) return;
        if (!success) { fail("Voice paused: generation stopped or failed."); return; }
        // Nothing to say (a reply that was only the model's thoughts, which are never read out): listen again.
        if (answer.trim().isEmpty()) { if (pending == 0) listenLater(); return; }
        try { enqueue(stream.update(answer, true)); }
        catch (IllegalArgumentException e) { fail("Voice paused: streamed reply was revised."); return; }
        if (pending == 0) listenLater();
        else host.voiceStatus(speakingStatus());
    }
    /** A muted phone looks as if the app only wrote its answer (RedMagic, 22 Dec 2026), so say that the sound is off. */
    private String speakingStatus() {
        android.media.AudioManager audio = activity.getSystemService(android.media.AudioManager.class);
        boolean silent = audio != null && audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0;
        return silent ? "The sound is off. Turn the volume up to hear the answer." : "Speaking… tap Stop to interrupt";
    }
    private int utteranceNumber;
    private void enqueue(List<String> segments) {
        for (String segment : segments) {
            for (String chunk : SpeechText.chunks(segment, TextToSpeech.getMaxSpeechInputLength() - 1)) {
                if (pending == 0) host.selectVoice(tts, normalVoice);
                pending++;
                host.voiceStatus(speakingStatus());
                String id = speechEpoch + ":" + (++utteranceNumber);
                if (tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, id) == TextToSpeech.ERROR) {
                    fail("Speech output failed. Tap Voice to retry.");
                    return;
                }
            }
        }
    }
    private void completed(String id, boolean error) {
        if (id == null || !id.startsWith(speechEpoch + ":") || !active) return;
        if (error) { fail("Speech output failed. Tap Voice to retry."); return; }
        if (pending > 0) pending--;
        if (pending == 0) {
            host.stageState("idle");
            if (generating) host.voiceStatus("Thinking on device…");
            else listenLater();
        }
    }
    private void disposeRecognizer() {
        recognitionEpoch++;
        early = "";
        main.removeCallbacks(runEarly);
        if (recognizer != null) host.stageState("idle");
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }
    private void fail(String message) { stop(); host.voiceStatus(message); }
    /** Says one short line (the app's own, not the model's), then listens again. */
    void say(String line) {
        generationStarted();
        generationFinished(line, true);
    }
    void stop() {
        active = false;
        permissionPending = false;
        main.removeCallbacks(listenTask);
        disposeRecognizer();
        speechEpoch++;
        pending = 0;
        if (tts != null) tts.stop();
        host.voiceActive(false);
    }
    void background() {
        foreground = false;
        if (permissionPending) { disposeRecognizer(); return; }
        stop();
    }
    void destroy() {
        destroyed = true;
        stop();
        if (tts != null) { tts.shutdown(); tts = null; }
    }
}
