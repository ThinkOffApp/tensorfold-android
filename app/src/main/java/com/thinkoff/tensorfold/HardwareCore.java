package com.thinkoff.tensorfold;

/**
 * Pure copy and state helpers for Settings > Hardware (mirrors the iPhone Hardware page).
 * Only devices that work today are shown; no "coming soon" rows.
 */
final class HardwareCore {
    static final String TITLE = "Hardware";
    static final String INTRO = "Your phone is the brain. These give it hands, a big screen and other devices to talk to.";

    static final String ROW_REMOTE = "Remote";
    static final String ROW_PENDANT = "Pendant or board";
    static final String ROW_PENDANT_CAMERA = "Pendant camera";
    static final String PENDANT_CAMERA_HOW = "See live what the pendant's camera sees";
    static final String ROW_PROJECTOR = "Projector or TV";
    static final String ROW_COMPUTERS = "Computers and other phones";

    static final String PROJECTOR_HOW = "Use Cast or Smart View, or a USB-C to HDMI adapter if your phone supports video output";
    static final String PROJECTOR_DETAIL = PROJECTOR_HOW
            + ".\n\nOpen a Canvas page to put live visuals on the wall.";
    static final String PROJECTOR_ACTION = "Draw glowing shapes";
    static final String PROJECTOR_PROMPT = "Make a full-screen page for a projector: slow glowing shapes that drift and change colour on a pure black background. No text and no buttons.";

    static final String HINT_OPEN_CHAT = "Open a chat first.";
    static final String HINT_MODEL_BUSY = "Wait for the current answer to finish.";

    static final class ActionState {
        final boolean enabled;
        final String hint;

        ActionState(boolean enabled, String hint) {
            this.enabled = enabled;
            this.hint = hint;
        }
    }

    interface ProjectorHost {
        void closeSettings();
        void ensureCanvasOn();
        String getDraft();
        void setDraft(String text);
        void submitPrompt();
    }

    private HardwareCore() {}

    static String settingsSubtitle(boolean remoteOffered, boolean pendantOffered) {
        return remoteOffered ? "Remote: control your phone by voice. " + settingsSubtitle(false, pendantOffered) : pendantOffered
                ? "Pendant or board, projector or TV, computers and other phones"
                : "Projector or TV, computers and other phones";
    }

    static String badge(boolean remoteOn, boolean pendantOffered, boolean pendantConnected, boolean serverOn) {
        return remoteOn || (pendantOffered && pendantConnected) || serverOn ? "On" : "Off";
    }

    static String pendantSubtitle(String stateLabel) {
        if (stateLabel == null || stateLabel.trim().isEmpty()) return "Disconnected";
        return stateLabel.trim();
    }

    /** serverFailed: Server mode is on but could not start. */
    static String computersSubtitle(boolean serverOn, boolean serverFailed, int connectedApps) {
        String server = serverFailed ? "Server mode is not working" : "Server mode is on";
        if (serverOn && connectedApps > 0) {
            return server + " · " + connectedApps + (connectedApps == 1 ? " app" : " apps");
        }
        if (serverOn) return server;
        if (connectedApps > 0) {
            return connectedApps + (connectedApps == 1 ? " connected app" : " connected apps");
        }
        return "Use this phone's model from your computer or other apps";
    }

    /** Policy for the "Draw glowing shapes" button: disabled in a room or while the model is answering. */
    static ActionState projectorActionState(boolean inRoom, boolean busy) {
        if (inRoom) return new ActionState(false, HINT_OPEN_CHAT);
        if (busy) return new ActionState(false, HINT_MODEL_BUSY);
        return new ActionState(true, null);
    }

    static String projectorMessage(boolean inRoom, boolean busy) {
        ActionState s = projectorActionState(inRoom, busy);
        return s.hint == null ? PROJECTOR_DETAIL : PROJECTOR_DETAIL + "\n\n" + s.hint;
    }

    /**
     * Runs "Draw glowing shapes" without posting into a room or erasing a half-written draft.
     * Returns true if the prompt was submitted, false if blocked by room/busy state.
     */
    static boolean runProjectorAction(boolean inRoom, boolean busy, ProjectorHost host) {
        if (!projectorActionState(inRoom, busy).enabled) return false;
        String saved = host.getDraft();
        if (saved == null) saved = "";
        host.closeSettings();
        host.ensureCanvasOn();
        host.setDraft(PROJECTOR_PROMPT);
        try {
            host.submitPrompt();
        } finally {
            host.setDraft(saved);
        }
        return true;
    }
}
