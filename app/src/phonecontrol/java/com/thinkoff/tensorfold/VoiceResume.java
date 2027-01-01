package com.thinkoff.tensorfold;

/** Whether listening comes back after the phone ended our app. No Android in here, see VoiceResumeTest. */
final class VoiceResume {
    private VoiceResume() {}

    /** At most this long after the app ended: later nobody expects the microphone to open by itself. */
    static final long SOON_MS = 60_000;

    /**
     * {@code until}: when listening would have ended by itself; {@code times}: how often it came back since the last
     * command that was carried out, so that an app closed over and over does not go on for ever. The reasons are
     * ApplicationExitInfo's: 2 signal, 3 low memory, 9 too much of something, 13 the system's other reasons (the
     * RedMagic's "huge"). Not the user's stop (10, 11), an update (16), a crash (4, 5) or a changed permission (8).
     */
    static boolean wanted(long until, long now, int reason, long died, int times) {
        boolean system = reason == 2 || reason == 3 || reason == 9 || reason == 13;
        return system && now < until && died > 0 && died <= now && now - died <= SOON_MS && times < 3;
    }
}
