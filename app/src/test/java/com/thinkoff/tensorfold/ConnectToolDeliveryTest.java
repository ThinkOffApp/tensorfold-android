package com.thinkoff.tensorfold;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ConnectToolDeliveryTest {
    @Test public void protocolFailureHasActionableMessage() {
        assertEquals("Tool request failed: missing required field 'path'.",
                ConnectServer.toolFailureMessage(new IllegalArgumentException("missing required field 'path'.")));
        assertTrue(ConnectServer.toolFailureMessage(new IllegalStateException("engine detail"))
                .contains("the model did not run"));
    }

    @Test public void preStreamFailureRemainsJson() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new ConnectHttp.StreamReply(out).fail("Tool request failed: invalid arguments.");
        String wire = out.toString(StandardCharsets.UTF_8);
        assertTrue(wire.startsWith("HTTP/1.1 503"));
        assertTrue(wire.contains("Tool request failed: invalid arguments."));
        assertFalse(wire.contains("data: [DONE]"));
    }

    @Test public void streamedFailureIsOneErrorEventAndDone() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ConnectHttp.StreamReply reply = new ConnectHttp.StreamReply(out);
        reply.start();
        reply.fail("Tool request failed: invalid arguments.\"\nnext");
        String wire = out.toString(StandardCharsets.UTF_8);
        assertTrue(wire.startsWith("HTTP/1.1 200"));
        assertTrue(wire.contains("data: {\"error\":{\"message\":\"Tool request failed: invalid arguments.\\\"\\nnext\",\"type\":\"server_error\"}}"));
        assertTrue(wire.endsWith("data: [DONE]\n\n"));
        assertEquals(2, wire.split("data: ", -1).length - 1); // error event and terminal [DONE]
    }
}
