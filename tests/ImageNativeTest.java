package com.thinkoff.tensorfold;

/** Host check for ImageNative when liblfimage.so is absent (safe fallback and argument guards). */
public final class ImageNativeTest {
    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        check(!ImageNative.ready(), "host JVM should report ready() == false without arm64 liblfimage.so");
        check(ImageNative.open("/tmp/nope", "sd15") == 0L, "open returns 0 when unloaded");
        check(ImageNative.open(null, "sd15") == 0L, "open guards null modelDir");
        check(ImageNative.open("/tmp/nope", null) == 0L, "open guards null kind");
        check(ImageNative.generate(0L, "cat", 512, 512, 4, 42L, "/tmp/out.png", (d, t) -> {})
                == ImageNative.ERR_NOT_LOADED, "generate returns ERR_NOT_LOADED when unloaded");
        check(ImageNative.generate(0L, "cat 🐱", 512, 512, 4, 42L, "/tmp/out.png", "/tmp/ref.png", (d, t) -> {})
                == ImageNative.ERR_NOT_LOADED, "generate with refPng returns ERR_NOT_LOADED when unloaded");
        ImageNative.cancel(0L);
        ImageNative.close(0L);
        check(!ImageNative.lastError().isEmpty(), "lastError reports load failure");
        System.out.println("ImageNativeTest: " + checks + " checks passed");
    }
}
