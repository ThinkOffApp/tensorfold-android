package com.thinkoff.tensorfold;

import java.util.Collections;
import java.util.Map;

/**
 * JVM test for {@link VisionGroundingCore} and {@link PhonePlan} visual fallback rules:
 * privacy blocking (sensitive apps, security settings, password fields), memory guard (Q8 vs F16),
 * sparse-screen hint logic, and UI-TARS 0..1000 coordinate parsing/clamping.
 */
public final class VisionGroundingTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    private static ScreenNode btn(String label, boolean password) {
        ScreenNode n = new ScreenNode(password ? "android.widget.EditText" : "android.widget.Button", password ? "hunter2" : label);
        n.clickable = true;
        n.password = password;
        n.editable = password;
        if (password) n.hint = label;
        n.bounds(0, 120, 400, 220);
        return n;
    }

    private static ScreenDump makeDump(String app, String pkg, String title, ScreenNode... children) {
        ScreenNode root = new ScreenNode("android.widget.FrameLayout", "");
        root.bounds(0, 0, 1080, 2400);
        if (title != null && !title.isEmpty()) {
            ScreenNode t = new ScreenNode("android.widget.TextView", title);
            t.bounds(0, 0, 1080, 80);
            root.add(t);
        }
        for (ScreenNode c : children) root.add(c);
        return ScreenDump.render(root, app, pkg);
    }

    public static void main(String[] args) {
        // 1. Privacy guard: sensitive packages (bank, messaging, Play Store) refused
        ScreenDump bank = makeDump("OP", "fi.op.android.opmobiili", "Accounts");
        check(VisionGroundingCore.screenshotRefusal(bank) != null, "bank app blocks screenshot");
        ScreenDump whatsapp = makeDump("WhatsApp", "com.whatsapp", "Chats");
        check(VisionGroundingCore.screenshotRefusal(whatsapp) != null, "WhatsApp blocks screenshot");

        // 2. Privacy guard: security Settings page refused
        ScreenDump secSettings = makeDump("Settings", "com.android.settings", "Screen lock");
        check(VisionGroundingCore.screenshotRefusal(secSettings) != null, "security Settings blocks screenshot");

        // 3. Privacy guard: password field anywhere on screen refused
        ScreenDump pwdScreen = makeDump("App", "com.example.app", "Sign in", btn("Password", true));
        check(VisionGroundingCore.screenshotRefusal(pwdScreen) != null, "password field blocks screenshot");

        // 4. Benign canvas/game screen allowed & triggers sparse vision hint
        ScreenDump canvas = makeDump("Snake", "com.example.game", "Snake");
        check(VisionGroundingCore.screenshotRefusal(canvas) == null, "benign canvas app allows screenshot");
        check(VisionGroundingCore.shouldHintVision(canvas), "empty/sparse canvas screen hints vision fallback");

        // 5. Rich text screen (3+ labeled controls) does NOT hint vision fallback
        ScreenDump rich = makeDump("Settings", "com.android.settings", "Battery",
                btn("Battery usage", false), btn("Battery Saver", false), btn("Charging optimization", false));
        check(VisionGroundingCore.screenshotRefusal(rich) == null, "Battery settings allows screenshot");
        check(!VisionGroundingCore.shouldHintVision(rich), "rich text screen stays on fast text path");

        // 6. Memory guard (Q8 vs F16)
        check(VisionGroundingCore.memoryRefusal(1800, true) != null, "1800 MB refused for Q8");
        check(VisionGroundingCore.memoryRefusal(2400, true) == null, "2400 MB allowed for Q8");
        check(VisionGroundingCore.memoryRefusal(2400, false) != null, "2400 MB refused for F16");
        check(VisionGroundingCore.memoryRefusal(3000, false) == null, "3000 MB allowed for F16");

        // 7. Coordinate parser (UI-TARS <|box_start|>(x,y)<|box_end|> -> clamped screen pixels)
        int[] pt1 = VisionGroundingCore.parsePoint("<|box_start|>(500,500)<|box_end|>", 1080, 2400);
        check(pt1 != null && pt1[0] == 540 && pt1[1] == 1200, "center (500,500) -> (540,1200)");
        int[] pt2 = VisionGroundingCore.parsePoint("<|box_start|>(1000,1000)<|box_end|>", 1080, 2400);
        check(pt2 != null && pt2[0] == 1079 && pt2[1] == 2399, "corner (1000,1000) clamped to (1079,2399)");
        check(VisionGroundingCore.parsePoint("ERROR:load_model", 1080, 2400) == null, "ERROR string returns null");
        check(VisionGroundingCore.parsePoint("(1200,500)", 1080, 2400) == null, "out-of-range >1000 returns null");
        check(VisionGroundingCore.parsePoint("no coords here", 1080, 2400) == null, "missing coords returns null");

        // 8. PhonePlan tap_visual checks
        Map<String, String> playArg = Collections.singletonMap("target", "orange Play button");
        PhonePlan okPlan = PhonePlan.plan("tap_visual", playArg, canvas);
        check(okPlan.kind == PhonePlan.Kind.DO, "benign tap_visual on canvas -> DO");

        PhonePlan blockedBank = PhonePlan.plan("tap_visual", playArg, bank);
        check(blockedBank.kind == PhonePlan.Kind.REFUSE, "tap_visual on bank app -> REFUSE");

        Map<String, String> buyArg = Collections.singletonMap("target", "Buy now button");
        PhonePlan confirmBuy = PhonePlan.plan("tap_visual", buyArg, canvas);
        check(confirmBuy.kind == PhonePlan.Kind.CONFIRM, "sensitive tap_visual target ('Buy') -> CONFIRM");

        PhonePlan missingArg = PhonePlan.plan("tap_visual", Collections.emptyMap(), canvas);
        check(missingArg.kind == PhonePlan.Kind.REFUSE, "tap_visual without target -> REFUSE");

        // 9. Post-inference safety gate: Stopped during inference -> REFUSE (no tap)
        VisionGroundingCore.TapCheck stoppedCheck = VisionGroundingCore.verifyPostInference(
                true, canvas, canvas, 540, 1200, "orange Play button");
        check(stoppedCheck.kind == VisionGroundingCore.TapCheck.Kind.REFUSE
                && "Stopped".equals(stoppedCheck.reason), "stopped during inference -> REFUSE Stopped");

        // 10. Post-inference safety gate: screen changed (different pkg or text) -> REFUSE (no tap)
        ScreenDump changedPkg = makeDump("OtherApp", "com.example.other", "Other");
        VisionGroundingCore.TapCheck pkgChanged = VisionGroundingCore.verifyPostInference(
                false, canvas, changedPkg, 540, 1200, "orange Play button");
        check(pkgChanged.kind == VisionGroundingCore.TapCheck.Kind.REFUSE
                && pkgChanged.reason.contains("screen changed"), "app changed -> REFUSE screen changed");

        ScreenDump changedText = makeDump("Snake", "com.example.game", "Game Over");
        VisionGroundingCore.TapCheck textChanged = VisionGroundingCore.verifyPostInference(
                false, canvas, changedText, 540, 1200, "orange Play button");
        check(textChanged.kind == VisionGroundingCore.TapCheck.Kind.REFUSE
                && textChanged.reason.contains("screen changed"), "screen text changed -> REFUSE screen changed");

        // 11. Post-inference safety gate: node labelled "Send" under (x, y) -> CONFIRM card shown
        ScreenNode sendBtn = new ScreenNode("android.widget.Button", "Send");
        sendBtn.clickable = true;
        sendBtn.bounds(500, 1100, 700, 1260);
        ScreenDump withSend = makeDump("Notes", "com.example.notes", "Draft", sendBtn);
        VisionGroundingCore.TapCheck sendHit = VisionGroundingCore.verifyPostInference(
                false, withSend, withSend, 600, 1180, "blue icon");
        check(sendHit.kind == VisionGroundingCore.TapCheck.Kind.CONFIRM && sendHit.hit != null,
                "node labelled 'Send' under (x,y) -> CONFIRM card");

        // 12. Post-inference safety gate: no node under (x,y) -> DO for benign target, REFUSE for action target
        VisionGroundingCore.TapCheck benignCanvas = VisionGroundingCore.verifyPostInference(
                false, canvas, canvas, 540, 1200, "orange Play button");
        check(benignCanvas.kind == VisionGroundingCore.TapCheck.Kind.DO, "no node + benign target -> DO");

        VisionGroundingCore.TapCheck actionNoNode = VisionGroundingCore.verifyPostInference(
                false, canvas, canvas, 540, 1200, "Delete button");
        check(actionNoNode.kind == VisionGroundingCore.TapCheck.Kind.REFUSE, "no node + action target -> REFUSE");

        System.out.println("VisionGroundingTest: ALL " + passed + " CHECKS PASSED");
    }
}
