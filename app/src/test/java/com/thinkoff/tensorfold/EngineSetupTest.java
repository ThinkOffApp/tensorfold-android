package com.thinkoff.tensorfold;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class EngineSetupTest {
    @Test public void denseContextChoicesAndReplyCapsStayInSync() {
        assertEquals(0, EngineSetup.denseContextIndex(4096));
        assertEquals(1, EngineSetup.denseContextIndex(16384));
        assertEquals(2, EngineSetup.denseContextIndex(32768));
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
}
