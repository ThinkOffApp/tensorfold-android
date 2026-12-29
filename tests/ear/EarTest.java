package com.thinkoff.tensorfold;

import java.util.*;

// Stand-ins for Android; Ear itself is compiled from the working tree.
class Clock { static long now; }
class SystemClock { static long elapsedRealtime() { return Clock.now; } }
class Build { static class VERSION { static int SDK_INT = 32; } }
class RecognizerIntent {}
class ParcelFileDescriptor {}
class EarMic {
    static int made, stopped; static boolean refuse; static java.util.function.Consumer<String> failed;
    static EarMic start(Context c, Intent i, java.util.function.Consumer<String> f) { if (refuse) return null; made++; failed = f; return new EarMic(); }
    void stop() { stopped++; } void handedOver() {}
}
class Looper { static Looper getMainLooper() { return null; } }
class Handler {
    record Job(long when, long order, Runnable fn) {}
    static long order;
    static PriorityQueue<Job> queue = new PriorityQueue<>(Comparator.comparingLong(Job::when).thenComparingLong(Job::order));
    Handler(Looper l) {}
    void postDelayed(Runnable fn, long delay) { queue.add(new Job(Clock.now + delay, order++, fn)); }
    void post(Runnable fn) { fn.run(); }
    void removeCallbacks(Runnable fn) { queue.removeIf(j -> j.fn() == fn); }
    static void advance(long ms) {
        long end = Clock.now + ms;
        while (!queue.isEmpty() && queue.peek().when() <= end) { Job j = queue.remove(); Clock.now = j.when(); j.fn().run(); }
        Clock.now = end;
    }
}
class Context {}
class Intent { Intent() {} Intent(Intent i) {} }
class Log { static void i(String t, String m) {} }
class Bundle { String words; Bundle() {} Bundle(String w) { words = w; }
    ArrayList<String> getStringArrayList(String k) { return words == null ? null : new ArrayList<>(List.of(words)); }
    void putStringArrayList(String k, ArrayList<String> l) { words = l.get(0); } }
interface RecognitionListener {
    void onReadyForSpeech(Bundle b); void onBeginningOfSpeech(); void onRmsChanged(float f); void onBufferReceived(byte[] b);
    void onEndOfSpeech(); void onError(int e); void onResults(Bundle b); void onPartialResults(Bundle b); void onEvent(int t, Bundle b);
    default void onSegmentResults(Bundle b) {} default void onEndOfSegmentedSession() {}
}
class SpeechRecognizer {
    static final int ERROR_CLIENT = 5, ERROR_SPEECH_TIMEOUT = 6, ERROR_NO_MATCH = 7, ERROR_RECOGNIZER_BUSY = 8, ERROR_INSUFFICIENT_PERMISSIONS = 9, ERROR_SERVER_DISCONNECTED = 11;
    static int made, starts, cancels;
    static final String RESULTS_RECOGNITION = "r";
    static SpeechRecognizer last;
    RecognitionListener cb;
    boolean destroyed;
    static SpeechRecognizer createOnDeviceSpeechRecognizer(Context c) { made++; return last = new SpeechRecognizer(); }
    void setRecognitionListener(RecognitionListener l) { cb = l; }
    void startListening(Intent i) { if (destroyed) throw new IllegalStateException(); starts++; }
    void cancel() { cancels++; }
    void destroy() { destroyed = true; }
}

public class EarTest {
    static int pass, fail;
    static void test(boolean ok, String name) { if (ok) pass++; else fail++; System.out.println((ok ? "PASS " : "FAIL ") + name); }
    static class Line implements RecognitionListener {
        final List<String> got = new ArrayList<>();
        public void onReadyForSpeech(Bundle b) { got.add("ready"); }
        public void onBeginningOfSpeech() {} public void onRmsChanged(float f) {} public void onBufferReceived(byte[] b) {}
        public void onEndOfSpeech() {} public void onEvent(int t, Bundle b) {}
        public void onError(int e) { got.add("error " + e); }
        public void onResults(Bundle b) { got.add(b.words); }
        public void onPartialResults(Bundle b) { got.add("~" + b.words); }
    }
    static Ear ear;
    static void fresh() { Handler.queue.clear(); Clock.now = 0; SpeechRecognizer.made = SpeechRecognizer.starts = SpeechRecognizer.cancels = 0; SpeechRecognizer.last = null; ear = new Ear(new Context(), 30_000, w -> w.endsWith("open") ? 2000 : 0); EarMic.made = EarMic.stopped = 0; EarMic.refuse = false; }
    static RecognitionListener cb() { return SpeechRecognizer.last.cb; }
    static Line open() { Line l = new Line(); ear.open(new Intent(), l); return l; }

    /** A tenth of a second of a tone with this height; how high it comes out. */
    static int top(Loudness l, int high) {
        byte[] b = new byte[3200]; int best = 0;
        for (int k = 0; k < 1600; k++) { int v = k % 2 == 0 ? high : -high; b[2 * k] = (byte) v; b[2 * k + 1] = (byte) (v >> 8); }
        l.raise(b, b.length);
        for (int k = 0; k < 1600; k++) best = Math.max(best, Math.abs((b[2 * k] & 255) | b[2 * k + 1] << 8));
        return best;
    }
    public static void main(String[] a) {
        fresh();
        for (int i = 0; i < 20; i++) { Line l = open(); cb().onReadyForSpeech(null); cb().onResults(new Bundle("open chrome")); if (!l.got.equals(List.of("ready", "open chrome"))) fail++; }
        test(SpeechRecognizer.made == 1 && SpeechRecognizer.starts == 20 && SpeechRecognizer.cancels == 0, "Twenty lines, one recognizer");
        Line l = open(); RecognitionListener old = cb(); cb().onReadyForSpeech(null); Line two = open();
        old.onResults(new Bundle("late")); cb().onResults(new Bundle("late")); cb().onError(7); cb().onPartialResults(new Bundle("late"));
        test(two.got.isEmpty() && l.got.equals(List.of("ready")) && SpeechRecognizer.cancels == 1, "What the line before still sends is dropped");
        cb().onReadyForSpeech(null); cb().onPartialResults(new Bundle("go")); cb().onResults(new Bundle("go home"));
        test(two.got.equals(List.of("ready", "~go", "go home")), "The new line still arrives");
        test(!ear.listening(), "After a line nobody listens until the next open");
        fresh(); l = open(); Handler.advance(1499); boolean held = SpeechRecognizer.made == 1; Handler.advance(1);
        cb().onReadyForSpeech(null);
        test(held && SpeechRecognizer.made == 2 && l.got.equals(List.of("ready")), "Never ready: a new recognizer after 1.5 s, not 20 s");
        Handler.advance(60_000); test(SpeechRecognizer.starts == 2, "Ready: the check leaves it alone");
        fresh(); l = open(); cb().onError(8); Handler.advance(99); held = SpeechRecognizer.starts == 1; Handler.advance(1);
        test(held && SpeechRecognizer.starts == 2 && SpeechRecognizer.made == 1 && l.got.isEmpty(), "Busy at the start: again after 100 ms, nobody is told");
        fresh(); l = open(); cb().onReadyForSpeech(null); SpeechRecognizer first = SpeechRecognizer.last; cb().onError(11); Handler.advance(100);
        test(first.destroyed && SpeechRecognizer.made == 2 && ear.listening(), "The speech service went away: a new one, listening goes on");
        fresh(); l = open(); for (int i = 0; i < 20 && ear.listening(); i++) { cb().onError(8); Handler.advance(500); }
        test(l.got.equals(List.of("error 8")) && SpeechRecognizer.starts == 8, "Busy every time: told once, after eight tries");
        l = open(); cb().onReadyForSpeech(null); test(l.got.equals(List.of("ready")), "And it can be opened again");
        first = SpeechRecognizer.last; ear.close(); Handler.advance(5000);
        test(first.destroyed && SpeechRecognizer.last == first && !ear.listening(), "Close lets go of the microphone and starts nothing");
        fresh(); open(); cb().onError(8); ear.hush(); Handler.advance(5000); test(SpeechRecognizer.starts == 1, "Hush ends a retry that waits");
        fresh(); l = open(); cb().onReadyForSpeech(null); cb().onError(7); cb().onError(7);
        test(l.got.equals(List.of("ready", "error 7")), "Quiet is told once");
        fresh(); l = open(); cb().onError(9); test(l.got.equals(List.of("error 9")) && !ear.listening(), "A missing permission is told at once");
        Build.VERSION.SDK_INT = 37;
        fresh(); l = open(); cb().onReadyForSpeech(null); RecognitionListener s = cb();
        for (int i = 0; i < 20; i++) { s.onPartialResults(new Bundle("open chrome")); s.onSegmentResults(new Bundle("open chrome")); s.onSegmentResults(new Bundle("")); if (!l.got.equals(List.of("ready", "~open chrome", "open chrome"))) fail++; Handler.advance(700); l = open(); }
        test(SpeechRecognizer.starts == 1 && EarMic.made == 1 && EarMic.stopped == 0, "Long session: twenty lines without one new start");
        l = open(); s.onSegmentResults(new Bundle("open")); Handler.advance(1000); held = l.got.equals(List.of("ready")); s.onPartialResults(new Bundle("chrome")); s.onSegmentResults(new Bundle("chrome"));
        test(held && l.got.equals(List.of("ready", "~open chrome", "open chrome")), "An unfinished line waits for the rest");
        l = open(); s.onSegmentResults(new Bundle("open")); Handler.advance(2000); test(l.got.equals(List.of("ready", "open")), "And is told after its wait when nothing comes");
        l = open(); s.onPartialResults(new Bundle("scroll down")); ear.used("scroll down"); ear.hush(); Handler.advance(500); two = open(); s.onPartialResults(new Bundle("scroll down")); s.onSegmentResults(new Bundle("scroll down"));
        held = two.got.equals(List.of("ready")); s.onSegmentResults(new Bundle("scroll up"));
        test(held && two.got.equals(List.of("ready", "scroll up")), "A line carried out early is not carried out twice");
        ear.hush(); s.onSegmentResults(new Bundle("")); s.onSegmentResults(new Bundle("go home")); Handler.advance(1000); l = open();
        test(l.got.equals(List.of("ready", "go home")), "A line said while the last command still ran comes next");
        ear.hush(); s.onSegmentResults(new Bundle("go home")); Handler.advance(4000); l = open(); test(l.got.equals(List.of("ready")), "But not when it is old");
        ear.used("scroll down"); ear.hush(); s.onSegmentResults(new Bundle("")); s.onSegmentResults(new Bundle("scroll down")); l = open();
        test(l.got.equals(List.of("ready")), "The rest of a used line is not kept, though an empty piece came first");
        ear.used("scroll down"); Handler.advance(1501); s.onSegmentResults(new Bundle("")); s.onSegmentResults(new Bundle("go back")); test(l.got.equals(List.of("ready", "go back")), "Quiet after a used line ends it");
        l = open(); Handler.advance(5000); test(l.got.equals(List.of("ready", "error 7")) && SpeechRecognizer.starts == 1, "Quiet is told after 5 s, the session goes on");
        l = open(); for (int i = 0; i < 4; i++) { Handler.advance(3000); s.onPartialResults(new Bundle("word " + i)); } test(!l.got.contains("error 7"), "Somebody still talking is not quiet");
        l = open(); s.onEndOfSegmentedSession(); Handler.advance(0); cb().onReadyForSpeech(null); test(SpeechRecognizer.starts == 2 && EarMic.made == 2 && EarMic.stopped == 1 && ear.listening(), "The session ended: a new one at once");
        int st = SpeechRecognizer.starts; EarMic.failed.accept("only silence"); test(SpeechRecognizer.starts == st + 1 && EarMic.made == 2 && ear.listening(), "Our recording is silenced: the recognizer's own microphone");
        cb().onReadyForSpeech(null); cb().onResults(new Bundle("go home")); Handler.advance(60_001); open(); test(EarMic.made == 3, "A minute later ours is tried again");
        cb().onReadyForSpeech(null); ear.hush(); Handler.advance(29_999); held = EarMic.stopped == 2; Handler.advance(1); test(held && EarMic.stopped == 3, "Nobody asks for a line for 30 s: the microphone closes");
        open(); cb().onReadyForSpeech(null); ear.close(); test(EarMic.stopped == 4 && SpeechRecognizer.last.destroyed, "Close closes the microphone at once");
        fresh(); EarMic.refuse = true; l = open(); cb().onReadyForSpeech(null); cb().onResults(new Bundle("go home")); test(l.got.equals(List.of("ready", "go home")), "No recording of our own: the old way works");
        fresh(); for (int i = 0; i < 3; i++) { ear.close(); open(); cb().onReadyForSpeech(null); cb().onError(5); } Handler.advance(500); cb().onReadyForSpeech(null); l = open(); cb().onReadyForSpeech(null); cb().onResults(new Bundle("go home"));
        test(l.got.contains("go home"), "A phone that refuses our recording three times gets the old way");
        fresh(); l = open(); cb().onReadyForSpeech(null); s = cb();
        ear.used("Scroll to the bottom"); s.onPartialResults(new Bundle("scroll to the bottom")); held = l.got.equals(List.of("ready")); s.onPartialResults(new Bundle("scroll to the bottom stop"));
        test(held && l.got.equals(List.of("ready", "~stop")), "Stop in the same breath as a used line is heard");
        s.onSegmentResults(new Bundle("Scroll to the bottom, and go home")); test(l.got.equals(List.of("ready", "~stop", "go home")), "So is a second command");
        l = open(); ear.used("scroll down"); s.onSegmentResults(new Bundle("scroll down please")); test(l.got.equals(List.of("ready")), "A please after it is nothing");
        l = open(); s.onSegmentResults(new Bundle("open")); s.onEndOfSegmentedSession(); test(l.got.equals(List.of("ready", "open")), "The session ends while a line waits for more: the line is told");
        fresh(); l = open(); cb().onReadyForSpeech(null); cb().onResults(new Bundle("open")); test(l.got.equals(List.of("ready", "open")), "A phone that answers without pieces: the line is told");
        fresh(); l = open(); cb().onReadyForSpeech(null); cb().onSegmentResults(new Bundle("open")); cb().onError(5); test(l.got.equals(List.of("ready", "open")), "An error while a line waits: the line is told");
        fresh(); open(); cb().onReadyForSpeech(null);
        for (int i = 0; i < 2; i++) { Handler.advance(5000); open(); } held = SpeechRecognizer.starts == 1; Handler.advance(5000);
        test(held && SpeechRecognizer.starts == 2 && ear.listening(), "A recognizer that says nothing at all for 15 s is replaced");
        fresh(); open(); cb().onReadyForSpeech(null); for (int i = 0; i < 100; i++) { Handler.advance(500); cb().onSegmentResults(new Bundle("")); if (!ear.listening()) open(); }
        test(SpeechRecognizer.starts == 1, "A quiet room is not a dead recognizer");
        fresh(); open(); for (int i = 0; i < 2; i++) Handler.advance(2000); held = SpeechRecognizer.made == 2; Handler.advance(500); test(held && SpeechRecognizer.made == 3, "A slow phone gets longer each time");
        ear.hush(); s = cb(); s.onReadyForSpeech(null); s.onSegmentResults(new Bundle("go home")); ear.forgetHeld(); l = open(); test(l.got.equals(List.of("ready")), "Stop forgets the line that waits");
        Loudness loud = new Loudness(); int q = 0;
        for (int k = 0; k < 5; k++) q = top(loud, 1000);
        test(q == 4000, "A quiet voice is made four times as loud: " + q);
        q = top(loud, 30_000); test(q >= 29_990 && q <= 30_010, "A loud one stays as it is, from its first moment: " + q);
        for (int k = 0; k < 40; k++) q = top(loud, 1000);
        test(q == 4000, "And quiet again is raised again: " + q);
        q = top(loud, 10_000); test(q <= 26_100, "Never over the top: " + q);
        System.out.println("RESULT " + pass + " passed, " + fail + " failed"); if (fail > 0) System.exit(1);
    }
}
