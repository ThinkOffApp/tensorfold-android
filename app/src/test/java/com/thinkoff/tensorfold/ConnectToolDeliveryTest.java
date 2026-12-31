package com.thinkoff.tensorfold;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ConnectToolDeliveryTest {
    @Test public void acceptsMiniCpmFunctionAndParameterTags() throws Exception {
        org.json.JSONObject fn = new org.json.JSONObject("{\"name\":\"lookup\",\"parameters\":{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}},\"required\":[\"city\"]}}");
        ConnectTools tools = new ConnectTools(new org.json.JSONObject().put("tools", new org.json.JSONArray()
                .put(new org.json.JSONObject().put("type", "function").put("function", fn))));
        org.json.JSONObject calls = tools.parseCalls("<function name=\"lookup\"><param name=\"city\">Paris</param></function>", false);
        assertNotNull(calls);
        org.json.JSONObject call = calls.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function");
        assertEquals("Paris", new org.json.JSONObject(call.getString("arguments")).getString("city"));
    }
    @Test public void templateResponsePreservesMultipleToolCalls() throws Exception {
        org.json.JSONObject schema = new org.json.JSONObject("{\"type\":\"object\",\"properties\":{}}");
        org.json.JSONArray definitions = new org.json.JSONArray();
        for (String name : new String[]{"first", "second"})
            definitions.put(new org.json.JSONObject().put("type", "function").put("function",
                    new org.json.JSONObject().put("name", name).put("parameters", schema)));
        ConnectTools tools = new ConnectTools(new org.json.JSONObject().put("tools", definitions)
                .put("parallel_tool_calls", true));
        org.json.JSONArray messages = new org.json.JSONArray().put(new org.json.JSONObject()
                .put("role", "user").put("content", "Use both tools"));
        String reply = "<tool_call>\n<function=first>\n</function>\n</tool_call>\n"
                + "<tool_call>\n<function=second>\n</function>\n</tool_call>";
        ConnectAnswer result = ConnectAnswer.of(tools, messages, messages, 2048, 100, false,
                (sent, limit) -> new ConnectAnswer.Reply(reply, 20, false));
        assertEquals(200, result.status);
        assertEquals("tool_calls", result.finish);
        assertEquals(2, result.call.getJSONArray("tool_calls").length());
    }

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

    @Test public void thermalRefusalExplainsRetryBeforeAndAfterStreaming() throws Exception {
        ByteArrayOutputStream before = new ByteArrayOutputStream();
        new ConnectHttp.StreamReply(before).failThermal();
        String wire = before.toString(StandardCharsets.UTF_8);
        assertTrue(wire.startsWith("HTTP/1.1 503"));
        assertTrue(wire.contains("Retry-After: 60\r\n"));
        assertTrue(wire.contains("\"code\":\"thermal_throttle\""));
        assertTrue(wire.contains("phone is too hot"));

        ByteArrayOutputStream after = new ByteArrayOutputStream();
        ConnectHttp.StreamReply stream = new ConnectHttp.StreamReply(after);
        stream.start();
        stream.failThermal();
        wire = after.toString(StandardCharsets.UTF_8);
        assertTrue(wire.startsWith("HTTP/1.1 200"));
        assertTrue(wire.contains("\"code\":\"thermal_throttle\""));
        assertTrue(wire.endsWith("data: [DONE]\n\n"));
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
