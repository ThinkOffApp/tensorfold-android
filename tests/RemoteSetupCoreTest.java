package com.thinkoff.tensorfold;

/**
 * Plain-Java checks for the guided "Set up Remote" flow (RemoteSetupCore):
 * step ordering, live-only Control-my-phone status, brand battery instructions,
 * and real-test command/scroll verification.
 */
public final class RemoteSetupCoreTest {
    private static int checks = 0;

    private static void check(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        // 1. Step progression follows exact order: Accessibility -> Microphone -> Background -> Scroll -> Home -> Done.
        check(RemoteSetupCore.currentStep(new RemoteSetupCore.State(false, false, false, false, false, false))
                == RemoteSetupCore.Step.ACCESSIBILITY, "starts at ACCESSIBILITY");
        check(RemoteSetupCore.currentStep(new RemoteSetupCore.State(true, false, false, false, false, false))
                == RemoteSetupCore.Step.MICROPHONE, "moves to MICROPHONE once service connects");
        check(RemoteSetupCore.currentStep(new RemoteSetupCore.State(true, true, false, false, false, false))
                == RemoteSetupCore.Step.BACKGROUND, "moves to BACKGROUND once mic granted");
        check(RemoteSetupCore.currentStep(new RemoteSetupCore.State(true, true, false, true, false, false))
                == RemoteSetupCore.Step.TEST_SCROLL, "moves to TEST_SCROLL once background unrestricted");
        check(RemoteSetupCore.currentStep(new RemoteSetupCore.State(true, true, false, true, true, false))
                == RemoteSetupCore.Step.TEST_HOME, "moves to TEST_HOME after real scroll");
        check(RemoteSetupCore.currentStep(new RemoteSetupCore.State(true, true, false, true, true, true))
                == RemoteSetupCore.Step.DONE, "reaches DONE after real home");

        // Dropping Accessibility at any time sends the user straight back to ACCESSIBILITY.
        check(RemoteSetupCore.currentStep(new RemoteSetupCore.State(false, true, false, true, true, true))
                == RemoteSetupCore.Step.ACCESSIBILITY, "service drop forces ACCESSIBILITY");
        check(!RemoteSetupCore.isComplete(new RemoteSetupCore.State(false, true, false, true, true, true)),
                "not complete if service dropped");
        check(!RemoteSetupCore.isComplete(new RemoteSetupCore.State(true, true, false, false, true, true)),
                "not complete while the background step is open");
        check(RemoteSetupCore.isComplete(new RemoteSetupCore.State(true, true, false, true, true, true)), "complete with every step");

        // 2. "Control my phone" switch may be ON only while service is really connected.
        check(!RemoteSetupCore.controlSwitchOn(true, false), "switch OFF when pref true but service disconnected");
        check(!RemoteSetupCore.controlSwitchOn(false, true), "switch OFF when pref false");
        check(RemoteSetupCore.controlSwitchOn(true, true), "switch ON only when pref true AND service connected");

        // 3. Settings status line points straight to the missing step when something drops.
        RemoteSetupCore.SettingsStatus dropped = RemoteSetupCore.settingsStatus(true, false, true, true);
        check(!dropped.switchOn, "dropped status switch is off");
        check("Fix".equals(dropped.badge), "dropped status badge is Fix");
        check(dropped.targetStep == RemoteSetupCore.Step.ACCESSIBILITY, "dropped status targets ACCESSIBILITY");

        RemoteSetupCore.SettingsStatus noMic = RemoteSetupCore.settingsStatus(true, true, false, true);
        check(noMic.switchOn, "switch on while service connected");
        check("Fix".equals(noMic.badge), "missing mic badge is Fix");
        check(noMic.targetStep == RemoteSetupCore.Step.MICROPHONE, "missing mic targets MICROPHONE");

        RemoteSetupCore.SettingsStatus noBg = RemoteSetupCore.settingsStatus(true, true, true, false);
        check("Fix".equals(noBg.badge), "restricted background badge is Fix");
        check(noBg.targetStep == RemoteSetupCore.Step.BACKGROUND, "restricted background targets BACKGROUND");

        RemoteSetupCore.SettingsStatus ready = RemoteSetupCore.settingsStatus(true, true, true, true);
        check(ready.switchOn && "Test".equals(ready.badge) && ready.targetStep == RemoteSetupCore.Step.TEST_SCROLL,
                "ready status shows Test and targets TEST_SCROLL");

        // 4. Brand-specific background guidance.
        check(RemoteSetupCore.backgroundGuide("samsung", "samsung").instructions.contains("Unrestricted"), "Samsung guide");
        check(RemoteSetupCore.backgroundGuide("nubia", "REDMAGIC").brandLabel.contains("RedMagic"), "RedMagic guide");
        check(RemoteSetupCore.backgroundGuide("Xiaomi", "Redmi").instructions.contains("Autostart"), "Xiaomi guide");
        check(RemoteSetupCore.backgroundGuide("OnePlus", "OnePlus").instructions.contains("Allow background"), "OnePlus guide");
        check(RemoteSetupCore.backgroundGuide("Google", "google").instructions.contains("Unrestricted"), "Pixel default guide");

        // 5. Real test command matching and scroll delta verification.
        check(RemoteSetupCore.isScrollTestCommand("scroll down"), "scroll down matches");
        check(RemoteSetupCore.isScrollTestCommand("please scroll down"), "please scroll down matches");
        check(!RemoteSetupCore.isScrollTestCommand("scroll up"), "scroll up does not pass scroll-down test");
        check(!RemoteSetupCore.isScrollTestCommand("hello world"), "unrelated speech rejected");

        check(RemoteSetupCore.isHomeTestCommand("go home"), "go home matches");
        check(RemoteSetupCore.isHomeTestCommand("home"), "home matches");
        check(!RemoteSetupCore.isHomeTestCommand("open chrome"), "open chrome does not pass home test");

        check(!RemoteSetupCore.scrollMoved(0, 0), "0px did not move");
        check(!RemoteSetupCore.scrollMoved(0, 20), "20px too small");
        check(RemoteSetupCore.scrollMoved(0, 40), "40px passes");
        check(RemoteSetupCore.scrollMoved(100, 320), "220px delta passes");

        System.out.println("RemoteSetupCoreTest: " + checks + " checks passed");
    }
}
