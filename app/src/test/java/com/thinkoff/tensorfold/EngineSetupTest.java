package com.thinkoff.tensorfold;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public final class EngineSetupTest {
    @Test public void serverWindowRespectsRamAndNeverReplacesCoderLimits() {
        int[] allowed = EngineSetup.allowedConnectContexts(12000, true);
        ChatOptions o = new ChatOptions();
        o.applyServerWindow(16384, allowed);
        assertEquals(4096, o.context);
        o.applyServerWindow(8192, allowed);
        assertEquals(8192 - 768 - 64, o.promptBudget(o.replyLimit()));
        o.coder = true;
        o.context = 65536;
        o.applyServerWindow(4096, allowed);
        assertEquals(65536, o.context);
    }

    @Test public void switchingBackRestoresDraftLimitsWithoutChangingSharedOptions() {
        ChatOptions active = new ChatOptions(), other = new ChatOptions();
        active.coder = true;
        active.context = 32768;
        active.input = 16384;
        active.reply = 4096;
        active.calls = 7;
        active.swapLimits(other);
        assertEquals(false, active.coder);
        assertEquals(4096, active.context);
        active.reply = 768;
        active.swapLimits(other);
        assertEquals(true, active.coder);
        assertEquals(32768, active.context);
        assertEquals(16384, active.input);
        assertEquals(4096, active.reply);
        assertEquals(7, active.calls);
        assertEquals(768, other.reply);
    }

    @Test public void coderAutoBudgetsFitLongToolTurns() {
        ChatOptions coder = new ChatOptions();
        coder.coder = true;
        assertEquals(65536, ChatOptions.defaultContext(true));
        assertEquals(4096, ChatOptions.defaultContext(false));
        assertEquals(16384, ChatOptions.contexts(true)[0]);
        for (int context : ChatOptions.contexts(true)) {
            coder.context = context;
            assertEquals(context / 4, coder.replyLimit());
            assertEquals(context * 3 / 4 - 256, coder.promptBudget(coder.replyLimit()));
        }
        coder.context = 65536;
        coder.input = 60 * 1024;
        assertEquals(48896, coder.promptBudget(coder.replyLimit()));
        assertEquals(61184, coder.promptBudget(4096));
    }

    @Test public void denseContextChoicesAndReplyCapsStayInSync() {
        assertEquals(0, EngineSetup.denseContextIndex(4096));
        assertEquals(0, EngineSetup.denseContextIndex(16384));
        assertEquals(0, EngineSetup.denseContextIndex(32768));
        assertEquals(0, EngineSetup.denseContextIndex(12345));

        assertEquals(1024, EngineSetup.replyLimitFor(true, 4096, 16384));
        assertEquals(4096, EngineSetup.replyLimitFor(true, 16384, 16384));
        assertEquals(8192, EngineSetup.replyLimitFor(true, 32768, 16384));
        assertEquals(16384, EngineSetup.replyLimitFor(false, 65536, 16384));
    }

    @Test public void promptBudgetTracksDenseContextAndReplyReservation() {
        assertEquals(2816, EngineSetup.promptBudgetFor(4096, 1024, 1024));
        assertEquals(12032, EngineSetup.promptBudgetFor(16384, 4096, 4096));
        assertEquals(24320, EngineSetup.promptBudgetFor(32768, 8192, 8192));
        assertEquals(48896, EngineSetup.promptBudgetFor(65536, 16384, 16384));
    }

    @Test public void chatDefaultsMatchTheOldSessionReplyAndPromptCap() {
        ChatOptions chat = new ChatOptions();
        assertEquals(4096, chat.context);
        assertEquals(768, chat.replyLimit());
        assertEquals(1728, chat.promptBudget(chat.replyLimit()));
        assertEquals(12, chat.calls);
        ChatOptions coder = new ChatOptions();
        coder.coder = true;
        coder.context = ChatOptions.CODER_CONTEXT;
        assertEquals(65536, coder.context);
        assertEquals(16384, coder.replyLimit());
        assertEquals(12, coder.calls);
    }

    @Test public void validationFollowsRuntimeRatherThanInstallTime() {
        String nativeId = "a".repeat(64), driver = "vendor GPU, OpenGL ES 3.2 v01";
        String key = EngineSetup.validationKey(nativeId, "fw", driver, "qwen4", true, true, 0, "first");
        assertEquals(key, EngineSetup.validationKey(nativeId, "fw", driver, "qwen4", true, true, 0, "next"));
        assertNotEquals(key, EngineSetup.overrideFor(key));
        assertNotEquals(key, EngineSetup.validationKey("b".repeat(64), "fw", driver, "qwen4", true, true, 0, "first"));
        assertNotEquals(key, EngineSetup.validationKey(nativeId, "fw2", driver, "qwen4", true, true, 0, "first"));
        assertNotEquals(key, EngineSetup.validationKey(nativeId, "fw", driver+"2", "qwen4", true, true, 0, "first"));
        assertNotEquals(key, EngineSetup.validationKey(nativeId, "fw", driver, "qwen4-listed", true, true, 0, "first"));
        assertNotEquals(key, EngineSetup.validationKey(nativeId, "fw", driver, "qwen4", false, false, 0, "first"));
        assertNotEquals(key, EngineSetup.validationKey(nativeId, "fw", driver, "qwen4", true, false, 0, "first"));
        assertNotEquals(key, EngineSetup.validationKey(nativeId, "fw", driver, "qwen4", true, true, 1, "first"));
    }

    @Test public void unknownFingerprintCannotTransferBetweenProcesses() {
        for (String[] fields : new String[][]{
                {"", "fw", "GPU, OpenGL ES 3.2"}, {"a".repeat(64), "unknown", "GPU, OpenGL ES 3.2"},
                {"a".repeat(64), "fw", "no GL context"}, {"a".repeat(64), "fw", "null, OpenGL ES 3.2"}}) {
            assertNotEquals(EngineSetup.validationKey(fields[0], fields[1], fields[2], "m", true, false, 1, "first"),
                    EngineSetup.validationKey(fields[0], fields[1], fields[2], "m", true, false, 1, "next"));
        }
    }
}
