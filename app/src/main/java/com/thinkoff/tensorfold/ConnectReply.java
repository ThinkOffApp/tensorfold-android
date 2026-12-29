package com.thinkoff.tensorfold;

import org.json.JSONObject;
import org.json.JSONException;

/** Split cumulative engine output before exposing either channel to a client. */
final class ConnectReply {
    private int reasoningSent, contentSent;
    private boolean roleSent;

    static JSONObject message(Thoughts.Frame frame, String visible, JSONObject call) throws JSONException {
        JSONObject result = call == null ? new JSONObject().put("role", "assistant").put("content", visible) : call;
        if (!frame.thought.isEmpty()) result.put("reasoning_content", frame.thought);
        return result;
    }

    String delta(String text, boolean finished) {
        Thoughts.Frame frame = new Thoughts.Frame(text, finished);
        String reasoning = frame.thought.length() > reasoningSent
                ? "\"reasoning_content\":" + ConnectHttp.quote(frame.thought.substring(reasoningSent)) : "";
        String content = frame.answer.length() > contentSent
                ? "\"content\":" + ConnectHttp.quote(frame.answer.substring(contentSent)) : "";
        reasoningSent = Math.max(reasoningSent, frame.thought.length());
        contentSent = Math.max(contentSent, frame.answer.length());
        boolean empty = reasoning.isEmpty() && content.isEmpty();
        if (empty && (!finished || roleSent)) return null;
        String role = roleSent ? "" : "\"role\":\"assistant\"" + (empty ? "" : ",");
        roleSent = true;
        return "{" + role + reasoning + (reasoning.isEmpty() || content.isEmpty() ? "" : ",") + content + "}";
    }
}
