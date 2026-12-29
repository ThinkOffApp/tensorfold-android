package com.thinkoff.tensorfold;

/** When Server mode starts the one-time GPU check by itself. No Android in here, see GpuCheckStartTest. */
final class GpuCheckStart {
    private GpuCheckStart() {}

    /**
     * {@code roomOpen}: the check keeps the message box busy, so it never starts over a room. It is asked for again when
     * the room closes. {@code judged}: this phone's GPU has its verdict already. {@code modelHere} looks at the files, so
     * it is asked last.
     */
    static boolean now(boolean serverMode, boolean busy, boolean roomOpen, boolean judged,
                       java.util.function.BooleanSupplier modelHere) {
        return serverMode && !busy && !roomOpen && !judged && modelHere.getAsBoolean();
    }
}
