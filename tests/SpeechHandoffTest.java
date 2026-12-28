package com.thinkoff.tensorfold;

import java.io.File;
import java.util.Random;

/** Host-JVM regression tests for speech callbacks, missed DONE, and Duo START timing. */
public final class SpeechHandoffTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        FaceToFaceClient.Playback prev = new FaceToFaceClient.Playback(1);
        FaceToFaceClient.Playback next = new FaceToFaceClient.Playback(2);
        next.finish(prev.id);
        next.finish(null);
        check(next.done.getCount() == 1, "late callback stopped the next voice");
        next.finish(next.id);
        next.finish(next.id);
        check(next.done.getCount() == 0, "matching completion did not unblock speech");

        LfChirp.UtteranceTracker tracker = new LfChirp.UtteranceTracker();
        LfChirp.UtteranceSegment first = tracker.onStart(1, 1000);
        tracker.finishRecognition(first.id);
        check(tracker.speakerIdForSegment(first.id) == 1, "lost Duo tag on final");
        check(tracker.openForListen(2500).speakerId == 0, "person misidentified after missed DONE");
        LfChirp.UtteranceSegment second = tracker.onStart(1, 3000);
        tracker.finishRecognition(first.id);
        check(!second.closed && tracker.onDone(1, 4000) == second, "old result closed new turn");

        File ios = new File(System.getProperty("user.home"), "work/lfchirp-fixtures/ios/id1_start.wav");
        short[] start = ios.exists() ? LfChirp.readWav(ios) : LfChirp.encodePcm16(1, LfChirp.EVENT_START);
        // Replay at different phases relative to the 200 ms AudioRecord read, with room noise.
        final int ms = LfChirp.SAMPLE_RATE / 1000;
        int worst = 0;
        for (int offset = 0; offset < 200; offset++) {
            short[] samples = new short[1000 * ms];
            Random rng = new Random(offset);
            for (int i = 0; i < samples.length; i++) {
                int j = i - offset * ms;
                double signal = j >= 0 && j < start.length ? start[j] * 0.06 : 0;
                samples[i] = (short)(signal + 500 * Math.sin(2 * Math.PI * 60 * i / LfChirp.SAMPLE_RATE)
                        + 100 * rng.nextGaussian());
            }
            short[] roll = new short[1200 * ms];
            int detected = Integer.MIN_VALUE;
            for (int end = 200; end <= 1000 && detected == Integer.MIN_VALUE; end += 200) {
                System.arraycopy(samples, 0, roll, roll.length - end * ms, end * ms);
                for (LfChirp.Frame f : LfChirp.decodeAll(roll)) {
                    check(f.deviceId == 1 && f.event == LfChirp.EVENT_START, "wrong chirp");
                    detected = end - offset - start.length / ms;
                }
            }
            check(detected != Integer.MIN_VALUE, "missed START at offset " + offset);
            worst = Math.max(worst, detected);
        }
        check(worst + 330 < FaceToFaceClient.AFTER_START_MS, "recognizer late for first word");
        System.out.println("SpeechHandoffTest passed, START 200/200, iOS=" + ios.exists()
                + ", worst delay from end of START=" + worst + " ms");
    }
}
