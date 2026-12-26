package com.thinkoff.tensorfold;

import org.json.JSONArray;

/** Split cumulative engine output before exposing either channel to a client. */
final class ConnectReply {
    private int reasoningSent, contentSent;

    static String message(String text, JSONArray calls) {
        Thoughts.Frame frame = new Thoughts.Frame(text, true);
        String body = calls == null ? ConnectHttp.quote(frame.answer) : "null,\"tool_calls\":" + calls;
        return "{\"role\":\"assistant\",\"content\":" + body
                + (frame.thought.isEmpty() ? "" : ",\"reasoning_content\":" + ConnectHttp.quote(frame.thought)) + "}";
    }

    String delta(String text, boolean finished) {
        Thoughts.Frame frame = new Thoughts.Frame(text, finished);
        String reasoning = frame.thought.length() > reasoningSent
                ? "\"reasoning_content\":" + ConnectHttp.quote(frame.thought.substring(reasoningSent)) : "";
        String content = frame.answer.length() > contentSent
                ? "\"content\":" + ConnectHttp.quote(frame.answer.substring(contentSent)) : "";
        reasoningSent = Math.max(reasoningSent, frame.thought.length());
        contentSent = Math.max(contentSent, frame.answer.length());
        if (reasoning.isEmpty() && content.isEmpty()) return null;
        return "{" + reasoning + (reasoning.isEmpty() || content.isEmpty() ? "" : ",") + content + "}";
    }
}
