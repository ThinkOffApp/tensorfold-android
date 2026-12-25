package com.thinkoff.tensorfold;

import android.Manifest;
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
import android.util.Log;

import java.util.ArrayList;

/**
 * Listens over other apps, on the device: for "stop" while a command runs, and for the next command after it. The
 * microphone is only used while the Stop line or the microphone button is on the screen. After a command it listens by
 * itself for LISTEN_MS and takes plain commands only, since anybody in the room may be talking; after a tap on the
 * button it takes any line, and the model gets what is not a plain command. Never while Group mode has the microphone.
 * All of it runs on the main thread.
 */
final class ControlVoice {
    private static final String TAG = "LF-CTL";
    /**
     * How long the button keeps listening after the last thing said. 12 s ended it while a tester was still looking at
     * the screen (Fold8, 18 Dec 2026); two minutes, and every time speech starts the clock starts again. The recognizer
     * runs on the phone; × or "stop listening" ends it at once.
     */
    private static final long LISTEN_MS = 120_000;

    private final PhoneControlService service;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private int epoch, errors;
    private boolean working, open, tapped;
    private long until;
    /** When the recognizer last said anything: ready, speech, words, an error. */
    private long heardFrom;
    /**
     * A recognizer that went quiet: ready, and then nothing at all for half a minute while words were spoken (Fold8,
     * 18 Dec 2026, after a search in Chrome). It is started again.
     */
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (!open) return;
            // Let go after errors (a camera had the microphone): listening starts again by itself, as it did not
            // before until the button was tapped (a tester: "listening tends to go off in apps like camera and insta").
            if (recognizer == null) {
                if (working || SystemClock.elapsedRealtime() < until) listen();
                return;
            }
            if (SystemClock.elapsedRealtime() - heardFrom > 20_000) {
                Log.i(TAG, "recognizer silent 20 s, starting it again");
                heardFrom = SystemClock.elapsedRealtime();
                again();
            }
            main.postDelayed(this, 5_000);
        }
    };
    private String note = "";
    /** Words heard so far that are a whole command already; they run when nothing is added (DirectCommand.settleMs). */
    private String early = "";
    private final Runnable runEarly = this::runEarly;

    ControlVoice(PhoneControlService s) { service = s; }

    private boolean silencedSaid;

    /** Whether Android silences our recording because another app (a camera) records. */
    private boolean silenced() {
        if (Build.VERSION.SDK_INT < 29) return false;
        android.media.AudioManager am = service.getSystemService(android.media.AudioManager.class);
        if (am == null) return false;
        for (android.media.AudioRecordingConfiguration c : am.getActiveRecordingConfigurations())
            if (c.isClientSilenced()) return true;
        return false;
    }

    private boolean possible() {
        return Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(service)
                && service.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                && !FaceToFaceStore.load(service).enabled;
    }

    /** A step is running (any thread): listen for "stop". In the chat its own microphone may be on, so not there. */
    void working() {
        main.post(() -> {
            boolean first = !working;
            if (first) Log.i(TAG, "voice: step running");
            working = true;
            open = true;
            service.hideMic();
            if ((first || recognizer == null) && possible() && !service.chatInFront()) listen();
        });
    }

    /** The command is over (any thread): the button, with what went wrong if anything, and listening for the next. */
    void next(String problem) {
        main.post(() -> {
            Log.i(TAG, "voice: step over");
            working = false;
            tapped = false;
            if (!possible()) { closeNow(); return; }
            open = true;
            errors = 0;
            note = problem == null ? "" : problem;
            until = SystemClock.elapsedRealtime() + LISTEN_MS;
            listen();
        });
    }

    /** The button: any line now, also for the model. */
    void tapped() {
        working = false;
        tapped = true;
        errors = 0;
        note = "";
        until = SystemClock.elapsedRealtime() + LISTEN_MS;
        listen();
    }

    void close() { main.post(this::closeNow); }

    private void closeNow() {
        if (open) Log.i(TAG, "voice: closed" + (service.chatInFront() ? " (chat in front)" : ""));
        working = open = tapped = false;
        drop();
        service.hideMic();
    }

    private void drop() {
        epoch++;
        early = "";
        main.removeCallbacks(runEarly);
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }

    private void rest() {
        drop();
        tapped = false;
        if (open && !working) service.mic(note.isEmpty() ? "🎤 Tap to talk" : note + "\n🎤 Tap to talk");
    }

    /** The microphone failed a few times in a row: let go of it, and try again after a pause (longer each time). */
    private void retryLater() {
        drop();
        if (!working && SystemClock.elapsedRealtime() > until) { rest(); return; }
        if (!working) service.mic(note + "\n🎤 Tap to talk");
        long wait = Math.min(10_000, 2_000L * ++retries);
        Log.i(TAG, "voice: microphone failing, trying again in " + wait / 1000 + " s");
        final int e = epoch;
        main.postDelayed(() -> { if (e == epoch && open && recognizer == null) listen(); }, wait);
    }

    private int retries;

    private void again() {
        if (!open) return;
        if (!working && SystemClock.elapsedRealtime() > until) { rest(); return; }
        drop();
        final int e = epoch;
        main.postDelayed(() -> { if (e == epoch && open) listen(); }, 150);
    }

    private void runEarly() {
        String l = early;
        early = "";
        if (!open || working || l.isEmpty()) return;
        Log.i(TAG, "ran before the end of the line");
        PhoneControl.heardAlso = java.util.Collections.emptyList();
        heard(l);
    }

    private void listen() {
        if (Build.VERSION.SDK_INT < 31) return;
        // The chat has its own Mic: with LocalFrontier in front the floating one lets go of the microphone.
        if (!working && service.chatInFront()) { closeNow(); return; }
        drop();
        // "Listening" is shown once the recognizer is ready, not while it starts (review, 18 Dec 2026).
        final int e = epoch;
        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(service);
            recognizer.setRecognitionListener(new RecognitionListener() {
                private boolean mine() {
                    if (e == epoch && open) { heardFrom = SystemClock.elapsedRealtime(); return true; }
                    return false;
                }
                private String first(Bundle b) {
                    ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    return r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
                }
                public void onReadyForSpeech(Bundle b) {
                    if (!mine()) return;
                    Log.i(TAG, "listening" + (working ? " for stop" : ""));
                    errors = 0;   // ready again: earlier errors are behind it
                    retries = 0;
                    if (!working) service.mic(note.isEmpty() ? "🎤 Listening…" : note + "\n🎤 Listening…");
                }
                public void onBeginningOfSpeech() { if (mine() && !working) until = SystemClock.elapsedRealtime() + LISTEN_MS; }
                public void onRmsChanged(float rms) {}
                public void onBufferReceived(byte[] bytes) {}
                public void onEndOfSpeech() {}
                public void onEvent(int type, Bundle b) {}
                public void onPartialResults(Bundle b) {
                    if (!mine()) return;
                    String l = first(b);
                    if (working) { if (DirectCommand.hasStop(l)) stopped(); return; }
                    if (l.isEmpty() || l.equals(early)) return;
                    main.removeCallbacks(runEarly);
                    long ms = PhoneControl.settleMs(service, l);
                    early = ms > 0 ? l : "";
                    if (ms > 0) main.postDelayed(runEarly, ms);
                }
                public void onError(int error) {
                    if (!mine()) return;
                    boolean quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
                    // Quiet ends too, without words: "listening" over and over with nothing done was these (Fold8, 18 Dec 2026).
                    Log.i(TAG, quiet ? "heard nothing (" + (error == SpeechRecognizer.ERROR_NO_MATCH ? "no match" : "no speech") + ")" : "recognizer error " + error);
                    // A camera recording in front (Instagram's story camera) takes the microphone: Android gives us
                    // silence then. Said once, so the user knows why nothing is heard (19 Dec 2026).
                    if (quiet && silenced()) {
                        if (!silencedSaid) Log.i(TAG, "voice: another app has the microphone, we get silence");
                        silencedSaid = true;
                        if (!working) note = "Another app is using the microphone. Talk to me when it lets go";
                    } else if (!quiet || error == SpeechRecognizer.ERROR_NO_MATCH) {
                        silencedSaid = false;
                    }
                    // Speech that came to nothing says so; plain silence just listens on.
                    if (error == SpeechRecognizer.ERROR_NO_MATCH && !working) note = "Didn't catch that. Say it again";
                    // 8, busy: the last recognizer has not let go yet (or the chat's own mic has it). Not a failure of
                    // hearing: wait longer and try again, without counting it (a tester: "error 8 coming up often").
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        drop();
                        final int e2 = epoch;
                        main.postDelayed(() -> { if (e2 == epoch && open) listen(); }, 900);
                        return;
                    }
                    // 11, disconnected: the "stop" listener of a command that just finished, let go of on purpose.
                    if (error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED) { again(); return; }
                    if (!quiet && ++errors >= 3) {
                        note = "Can't hear here (error " + error + "), trying again";
                        retryLater();
                        return;
                    }
                    again();
                }
                public void onResults(Bundle b) {
                    if (!mine()) return;
                    errors = 0;
                    PhoneControl.heardAlso = new java.util.ArrayList<>(b == null || b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) == null
                            ? new java.util.ArrayList<String>() : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                    java.util.ArrayList<String> got = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    Log.i(TAG, "heard " + (got == null ? 0 : got.size()) + " results, first " + (got == null || got.isEmpty() ? 0 : got.get(0).length()) + " chars");
                    heard(DirectCommand.pick(b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)));
                }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            PhoneControl.expect(service, i);
            recognizer.startListening(i);
            heardFrom = SystemClock.elapsedRealtime();
            main.removeCallbacks(watchdog);
            main.postDelayed(watchdog, 5_000);
        } catch (RuntimeException x) {
            Log.w(TAG, "recognizer did not start", x);
            note = "Can't hear here, trying again";
            retryLater();
        }
    }

    private void stopped() {
        Log.i(TAG, "stop heard");
        drop();
        PhoneControl.stopFromOverlay();
    }

    /** A debug build's adb hook (HeardForTest): the line as if heard, on the main thread. */
    void heardForTest(String line) {
        main.post(() -> heard(line));
    }

    private void heard(String line) {
        if (working) {
            if (DirectCommand.hasStop(line)) stopped();
            else again();
            return;
        }
        if (line.isEmpty()) { again(); return; }
        note = "";
        if (DirectCommand.endsListening(line)) { closeNow(); return; }
        boolean any = tapped;
        drop();
        if (PhoneControl.direct(service, line, false, did -> { if (did == null) main.post(() -> notDirect(line, any)); })) return;
        notDirect(line, any);
    }

    private void notDirect(String line, boolean any) {
        // Heard, but no phone command: say what was heard instead of listening on in silence. a tester: "it says
        // listening but does not do anything" (review, 18 Dec 2026). The model only on a tap, since
        // anybody in the room may be talking.
        if (!any && DirectCommand.looksLikeRequest(line)) {
            Log.i(TAG, "heard a request that is no direct command: to the model");
            any = true;
        }
        if (!any) {
            note = "Heard “" + (line.length() > 40 ? line.substring(0, 39) + "…" : line) + "”: not a phone command. Tap 🎤 to ask the model";
            Log.i(TAG, "heard a line that is no phone command");
            again();
            return;
        }
        service.hideMic();
        working = true;
        // What was heard, so that a misheard line can be stopped at once.
        service.status("“" + (line.length() > 60 ? line.substring(0, 59) + "…" : line) + "” · asking the model");
        if (PhoneControl.ask(line)) return;
        service.hideStatus();
        working = false;
        // The chat would not take it: busy with an answer, a room open, or tools off. Say so, not the command list.
        note = "LocalFrontier can't take that now (still answering, a room open, or tools off). Open it to see";
        rest();
    }
}
