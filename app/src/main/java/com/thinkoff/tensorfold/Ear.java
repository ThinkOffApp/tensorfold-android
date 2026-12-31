package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import java.util.ArrayList;
import java.util.function.ToLongFunction;

/**
 * Listening that does not stop between lines, as on the iPhone. Our own recording ({@link EarMic}) runs into one long
 * recognizer session (Android 13 and up). With its own microphone Android's recognizer ended every quiet try after 5 s
 * and the next one was deaf at first; on the RedMagic it often reported "no speech" while the microphone heard the voice
 * clearly (27 Dec 2026: 0 of 5 commands that way, all of them with our recording). Phones where that fails keep the old
 * way, with one recognizer for all lines: a new one each time was once not ready for 21 s. Main thread only.
 */
final class Ear {
    /** A session that is not listening after this long never will: a fresh recognizer takes over. */
    static final long READY_MS = 1_500;
    /** Quiet this long is told, as the recognizer's own microphone would. The session goes on. */
    static final long QUIET_MS = 5_000;
    static final long DEAD_MS = 14_000;
    /** After our recording failed, the recognizer's own microphone is used for this long. */
    static final long OWN_WAY_MS = 60_000;
    private static final int MAX_TRIES = 8;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable check = this::notReady, retry = this::start, quiet = this::quiet, idle = this::end, settled = this::settled;
    /** How long to wait for more words after these. */
    private final ToLongFunction<String> pause;
    /** The session stays this long while nobody asks for a line. */
    private final long keepMs;
    private SpeechRecognizer recognizer;
    private RecognitionListener listener;
    private Intent intent;
    private EarMic mic;
    private int session, tries, fedFails;
    private boolean started, ready, fed, used;
    private long ownWayUntil = -1;
    private String before = "";
    private Bundle last;
    /** A line that came while nobody asked: said while the last command was still running. The next open() gets it. */
    static final long HELD_MS = 4_000;
    private Bundle held;
    private long heldAt;

    Ear(Context c, long keepMs, ToLongFunction<String> pause) { context = c; this.keepMs = keepMs; this.pause = pause; }

    void open(Intent i, RecognitionListener l) {
        boolean goesOn = fed && ready;
        if (!goesOn) end();
        intent = i;
        listener = l;
        tries = 0;
        forget();
        main.removeCallbacks(idle);
        if (goesOn) {
            main.postDelayed(quiet, QUIET_MS);
            l.onReadyForSpeech(null);
            Bundle h = held;
            held = null;
            if (h != null && now() - heldAt < HELD_MS && listener == l) {
                final int id = session;
                main.post(() -> { if (id == session && listener == l) take().onResults(h); });
            }
        } else start();
    }

    /** A line is being listened to, or its start is under way. */
    boolean listening() { return listener != null; }

    /** The words heard so far were carried out: what else this breath brings is not a new line. */
    void used(String words) { if (fed) { used = true; usedAt = now(); usedWords = plain(words); } }
    private long usedAt;
    private String usedWords = "";
    private static String plain(String w) { return w == null ? "" : w.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}' ]+", " ").replaceAll(" +", " ").trim(); }

    /** What was said after the words already carried out, in the same breath: "scroll to the bottom ... stop". */
    private String after(String words) {
        String w = plain(words);
        if (usedWords.isEmpty() || !w.startsWith(usedWords + " ")) return "";
        return w.substring(usedWords.length() + 1).replaceFirst("^(?:(?:and|then|please|now|thanks|thank you|a bit|a little)(?: |$))+", "").trim();
    }

    /** A line that waits is not wanted any more ("stop"). */
    void forgetHeld() { held = null; }

    /** When the recognizer itself last said anything. */
    private long lastCall;

    /** Nobody wants a line right now. */
    void hush() {
        boolean was = listener != null;
        listener = null;
        forget();
        if (!fed) { if (was) end(); return; }
        main.removeCallbacks(idle);
        if (keepMs > 0) main.postDelayed(idle, keepMs); else end();
    }

    /** Lets go of the recognizer and the microphone: listening is over, or another part of the app listens now. */
    void close() {
        listener = null;
        end();
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }

    private void forget() {
        before = "";
        last = null;
        main.removeCallbacks(quiet);
        main.removeCallbacks(settled);
    }

    private void end() {
        boolean running = started;
        session++;
        started = ready = fed = used = false;
        held = null;
        forget();
        main.removeCallbacks(check);
        main.removeCallbacks(retry);
        main.removeCallbacks(idle);
        if (mic != null) { mic.stop(); mic = null; }
        if (running && recognizer != null) recognizer.cancel();
    }

    @android.annotation.TargetApi(31)   // SpeechLoop asks for the version first
    private void start() {
        if (listener == null) return;
        tries++;
        ready = used = false;
        fed = Build.VERSION.SDK_INT >= 33 && (ownWayUntil < 0 || now() > ownWayUntil);
        if (recognizer == null) recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
        final int id = ++session;
        recognizer.setRecognitionListener(new Session(id));
        Intent i = new Intent(intent);
        if (fed) {
            mic = EarMic.start(context, i, why -> main.post(() -> { if (id == session) ownWay(why); }));
            if (mic == null) { fed = false; ownWayUntil = now() + OWN_WAY_MS; }
        }
        main.removeCallbacks(check);
        main.postDelayed(check, Math.min(READY_MS * tries, 6_000));   // a slow phone gets longer each time
        lastCall = now();
        started = true;
        recognizer.startListening(i);
    }

    private static long now() { return android.os.SystemClock.elapsedRealtime(); }

    /** Our recording gives nothing (another app has the microphone, or Android keeps it from us): the old way for a while. */
    private void ownWay(String why) {
        Log.i("LF-EAR", "own recording: " + why + ", the recognizer's microphone for a while");
        ownWayUntil = now() + OWN_WAY_MS;
        RecognitionListener l = listener;
        fresh();
        listener = l;
        if (l != null) { tries = 0; start(); }
    }

    private void notReady() {
        if (listener == null || ready) return;
        Log.i("LF-EAR", "not listening after " + (now() - lastCall) + " ms, a new recognizer");
        boolean wasFed = fed;
        fresh();
        if (wasFed && ++fedFails >= 3) { fedFails = 0; ownWayUntil = now() + OWN_WAY_MS; }
        again(0, SpeechRecognizer.ERROR_RECOGNIZER_BUSY);
    }

    private void fresh() {
        end();
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
    }

    private void again(long ms, int error) {
        if (tries >= MAX_TRIES) {
            RecognitionListener l = listener;
            listener = null;
            fresh();
            if (l != null) l.onError(error);
            return;
        }
        main.postDelayed(retry, ms);
    }

    private void quiet() {
        if (listener == null || !fed) return;
        // Pieces come twice a second even in a silent room. None at all: this session is dead, whatever it said before.
        if (now() - lastCall > DEAD_MS) {
            Log.i("LF-EAR", "the recognizer went silent, a new one");
            fresh();
            tries = 0;
            start();
            return;
        }
        take().onError(SpeechRecognizer.ERROR_NO_MATCH);
    }

    /** The line is over; the session stays for the next one, for keepMs. */
    private RecognitionListener take() {
        RecognitionListener l = listener;
        listener = null;
        forget();
        if (fed) { main.removeCallbacks(idle); main.postDelayed(idle, Math.max(keepMs, 400)); }
        return l;
    }

    private void settled() {
        if (listener == null || last == null) return;
        Bundle b = last;
        take().onResults(b);
    }

    private static String first(Bundle b) {
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
    }

    private static Bundle line(String words) {
        ArrayList<String> r = new ArrayList<>();
        r.add(words);
        Bundle b = new Bundle();
        b.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, r);
        return b;
    }

    /** The callbacks of one session. What an earlier one still sends is dropped. */
    private final class Session implements RecognitionListener {
        private final int id;
        Session(int id) { this.id = id; }
        private boolean live() { return id == session && listener != null; }

        public void onReadyForSpeech(Bundle b) {
            if (id != session) return;
            lastCall = now();
            if (mic != null) mic.handedOver();
            ready = true;
            main.removeCallbacks(check);
            if (listener == null) return;
            if (fed) { main.removeCallbacks(quiet); main.postDelayed(quiet, QUIET_MS); }
            listener.onReadyForSpeech(b);
        }
        public void onBeginningOfSpeech() {
            if (id == session) lastCall = now();
            if (!live() || !ready || used) return;
            if (fed) { main.removeCallbacks(quiet); main.postDelayed(quiet, QUIET_MS); }   // the words are on their way
            listener.onBeginningOfSpeech();
        }
        public void onRmsChanged(float rms) { }
        public void onBufferReceived(byte[] bytes) { }
        public void onEndOfSpeech() { if (live() && ready && !fed) listener.onEndOfSpeech(); }
        public void onEvent(int type, Bundle b) { }
        public void onPartialResults(Bundle b) {
            if (id == session) lastCall = now();
            if (!live() || !ready) return;
            if (!fed) { listener.onPartialResults(b); return; }
            String words = first(b);
            if (used) {
                words = after(words);
                if (words.isEmpty()) return;
                b = line(words);
            }
            if (words.isEmpty()) return;
            main.removeCallbacks(quiet);
            main.removeCallbacks(settled);
            main.postDelayed(quiet, QUIET_MS);
            listener.onPartialResults(before.isEmpty() ? b : line(before + " " + words));
        }
        public void onSegmentResults(Bundle b) {
            if (id != session) return;
            fedFails = 0;
            lastCall = now();
            String words = first(b);
            // Empty pieces come twice a second; only the piece with the words ends the used line, or quiet after it.
            if (used) {
                if (words.isEmpty()) { if (now() - usedAt > 1_500) used = false; return; }
                used = false;
                words = after(words);
                if (words.isEmpty()) return;
                b = line(words);
            }
            if (words.isEmpty()) return;
            tries = 0;
            if (listener == null) { held = b; heldAt = now(); return; }
            last = before.isEmpty() ? b : line(before + " " + words);
            before = before.isEmpty() ? words : before + " " + words;
            main.removeCallbacks(quiet);
            main.removeCallbacks(settled);
            long wait = pause.applyAsLong(before);
            if (wait > 0) main.postDelayed(settled, wait); else settled();
        }
        public void onEndOfSegmentedSession() {
            if (id != session) return;
            Log.i("LF-EAR", "the long session ended, a new one");
            Bundle b = last;
            end();
            if (!tell(b) && listener != null) again(0, SpeechRecognizer.ERROR_RECOGNIZER_BUSY);
        }
        public void onResults(Bundle b) {
            if (id != session || !ready) return;
            if (fed) { onSegmentResults(b); if (id == session) onEndOfSegmentedSession(); return; }
            if (listener == null) return;
            RecognitionListener l = done();
            l.onResults(b);
        }
        public void onError(int error) {
            if (id != session) return;
            boolean silence = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
            // The end of the line before, told late: this session has not begun yet.
            if (!ready && silence) return;
            boolean lost = error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED || error == SpeechRecognizer.ERROR_CLIENT;
            boolean busy = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && !ready;
            if (listener == null) { end(); return; }
            if (lost || busy || (fed && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)) {
                Log.i("LF-EAR", "error " + error + (ready ? " while listening" : " at the start") + (fed ? ", own recording" : "") + ", try " + tries);
                if (fed && !silence && !busy && ++fedFails >= 3) { fedFails = 0; ownWayUntil = now() + OWN_WAY_MS; }
                Bundle b = last;
                if (lost) fresh(); else end();
                if (tell(b)) return;
                again(silence ? 0 : Math.min(100L * tries, 500), error);
                return;
            }
            RecognitionListener l = done();
            l.onError(error);
        }
        /** Words that waited for more when the session ended are a line. */
        private boolean tell(Bundle b) {
            RecognitionListener l = listener;
            if (l == null || b == null) return false;
            listener = null;
            l.onResults(b);
            return true;
        }
        /** This session ended by itself: nothing to cancel. */
        private RecognitionListener done() {
            RecognitionListener l = listener;
            session++;
            listener = null;
            started = ready = false;
            forget();
            main.removeCallbacks(check);
            return l;
        }
    }
}
