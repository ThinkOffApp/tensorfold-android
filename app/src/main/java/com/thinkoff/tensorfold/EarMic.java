package com.thinkoff.tensorfold;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.ParcelFileDescriptor;
import android.speech.RecognizerIntent;
import android.util.Log;

import java.io.IOException;
import java.util.function.Consumer;

/** Our own recording, poured into the on-device recognizer. The sound goes nowhere else and is not kept. */
final class EarMic {
    private static final int RATE = 16_000;
    /** Only zeros for this long: Android gives the microphone to somebody else. A quiet room is never all zeros. */
    private static final int SILENCED_CHUNKS = 30;
    /** The pipe is full and stays full this long: nobody reads. */
    private static final int UNREAD_CHUNKS = 30;
    private volatile boolean running = true;
    private final AudioRecord record;
    private final ParcelFileDescriptor in, out;

    private EarMic(AudioRecord r, ParcelFileDescriptor[] pipe) { record = r; in = pipe[0]; out = pipe[1]; }

    /** Starts recording and tells the intent where the sound comes from; null when this phone does not let us. */
    @SuppressLint("MissingPermission")   // the callers listen only with the microphone allowed
    static EarMic start(Context c, Intent i, Consumer<String> failed) {
        AudioRecord r = null;
        try {
            AudioFormat f = new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
            int least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            r = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION).setAudioFormat(f)
                    .setBufferSizeInBytes(Math.max(least, RATE * 2)).build();
            r.startRecording();
            if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("not recording");
            EarMic m = new EarMic(r, ParcelFileDescriptor.createPipe());
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, m.in);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE);
            i.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE);
            Thread t = new Thread(() -> m.pour(failed), "lf-ear");
            t.setDaemon(true);
            t.start();
            return m;
        } catch (IOException | RuntimeException e) {
            Log.w("LF-EAR", "own recording did not start", e);
            if (r != null) r.release();
            return null;
        }
    }

    /** Closes the microphone at once, whatever the pouring thread is doing. */
    void stop() {
        running = false;
        release();
        handedOver();
    }

    /** The recognizer has its own copy of the reading end: ours would hide that it went away. */
    synchronized void handedOver() { try { in.close(); } catch (IOException ignored) { } }

    private boolean released;
    private synchronized void release() {
        if (released) return;
        released = true;
        try { record.stop(); } catch (RuntimeException ignored) { }
        record.release();
    }

    @android.annotation.TargetApi(33)   // Ear feeds a recognizer only from Android 13
    private void pour(Consumer<String> failed) {
        String why = null;
        try {
            // Never wait for a recognizer that does not read: the microphone would stay open behind the wait.
            android.system.Os.fcntlInt(out.getFileDescriptor(), android.system.OsConstants.F_SETFL, android.system.OsConstants.O_NONBLOCK);
            byte[] b = new byte[RATE / 10 * 2];   // a tenth of a second, written whole or not at all (under PIPE_BUF)
            int zeros = 0, unread = 0;
            Loudness loud = new Loudness();
            while (running) {
                int n = record.read(b, 0, b.length);
                if (!running) break;
                if (n < 0) { why = "error " + n; break; }
                if (n == 0) continue;
                boolean sound = false;
                for (int k = 0; k < n && !sound; k++) sound = b[k] != 0;
                zeros = sound ? 0 : zeros + 1;
                if (zeros >= SILENCED_CHUNKS) { why = "only silence"; break; }
                loud.raise(b, n);
                try {
                    android.system.Os.write(out.getFileDescriptor(), b, 0, n);
                    unread = 0;
                } catch (android.system.ErrnoException e) {
                    if (e.errno != android.system.OsConstants.EAGAIN) { why = "the recognizer went away"; break; }
                    if (++unread >= UNREAD_CHUNKS) { why = "the recognizer does not read it"; break; }
                }
            }
        } catch (android.system.ErrnoException | IOException | RuntimeException e) {
            why = "failed";
        } finally {
            release();
            handedOver();
            try { out.close(); } catch (IOException ignored) { }
        }
        if (running && why != null) failed.accept(why);
    }
}
