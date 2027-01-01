package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ConnectReplyTest {
    private JSONObject message(String text) throws Exception {
        Thoughts.Frame frame = new Thoughts.Frame(text, true);
        return ConnectReply.message(frame, frame.answer, null);
    }

    @Test public void splitEveryBoundary() throws Exception {
        for (String text : new String[]{"<think>plan</think>done", "<think>plan", "literal <think>", "<th"}) {
            JSONObject expected = message(text);
            for (int i=0; i<=text.length(); i++) {
                ConnectReply stream = new ConnectReply();
                String thought="", answer="";
                for (String raw : new String[]{stream.delta(text.substring(0,i),false),
                        stream.delta(text,false),stream.delta(text,true)}) {
                    if (raw==null) continue;
                    JSONObject delta=new JSONObject(raw);
                    thought+=delta.optString("reasoning_content");
                    answer+=delta.optString("content");
                }
                assertEquals(expected.optString("reasoning_content"),thought);
                assertEquals(expected.getString("content"),answer);
            }
        }
    }
    @Test public void separateChannels() throws Exception {
        JSONObject normal=message("<think>plan</think>done");
        assertEquals("done",normal.getString("content"));
        assertEquals("plan",normal.getString("reasoning_content"));
        assertEquals("",message("<think>partial").getString("content"));
        JSONObject tool=ConnectReply.message(new Thoughts.Frame("<think>plan</think>raw", true), "raw",
                new JSONObject().put("content", JSONObject.NULL).put("tool_calls", new JSONArray("[{}]")));
        assertTrue(tool.isNull("content"));
        assertEquals(1,tool.getJSONArray("tool_calls").length());
        assertEquals("plan",tool.getString("reasoning_content"));
    }
}
