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
import android.speech.ModelDownloadListener;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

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
    private final Ear ear;
    private boolean micOpen;
    private TextToSpeech tts;
    private Voice normalVoice;
    private boolean active, foreground, generating, ready, initializing, destroyed;
    private boolean permissionPending;
    private String languageChoice = VoiceLanguage.SYSTEM;
    /** The app asked something on another screen (contacts access, the contact list): the conversation waits for it. */
    private boolean held;
    void hold(boolean on) {
        held = on && active;
        if (held) {   // our own question can be up in this same screen, so nothing else closes the microphone
            main.removeCallbacks(listenTask);
            letGo();
            hush();
        }
        if (!on && active && foreground && ready && !permissionPending && !generating) listenLater();
    }
    /** A phone call was started from the conversation (a tester, S26, 26 Dec 2026: it "stops listening"). Nothing is
     *  heard or said until the call is over and the chat is in front again; then it listens as before. */
    private boolean inCall;
    private long lineFreeSince, lastLook;
    private boolean lastBusy;
    /** What is being read, or waits to be, ends here. */
    private void hush() {
        if (pending == 0) return;
        speechEpoch++;
        pending = 0;
        if (tts != null) tts.stop();
        host.stageState("idle");
    }
    private final Runnable callCheck = this::callCheck;
    private boolean callSeen;
    private static final String CALL_LINE = "Voice waits until your call is over";
    void callStarts() {
        if (!active) return;
        inCall = true;
        callSeen = false;
        lineFreeSince = lastLook = SystemClock.elapsedRealtime();
        lastBusy = false;
        held = false;   // an answer still being written stays "generating": its end opens the microphone, not the call's
        main.removeCallbacks(listenTask);
        letGo();
        speechEpoch++;
        pending = 0;
        if (tts != null) tts.stop();
        host.stageState("idle");
        host.voiceStatus(CALL_LINE);
        main.removeCallbacks(callCheck);
        main.postDelayed(callCheck, 1000);
    }
    /** No phone app could be opened: the conversation goes on at once. */
    void callFailed() {
        if (!inCall) return;
        inCall = false;
        main.removeCallbacks(callCheck);
        foreground();
    }
    private void callCheck() {
        main.removeCallbacks(callCheck);
        if (!inCall || !active || destroyed) return;
        android.media.AudioManager audio = activity.getSystemService(android.media.AudioManager.class);
        boolean busy = audio != null && audio.getMode() != android.media.AudioManager.MODE_NORMAL;
        long now = SystemClock.elapsedRealtime();
        // Android can freeze the app behind the call screen: then the call's end was not seen, and it counts from now.
        if (busy || lastBusy && now - lastLook > 15_000) lineFreeSince = now;
        callSeen |= busy;
        lastBusy = busy;
        lastLook = now;
        long free = now - lineFreeSince;
        if (!foreground) {   // only looks when the call begins and ends; foreground() decides
            if (free <= CallCore.CALL_RETURN_MS) main.postDelayed(callCheck, !callSeen && free < 60_000 ? 1000 : 5000);
            return;
        }
        switch (CallCore.afterCall(free, callSeen, busy)) {
            case WAIT: main.postDelayed(callCheck, 1000); return;
            case OFF: fail("Voice is off after your call. Tap Mic to talk."); return;
            default:
                inCall = false;
                silenceRetries = 0; busyRetries = 0; quietSince = -1;   // its own 20 seconds
                foreground();
        }
    }
    private SpeechText.Stream stream = new SpeechText.Stream();
    private int recognitionEpoch, speechEpoch, pending, silenceRetries;
    /** Voice pauses after this much quiet in a row, not after a number of tries: once Android honoured our 1.5 s
     *  silence setting (f63b5bf) a quiet try lasted 1.5 to 3.5 s, and three of them paused voice after about 8 s
     *  (Fold8, 19 Dec 2026). The try cap stops a recognizer that fails at once from spinning for 20 s. */
    static final long QUIET_PAUSE_MS = 20_000;
    static final int QUIET_MAX_TRIES = 30;
    /** In a room: messages wait here to be read aloud, one at a time, and quiet only closes the microphone. */
    private final java.util.ArrayDeque<String> lines = new java.util.ArrayDeque<>();
    static final int MAX_LINES = 5;
    /** A room left on by mistake does not keep the screen and the voice on for ever. */
    static final long REST_MS = 30 * 60_000;
    private int skipped;
    private boolean room, resting, hearing;
    /** After each message the person gets one undisturbed try to speak before the next one is read. */
    private boolean turn;
    /** The last words before it switches itself off are being spoken. */
    private boolean closing;
    static final String RESTING = "I read new messages aloud. Tap Mic to talk.";
    private final Runnable restOver = this::restEnds;
    /** When the current run of quiet tries began (elapsedRealtime), or -1 when nothing quiet has happened yet. */
    private long quietSince = -1;

    SpeechLoop(Activity activity, Host host) { this.activity = activity; this.host = host; 
        // A question may have a pause in it; a phone command is over with its last word.
        ear = new Ear(activity, 0, words -> PhoneControl.settleMs(activity, words) > 0 ? 0 : 1100); }
    boolean active() { return active; }
    /** On, but with the microphone closed: it waits for the next message in the room, or a tap. */
    boolean resting() { return resting; }
    /** The chat shows a room (its messages are read aloud), another room, or the model again. */
    void room(boolean on) {
        boolean spoke = room && pending > 0;
        room = on;
        lines.clear();
        skipped = 0;
        turn = false;
        closing = false;
        if (!active) return;
        main.removeCallbacks(listenTask);
        disposeRecognizer();   // words begun in one room never go to another one or to the model
        if (spoke) { speechEpoch++; pending = 0; tts.stop(); host.stageState("idle"); }
        if (!resting) listenLater();
        else if (on) rest();
        else stop();           // the microphone was closed: only a tap opens it again
    }
    /** Reads a room's message aloud: after the one being read, and never over the person's own words. */
    void announce(String line) {
        if (!active || !room || destroyed || line == null || line.isEmpty()) return;
        if (lines.size() >= MAX_LINES) skipped++;
        else lines.add(line);
        readNext();
    }
    private boolean readNext() {
        if (!active || !foreground || !ready || destroyed || permissionPending || held || inCall || generating || hearing || turn || pending > 0) return false;
        String line = lines.poll();
        if (line == null) {
            if (skipped == 0) return false;
            line = skipped == 1 ? "One more message is on the screen." : skipped + " more messages are on the screen.";
            skipped = 0;
        }
        main.removeCallbacks(listenTask);
        disposeRecognizer();
        if (resting) endRest();
        silenceRetries = 0; busyRetries = 0; quietSince = -1;   // after it the person has the full time to answer
        enqueue(java.util.Collections.singletonList(line), voiceFor(line));
        return pending > 0;
    }
    private void rest() {
        resting = true;
        main.removeCallbacks(listenTask);
        main.removeCallbacks(restOver);
        main.postDelayed(restOver, REST_MS);
        host.voiceStatus(RESTING);
        host.voiceActive(true);
    }
    /** Someone driving cannot see that it stopped, so it says so. */
    private void restEnds() {
        if (!active || !resting) return;
        endRest();
        closing = true;
        enqueue(java.util.Collections.singletonList("No new messages for half an hour. I stop reading them aloud."));
    }
    private void endRest() {
        resting = false;
        main.removeCallbacks(restOver);
        host.voiceActive(true);
    }
    private void wake() {
        endRest();
        silenceRetries = 0; busyRetries = 0; quietSince = -1;
        listenLater(150);
    }
    void languageChoice(String choice) {
        String norm = VoiceLanguage.normalize(choice);
        if (norm.equals(languageChoice)) return;
        languageChoice = norm;
        chooseVoiceAgain();
    }
    /** For another voice language, chosen here or as the phone's own language: listening follows by itself. */
    void chooseVoiceAgain() {
        if (active) {
            if (ready && tts != null) {
                Voice chosen = selectOfflineVoiceForChoice(tts);
                if (chosen != null && tts.setVoice(chosen) == TextToSpeech.SUCCESS) {
                    normalVoice = chosen;
                }
                if (foreground && !generating && pending == 0 && micOpen) {
                    listenLater(150);
                }
            } else if (foreground && !initializing && !permissionPending) {
                prepareSpeech();
            }
        } else {
            // Re-select offline TTS voice for the new language next time voice starts.
            ready = false;
        }
    }

    /** Query the phone's on-device recognizer (API 33+) for offline Finnish support. */
    static void checkFinnishSupport(Activity activity, Consumer<VoiceLanguage.Support> callback) {
        if (activity == null || callback == null) return;
        if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
            callback.accept(VoiceLanguage.Support.UNSUPPORTED);
            return;
        }
        try {
            final SpeechRecognizer probe = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity);
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            probe.checkRecognitionSupport(intent, activity.getMainExecutor(), new RecognitionSupportCallback() {
                @Override
                public void onSupportResult(RecognitionSupport support) {
                    probe.destroy();
                    VoiceLanguage.Support res = support == null
                            ? VoiceLanguage.Support.UNKNOWN
                            : VoiceLanguage.classify(
                                    support.getInstalledOnDeviceLanguages(),
                                    support.getPendingOnDeviceLanguages(),
                                    support.getSupportedOnDeviceLanguages(),
                                    "fi");
                    callback.accept(res);
                }
                @Override
                public void onError(int error) {
                    probe.destroy();
                    callback.accept(VoiceLanguage.Support.UNKNOWN);
                }
            });
        } catch (RuntimeException e) {
            callback.accept(VoiceLanguage.Support.UNKNOWN);
        }
    }

    /** Ask the on-device speech service (API 33+) to download the offline pack for {@code bcp47Tag}. */
    static void triggerLanguageDownload(Activity activity, String bcp47Tag) {
        if (activity == null || bcp47Tag == null || bcp47Tag.isEmpty()) return;
        if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) return;
        try {
            final SpeechRecognizer dl = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity);
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, bcp47Tag);
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            if (Build.VERSION.SDK_INT >= 34) {
                dl.triggerModelDownload(intent, activity.getMainExecutor(), new ModelDownloadListener() {
                    @Override public void onProgress(int completedPercent) {}
                    @Override public void onSuccess() { dl.destroy(); }
                    @Override public void onScheduled() { dl.destroy(); }
                    @Override public void onError(int error) { dl.destroy(); }
                });
            } else {
                dl.triggerModelDownload(intent);
                new Handler(Looper.getMainLooper()).postDelayed(dl::destroy, 2000);
            }
        } catch (RuntimeException ignored) {
        }
    }
    void foreground() {
        foreground = true;
        if (inCall) { callCheck(); return; }
        if (!active || permissionPending || held) return;
        if (ready) listenLater();
        else prepareSpeech();
    }
    /** After a post in a room: opens the microphone if it is closed. One already open keeps what it is hearing. */
    void listenOn() { if (!micOpen) listenAgain(); }
    /** The conversation goes on after something the app did itself. Only the screen says that the chat is in front: a
     *  late end of a task must not open the microphone behind another app. */
    void listenAgain() { if (foreground) foreground(); }
    void toggle() {
        if (resting) { wake(); return; }
        if (active) { stop(); return; }
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
            host.voiceStatus("On-device speech recognition is unavailable. Text chat still works.");
            return;
        }
        active = true;
        silenceRetries = 0; busyRetries = 0; quietSince = -1;   // a fresh Mic tap starts its own count (a reviewer)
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
            Voice chosen = selectOfflineVoiceForChoice(tts);
            if (chosen == null || tts.setVoice(chosen) != TextToSpeech.SUCCESS) {
                fail("Install an offline voice for your language in Android Settings, Text-to-speech, then try again.");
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
    private Voice selectOfflineVoiceForChoice(TextToSpeech engine) {
        // Never silently fall back to a voice that requires a network connection.
        // Prefer the chosen voice language if an offline TTS voice is installed for it; otherwise fall back to device language.
        String wantLang = VoiceLanguage.resolveIsoLanguage(languageChoice, Locale.getDefault());
        String deviceLang = Locale.getDefault().getLanguage();
        Voice chosen = findOfflineVoice(engine, wantLang);
        if (chosen == null && !wantLang.equals(deviceLang)) {
            chosen = findOfflineVoice(engine, deviceLang);
        }
        return chosen;
    }
    /** Google's engine lists a voice that is not downloaded as needing no network, and then has its server speak the
     *  text (seen 24 Dec 2026 with fi-FI-language). Only an installed voice keeps the words on this phone. */
    static boolean offline(Voice v) {
        return v != null && !v.isNetworkConnectionRequired()
                && (v.getFeatures() == null || !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
    }
    private static Voice findOfflineVoice(TextToSpeech tts, String lang) {
        if (tts == null || lang == null || lang.isEmpty()) return null;
        Voice def = tts.getDefaultVoice();
        if (offline(def)
                && def.getLocale() != null && lang.equalsIgnoreCase(def.getLocale().getLanguage())) {
            return def;
        }
        Voice chosen = null;
        if (tts.getVoices() != null) {
            for (Voice v : tts.getVoices()) {
                if (!offline(v)
                        || v.getLocale() == null || !lang.equalsIgnoreCase(v.getLocale().getLanguage())) {
                    continue;
                }
                if (chosen == null
                        || v.getQuality() > chosen.getQuality()
                        || (v.getQuality() == chosen.getQuality() && v.getLatency() < chosen.getLatency())) {
                    chosen = v;
                }
            }
        }
        return chosen;
    }
    private void runEarly() {
        String l = early;
        early = "";
        if (l.isEmpty() || !active || !foreground || !micOpen) return;
        disposeRecognizer();
        turn = false;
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
        if (resting || readNext()) return;
        if (active && foreground && ready && !generating && !inCall && !held && pending == 0)
            main.postDelayed(listenTask, ms);
    }
    /** Why voice stopped, in words: "recognition error 7" told nobody that it had only heard nothing (a tester, Fold8,
     *  19 Dec 2026). About 20 s of quiet in a row ends it, so the microphone is not left open. */
    static String pausedLine(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "Voice paused: I heard nothing for 20 seconds. Tap Mic to talk.";
            case SpeechRecognizer.ERROR_AUDIO: return "Voice paused: the microphone gave no sound. Tap Mic to try again.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Voice paused: LocalFrontier may not use the microphone. Allow it in Settings.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "Voice paused: another app is listening. Tap Mic to try again.";
            case 12:
            case 13: return "Voice paused: on-device speech for this language is not installed.";
            default: return "Voice paused (speech error " + error + "). Tap Mic to try again.";
        }
    }

    private void listen() {
        if (Build.VERSION.SDK_INT < 31) { fail("On-device voice requires Android 12 or later."); return; }
        if (!active || !foreground || generating || inCall || held || pending != 0 || destroyed) return;
        disposeRecognizer();
        if (quietSince < 0) quietSince = SystemClock.elapsedRealtime();
        final int epoch = recognitionEpoch;
        try {
            RecognitionListener line = new RecognitionListener() {
                private boolean valid() { return epoch == recognitionEpoch && active && foreground && !destroyed; }
                public void onReadyForSpeech(Bundle b) { if (valid()) { busyRetries = 0; host.stageState("listening"); host.voiceStatus("Listening… tap Voice off to pause"); } }
                public void onBeginningOfSpeech() { if (valid()) hearing = true; }
                public void onRmsChanged(float rms) { }
                public void onBufferReceived(byte[] bytes) { }
                public void onEndOfSpeech() { if (valid()) { host.stageState("idle"); host.voiceStatus("Recognizing on device…"); } }
                public void onPartialResults(Bundle b) {
                    if (!valid()) return;
                    ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String l = r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
                    if (l.isEmpty()) return;
                    hearing = true;
                    if (l.equals(early)) return;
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
                    boolean again = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && ++busyRetries < 4;
                    if (!again) turn = false;
                    if (quiet && ++silenceRetries < QUIET_MAX_TRIES && SystemClock.elapsedRealtime() - quietSince < QUIET_PAUSE_MS) {
                        listenLater(20);   // the recognizer stays, so it can listen on at once
                    } else if (again) {
                        // The last recognizer may not have let go yet when the next one starts this soon (a reviewer).
                        listenLater(350);
                    } else if (room && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && error != 12 && error != 13) {
                        // Reading aloud goes on without the microphone; it opens again after the next message.
                        if (!readNext() && active) rest();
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
                    turn = false;
                    silenceRetries = 0;
                    busyRetries = 0;
                    quietSince = -1;
                    host.transcript(PhoneControl.pick(activity, results));
                }
            };
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, VoiceLanguage.resolveTag(languageChoice, Locale.getDefault()));
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            PhoneControl.expect(activity, intent);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            // No silence-length extras. Sent as an int (f63b5bf) the on-device service honoured them, but it counts the quiet
            // BEFORE speech too: each try closed 1.3-1.9 s after the mic opened and then stayed deaf for about 1.8 s
            // while it finished, so words that started a second late were never heard, by a tester or by the Duo (Fold8,
            // 19 Dec 2026). The service's own end-of-speech default is what worked all along (our long was ignored).
            micOpen = true;
            ear.open(intent, line);
        } catch (RuntimeException e) { fail("On-device recognition could not start: " + e.getMessage()); }
    }
    void generationStarted() {
        generating = true;
        turn = false;
        main.removeCallbacks(listenTask);
        disposeRecognizer();
        stream = new SpeechText.Stream();
        if (room) {
            // The microphone was closed: the answer opens it again, as a message read aloud does.
            if (resting) endRest();
            closing = false;
            silenceRetries = 0; busyRetries = 0; quietSince = -1;
            if (pending > 0) return;   // a message being read is read to its end, the answer comes after it
        }
        speechEpoch++;
        pending = 0;
        if (tts != null) tts.stop();
    }
    /** An answer in a room that will not come: nothing of it was said, and the conversation goes on. */
    void generationDropped() {
        if (!generating) return;
        generating = false;
        if (pending == 0) listenLater();
    }
    /** whole: a tool call follows, so this text will not grow. Its last sentence is read before the tool runs. */
    void generationText(String cumulative, boolean whole) {
        if (!active || !foreground || !ready || inCall || held || destroyed) return;
        // Taken back (it became a drawing): what was said stays said, the finished answer has the rest.
        if (stream.grows(cumulative)) enqueue(stream.update(cumulative, whole));
    }
    void generationFinished(String answer, boolean success) {
        generating = false;
        if (active && inCall) host.voiceStatus(CALL_LINE);
        if (!active || !foreground || !ready || inCall || held || destroyed) return;   // nothing is read into a phone call
        if (!success) { fail("Voice paused: generation stopped or failed."); return; }
        // Nothing to say (a reply that only calls a tool): listen again.
        if (answer.trim().isEmpty()) { if (pending == 0) listenLater(); return; }
        enqueue(stream.finish(answer));
        if (pending == 0) listenLater();
        else host.voiceStatus(speakingStatus());
    }
    /** A muted phone looks as if the app only wrote its answer (RedMagic, 22 Dec 2026), so say that the sound is off. */
    private String speakingStatus() {
        android.media.AudioManager audio = activity.getSystemService(android.media.AudioManager.class);
        boolean silent = audio != null && audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0;
        return silent ? "The sound is off. Turn the volume up to hear " + (room ? "the messages." : "the answer.") : room ? "Reading aloud… tap On to turn the voice off" : "Speaking… tap Stop to interrupt";
    }
    private int utteranceNumber;
    /** The offline voice of the message's own language, when the phone has one. */
    private Voice voiceFor(String line) {
        String lang = VoiceLanguage.of(line);
        if (lang == null || normalVoice.getLocale() != null && lang.equalsIgnoreCase(normalVoice.getLocale().getLanguage())) return normalVoice;
        Voice other = findOfflineVoice(tts, lang);
        return other == null ? normalVoice : other;
    }
    private void enqueue(List<String> segments) { enqueue(segments, normalVoice); }
    private void enqueue(List<String> segments, Voice with) {
        for (String segment : segments) {
            for (String chunk : SpeechText.chunks(segment, TextToSpeech.getMaxSpeechInputLength() - 1)) {
                if (pending == 0) host.selectVoice(tts, with);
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
            boolean over = closing && lines.isEmpty() && skipped == 0;
            closing = false;
            if (over) { stop(); return; }
            turn = room && !generating;
            if (generating) host.voiceStatus("Thinking on device…");
            else listenLater();
        }
    }
    private void disposeRecognizer() {
        recognitionEpoch++;
        hearing = false;
        early = "";
        main.removeCallbacks(runEarly);
        if (micOpen) host.stageState("idle");
        micOpen = false;
        ear.hush();
    }
    /** The microphone is somebody else's now, or not needed: the recognizer goes too. */
    private void letGo() { disposeRecognizer(); ear.close(); }
    private void fail(String message) { stop(); host.voiceStatus(message); }
    /** Says one short line (the app's own, not the model's), then listens again. */
    void say(String line) {
        generationStarted();
        generationFinished(line, true);
    }
    void stop() {
        active = false;
        permissionPending = false;
        resting = false;
        turn = false;
        closing = false;
        main.removeCallbacks(restOver);
        lines.clear();
        skipped = 0;
        held = false;
        inCall = false;
        main.removeCallbacks(callCheck);
        main.removeCallbacks(listenTask);
        letGo();
        speechEpoch++;
        pending = 0;
        if (tts != null) tts.stop();
        host.voiceActive(false);
    }
    void background() {
        foreground = false;
        if (permissionPending || held || inCall) {
            letGo();
            hush();
            return;
        }
        stop();
    }
    void destroy() {
        destroyed = true;
        stop();
        if (tts != null) { tts.shutdown(); tts = null; }
    }
}
