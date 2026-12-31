package com.thinkoff.tensorfold;

/**
 * Caramel 2 (libcaramel_jni.so), the voice that reads a picture book. Only the process of VoiceService may touch this
 * class: the first use loads the library, and throws a LinkageError when this build has none (see VoiceModels.built).
 */
final class CaramelNative {
    static { System.loadLibrary("caramel_jni"); }

    private CaramelNative() {}

    /** On the thread that speaks. False stops. */
    interface Progress { boolean step(int done, int of); }

    /** Null: fine, otherwise the error. Writes a 48 kHz mono WAV of 16 bits. */
    static native String speak(String modelDir, String text, String voice, String tone, long seed, int steps, int threads,
                               String outWav, Progress p);

    /** Null: the files are complete and readable. */
    static native String check(String modelDir);
}
