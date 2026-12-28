package com.thinkoff.tensorfold;

public final class HardwareCoreTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    private static final class FakeHost implements HardwareCore.ProjectorHost {
        boolean closed = false;
        boolean canvasOn = false;
        String draft = "";
        String submitted = null;

        @Override public void closeSettings() { closed = true; }
        @Override public void ensureCanvasOn() { canvasOn = true; }
        @Override public String getDraft() { return draft; }
        @Override public void setDraft(String text) { draft = text; }
        @Override public void submitPrompt() {
            submitted = draft;
            draft = "";   // mirrors ChatActivity.submit() clearing the composer
        }
    }

    public static void main(String[] args) {
        check("Hardware".equals(HardwareCore.TITLE), "title");
        check("Your phone is the brain. These give it hands, a big screen and other devices to talk to."
                .equals(HardwareCore.INTRO), "intro");
        check("Pendant or board".equals(HardwareCore.ROW_PENDANT), "pendant row");
        check("Pendant camera".equals(HardwareCore.ROW_PENDANT_CAMERA), "pendant camera row");
        check("Projector or TV".equals(HardwareCore.ROW_PROJECTOR), "projector row");
        check("Computers and other phones".equals(HardwareCore.ROW_COMPUTERS), "computers row");
        check("Use Cast or Smart View, or a USB-C to HDMI adapter if your phone supports video output"
                .equals(HardwareCore.PROJECTOR_HOW), "projector how");
        check("Make a full-screen page for a projector: slow glowing shapes that drift and change colour on a pure black background. No text and no buttons."
                .equals(HardwareCore.PROJECTOR_PROMPT), "iphone prompt parity");

        check(HardwareCore.settingsSubtitle(true, true).startsWith("Remote") && !HardwareCore.settingsSubtitle(false, false).contains("Remote"), "Remote only where it is offered");
        check(HardwareCore.settingsSubtitle(false, true).contains("Pendant or board"), "github subtitle has pendant");
        check(!HardwareCore.settingsSubtitle(false, false).contains("Pendant"), "play subtitle hides pendant");
        check(HardwareCore.settingsSubtitle(false, false).contains("Projector or TV"), "play subtitle keeps projector");

        check("Off".equals(HardwareCore.badge(false, true, false, false)), "both off");
        check("On".equals(HardwareCore.badge(true, false, false, false)), "remote on");
        check("On".equals(HardwareCore.badge(false, true, true, false)), "pendant on");
        check("On".equals(HardwareCore.badge(false, true, false, true)), "server on");
        check("Off".equals(HardwareCore.badge(false, false, true, false)), "play ignores pendant");
        check("On".equals(HardwareCore.badge(false, false, false, true)), "play server on");

        check("Disconnected".equals(HardwareCore.pendantSubtitle(null)), "null state");
        check("Connected: ESP32 Agent 020D".equals(HardwareCore.pendantSubtitle("Connected: ESP32 Agent 020D")), "connected state");

        check(HardwareCore.computersSubtitle(false, false, 0).contains("computer"), "computers idle");
        check("Server mode is on".equals(HardwareCore.computersSubtitle(true, false, 0)), "server only");
        check("Server mode is on · 1 app".equals(HardwareCore.computersSubtitle(true, false, 1)), "server + 1 app");
        check("Server mode is on · 3 apps".equals(HardwareCore.computersSubtitle(true, false, 3)), "server + 3 apps");
        check("Server mode is not working".equals(HardwareCore.computersSubtitle(true, true, 0)), "server failed");
        check("Server mode is not working · 1 app".equals(HardwareCore.computersSubtitle(true, true, 1)), "server failed + 1 app");
        check("2 connected apps".equals(HardwareCore.computersSubtitle(false, false, 2)), "apps only");

        // Button policy: room open
        HardwareCore.ActionState roomState = HardwareCore.projectorActionState(true, false);
        check(!roomState.enabled && HardwareCore.HINT_OPEN_CHAT.equals(roomState.hint), "room disables button");
        check(HardwareCore.projectorMessage(true, false).contains("Open a chat first"), "room message hint");
        FakeHost roomHost = new FakeHost();
        roomHost.draft = "hello room";
        check(!HardwareCore.runProjectorAction(true, false, roomHost), "room blocks submit");
        check(!roomHost.closed && !roomHost.canvasOn && roomHost.submitted == null, "room leaves UI untouched");
        check("hello room".equals(roomHost.draft), "room keeps draft");

        // Button policy: model busy
        HardwareCore.ActionState busyState = HardwareCore.projectorActionState(false, true);
        check(!busyState.enabled && HardwareCore.HINT_MODEL_BUSY.equals(busyState.hint), "busy disables button");
        check(HardwareCore.projectorMessage(false, true).contains("Wait for the current answer"), "busy message hint");
        FakeHost busyHost = new FakeHost();
        busyHost.draft = "half typed";
        check(!HardwareCore.runProjectorAction(false, true, busyHost), "busy blocks submit");
        check(!busyHost.closed && !busyHost.canvasOn && busyHost.submitted == null, "busy leaves UI untouched");
        check("half typed".equals(busyHost.draft), "busy keeps draft");

        // Button policy: normal chat with draft typed
        HardwareCore.ActionState okState = HardwareCore.projectorActionState(false, false);
        check(okState.enabled && okState.hint == null, "normal chat enables button");
        FakeHost okHost = new FakeHost();
        okHost.draft = "remember to call Anna";
        check(HardwareCore.runProjectorAction(false, false, okHost), "normal chat submits");
        check(okHost.closed && okHost.canvasOn, "normal chat closes settings and enables canvas");
        check(HardwareCore.PROJECTOR_PROMPT.equals(okHost.submitted), "submitted exact projector prompt");
        check("remember to call Anna".equals(okHost.draft), "restored half-written draft after submit");

        System.out.println("HardwareCoreTest: " + passed + " checks passed");
    }
}
