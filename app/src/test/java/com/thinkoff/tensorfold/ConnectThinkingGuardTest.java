package com.thinkoff.tensorfold;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ConnectThinkingGuardTest {
    @Test public void thoughtLimitStopsAndKeepsSequenceForDiagnostics() {
        ChatOptions options = new ChatOptions();
        options.thinkingLimit = 4;
        ConnectThinkingGuard guard = new ConnectThinkingGuard(options);
        assertFalse(guard.observe("<think>still working", 3));
        assertTrue(guard.observe("<think>still working", 4));
        assertTrue(guard.cut);
        assertTrue(guard.limit);
        assertTrue(guard.stats.contains("4 thought tokens"));
        assertEquals("still working", guard.excerpt);
    }

    @Test public void closedThoughtDoesNotTriggerTheOpenThoughtLimit() {
        ChatOptions options = new ChatOptions();
        options.thinkingLimit = 2;
        ConnectThinkingGuard guard = new ConnectThinkingGuard(options);
        assertFalse(guard.observe("<think>done</think>answer", 20));
        assertFalse(guard.cut);
    }

    @Test public void repeatedThoughtStopsAndRecordsTheExactRepeatedTail() {
        ChatOptions options = new ChatOptions();
        options.guard = ChatOptions.Guard.STANDARD;
        ConnectThinkingGuard guard = new ConnectThinkingGuard(options);
        String repeated = "I repeat the same thought. ";
        String full = "<think>" + repeated + repeated + repeated;
        assertTrue(guard.observe(full, 73));
        assertTrue(guard.cut);
        assertTrue(guard.stats.contains("Thought loop stopped"));
        assertTrue(guard.excerpt.startsWith(repeated));
    }
}
