package com.thinkoff.tensorfold;

/** Host check for AudioNative when liblfaudio.so is absent (safe fallback and argument guards). */
public final class AudioNativeTest {
    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        check(!AudioNative.ready(), "host JVM should report ready() == false without arm64 liblfaudio.so");
        check(AudioNative.open("/tmp/nope", "sfx") == 0L, "open returns 0 when unloaded");
        check(AudioNative.open("/tmp/nope", "sfx", "cpu") == 0L, "open(cpu) returns 0 when unloaded");
        check(AudioNative.open("/tmp/nope", "music", "vulkan") == 0L, "open(vulkan) returns 0 when unloaded");
        check(AudioNative.backend(0L).isEmpty(), "backend(0) returns empty string");
        check(AudioNative.open(null, "sfx") == 0L, "open guards null modelDir");
        check(AudioNative.open("/tmp/nope", null) == 0L, "open guards null kind");
        check(AudioNative.generate(0L, "rain on a tent", 10.0f, 42L, "/tmp/out.wav", (d, t) -> {})
                == AudioNative.ERR_NOT_LOADED, "generate returns ERR_NOT_LOADED when unloaded");
        AudioNative.cancel(0L);
        AudioNative.close(0L);
        check(!AudioNative.lastError().isEmpty(), "lastError reports load failure");
        System.out.println("AudioNativeTest: " + checks + " checks passed");
    }
}
