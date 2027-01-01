package android.util;

/** For the tests on the computer: android.jar's own Log only throws. */
public final class Log {
    private Log() {}
    public static int i(String tag, String text) { return 0; }
    public static int w(String tag, String text) { return 0; }
    public static int w(String tag, String text, Throwable error) { return 0; }
}
