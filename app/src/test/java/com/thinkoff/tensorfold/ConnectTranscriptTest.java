package com.thinkoff.tensorfold;

import static org.junit.Assert.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

public class ConnectTranscriptTest {
    @After public void clear() { ConnectTranscript.clear(); }

    @Test public void showsRequestAndReturnedToolCallWithoutUnrelatedMetadata() throws Exception {
        JSONObject body = new JSONObject().put("metadata", "private").put("reasoning_effort","low")
                .put("messages", new JSONArray().put(new JSONObject().put("role","system").put("content","test prompt"))
                        .put(new JSONObject().put("role","tool").put("tool_call_id","call_1").put("content","test result")));
        ConnectTranscript entry = ConnectTranscript.begin(body);
        entry.finish(new JSONObject().put("tool_calls",new JSONArray().put("read_file")).toString(), "tool_calls");
        assertTrue(entry.request.contains("system\ntest prompt"));
        assertTrue(entry.request.contains("test result"));
        assertTrue(entry.request.contains("call_1"));
        assertFalse(entry.request.contains("private"));
        assertTrue(entry.response.contains("read_file"));
    }

    @Test public void boundedAndClearingDoesNotReviveLateReplies() throws Exception {
        ConnectTranscript first = ConnectTranscript.begin(new JSONObject());
        for (int i = 0; i < 4; i++) ConnectTranscript.begin(new JSONObject().put("model","m"+i));
        assertNull(ConnectTranscript.get(4));
        assertEquals("m3", ConnectTranscript.get(0).request);
        assertEquals("m0", ConnectTranscript.get(3).request);
        ConnectTranscript.clear();
        first.finish("{}", "stop");
        assertNull(ConnectTranscript.get(0));
    }
}
