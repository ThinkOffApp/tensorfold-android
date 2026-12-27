package com.thinkoff.tensorfold;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChatCheckpointTest {
    @Test public void interveningGenerationOrWrongRevisionCannotBeExported() {
        ChatCheckpoint a = new ChatCheckpoint("a","stock","v1",null);
        assertTrue(a.owns(a,"a","stock","v1"));
        assertFalse(a.owns(null,"a","stock","v1"));
        assertFalse(a.owns(new ChatCheckpoint("a","stock","v1",null),"a","stock","v1"));
        assertFalse(a.owns(a,"b","stock","v1"));
        assertFalse(a.owns(a,"a","listed","v1"));
        assertFalse(a.owns(a,"a","stock","v2"));
    }
}
