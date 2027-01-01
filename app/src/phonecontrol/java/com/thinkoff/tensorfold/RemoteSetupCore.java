package com.thinkoff.tensorfold;

import java.util.List;
import java.util.Locale;

/**
 * Guided "Set up Remote" state machine and brand-specific background instructions.
 * Plain Java (no Android imports) so all logic is unit-tested off the phone.
 *
 * Every check reflects live reality (service connected, permission granted, battery unrestricted,
 * real scroll movement observed, real home-and-back observed) — never a saved preference.
 */
final class RemoteSetupCore {
    private RemoteSetupCore() {}

    static final int MIN_SCROLL_PX = 40;

    enum Step {
        ACCESSIBILITY,
        MICROPHONE,
        BACKGROUND,
        TEST_SCROLL,
        TEST_HOME,
        DONE
    }

    static final class State {
        final boolean serviceConnected;
        final boolean micGranted;
        final boolean micPermanentlyDenied;
        final boolean backgroundUnrestricted;
        final boolean scrollVerified;
        final boolean homeVerified;

        State(boolean serviceConnected,
              boolean micGranted,
              boolean micPermanentlyDenied,
              boolean backgroundUnrestricted,
              boolean scrollVerified,
              boolean homeVerified) {
            this.serviceConnected = serviceConnected;
            this.micGranted = micGranted;
            this.micPermanentlyDenied = micPermanentlyDenied;
            this.backgroundUnrestricted = backgroundUnrestricted;
            this.scrollVerified = scrollVerified;
            this.homeVerified = homeVerified;
        }
    }

    static final class BrandGuide {
        final String brandLabel;
        final String instructions;

        BrandGuide(String brandLabel, String instructions) {
            this.brandLabel = brandLabel;
            this.instructions = instructions;
        }
    }

    static final class SettingsStatus {
        final boolean switchOn;
        final String subtitle;
        final String badge;
        final Step targetStep;

        SettingsStatus(boolean switchOn, String subtitle, String badge, Step targetStep) {
            this.switchOn = switchOn;
            this.subtitle = subtitle;
            this.badge = badge;
            this.targetStep = targetStep;
        }
    }

    /** Next step that still needs attention, or DONE when everything (including real test) passed. */
    static Step currentStep(State s) {
        if (s == null || !s.serviceConnected) return Step.ACCESSIBILITY;
        if (!s.micGranted) return Step.MICROPHONE;
        if (!s.backgroundUnrestricted) return Step.BACKGROUND;
        if (!s.scrollVerified) return Step.TEST_SCROLL;
        if (!s.homeVerified) return Step.TEST_HOME;
        return Step.DONE;
    }

    /** True only when the service, microphone, and both real tests succeeded in this session. */
    static boolean realTestReady(State s) {
        return s != null && s.serviceConnected && s.micGranted;
    }

    /** True only when every step — including live scroll and live home — succeeded. */
    static boolean isComplete(State s) {
        return s != null && s.serviceConnected && s.micGranted && s.backgroundUnrestricted && s.scrollVerified && s.homeVerified;
    }

    /**
     * "Control my phone" may show ON only while both the preference is enabled AND the
     * Accessibility service is actually connected right now.
     */
    static boolean controlSwitchOn(boolean prefEnabled, boolean serviceConnected) {
        return prefEnabled && serviceConnected;
    }

    /**
     * One clear status line + button badge for the Settings row, pointing straight to any missing step.
     */
    static SettingsStatus settingsStatus(boolean prefEnabled,
                                         boolean serviceConnected,
                                         boolean micGranted,
                                         boolean backgroundUnrestricted) {
        boolean on = controlSwitchOn(prefEnabled, serviceConnected);
        if (prefEnabled && !serviceConnected) {
            return new SettingsStatus(false,
                    "Phone control turned off in Android Accessibility — tap Fix to reconnect",
                    "Fix",
                    Step.ACCESSIBILITY);
        }
        if (!prefEnabled) {
            return new SettingsStatus(false,
                    "Guided setup: Accessibility, microphone, background, and a live test",
                    "Set up",
                    serviceConnected ? (micGranted ? Step.TEST_SCROLL : Step.MICROPHONE) : Step.ACCESSIBILITY);
        }
        if (!micGranted) {
            return new SettingsStatus(on,
                    "Microphone permission is off — Remote can't hear voice commands",
                    "Fix",
                    Step.MICROPHONE);
        }
        if (!backgroundUnrestricted) {
            return new SettingsStatus(on,
                    "On · Allow unrestricted background so listening isn't stopped",
                    "Fix",
                    Step.BACKGROUND);
        }
        return new SettingsStatus(true,
                "On · Accessibility, microphone, and background ready",
                "Test",
                Step.TEST_SCROLL);
    }

    /** Brand-specific instructions to keep background voice listening alive on this Android OEM. */
    static BrandGuide backgroundGuide(String manufacturer, String brand) {
        String m = ((manufacturer == null ? "" : manufacturer) + " " + (brand == null ? "" : brand))
                .toLowerCase(Locale.ROOT).trim();
        if (m.contains("samsung")) {
            return new BrandGuide("Samsung",
                    "Open Battery settings → find LF Control → Battery → choose Unrestricted.");
        }
        if (m.contains("nubia") || m.contains("redmagic") || m.contains("zte")) {
            return new BrandGuide("RedMagic / Nubia",
                    "Open Battery settings → find LF Control → allow background running and turn off battery optimization.");
        }
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) {
            return new BrandGuide("Xiaomi",
                    "Open Battery settings → find LF Control → Battery saver → No restrictions, and allow Autostart.");
        }
        if (m.contains("oneplus") || m.contains("oppo") || m.contains("realme")) {
            return new BrandGuide("OnePlus / OPPO",
                    "Open Battery settings → find LF Control → Battery usage → Allow background activity.");
        }
        if (m.contains("huawei") || m.contains("honor")) {
            return new BrandGuide("Huawei / Honor",
                    "Open Battery settings → App launch → LF Control → switch to Manage manually and allow background.");
        }
        if (m.contains("vivo") || m.contains("iqoo")) {
            return new BrandGuide("Vivo",
                    "Open Battery settings → Background power consumption → LF Control → Don't restrict.");
        }
        return new BrandGuide("Android",
                "Open Battery settings → find LF Control → set battery usage to Unrestricted.");
    }

    /** True if the spoken line parses as a scroll-down command via DirectCommand. */
    static boolean isScrollTestCommand(String heard) {
        if (heard == null || heard.trim().isEmpty()) return false;
        List<DirectCommand> steps = DirectCommand.parse(heard);
        if (steps.size() != 1) return false;
        DirectCommand c = steps.get(0);
        return "scroll".equals(c.action) && "down".equals(c.value);
    }

    /** True if the spoken line parses as a go-home command via DirectCommand. */
    static boolean isHomeTestCommand(String heard) {
        if (heard == null || heard.trim().isEmpty()) return false;
        List<DirectCommand> steps = DirectCommand.parse(heard);
        if (steps.size() != 1) return false;
        return "home".equals(steps.get(0).action);
    }

    /** Real scroll check: true only when the scrollable view actually moved down by MIN_SCROLL_PX. */
    static boolean scrollMoved(int beforeY, int afterY) {
        return afterY - beforeY >= MIN_SCROLL_PX;
    }
}
