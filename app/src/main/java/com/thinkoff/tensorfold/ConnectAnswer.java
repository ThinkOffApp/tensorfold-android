package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What Connect answers to one request: one reply of the model, or two in tool_mode "select" (choose the function, then
 * fill in its parameters). No Android and no sockets in here, see ConnectAnswerTest.
 */
final class ConnectAnswer {
    /** Waits for its turn, writes one reply and gives the engine back. Null: it did not get a turn. */
    interface Engine { Reply write(JSONArray messages, int limit); }

    static final class Reply {
        final String text;
        final int tokens;
        /** It was stopped from outside: half a reply. */
        final boolean cut;
        /** It was stopped after a finished call: whole, also when that was the last token it might write. */
        final boolean whole;

        Reply(String text, int tokens, boolean cut) { this(text, tokens, cut, false); }

        Reply(String text, int tokens, boolean cut, boolean whole) {
            this.text = text;
            this.tokens = tokens;
            this.cut = cut;
            this.whole = whole;
        }
    }

    /** 200, or 503 and 500 with {@link #error}. */
    int status = 200;
    String error;
    String content = "", finish = "stop";
    /** The assistant message (or its delta) with the call; content is unused then. */
    JSONObject call;
    /** Select mode: no function fits. */
    boolean skipped;
    /** Of both replies. */
    int tokens;

    private ConnectAnswer fail(int status, String error) {
        this.status = status;
        this.error = error;
        return this;
    }

    /** {@code messages}: the request's own, for the second reply; {@code sent}: them with the functions, as prepared. */
    static ConnectAnswer of(ConnectTools tools, JSONArray messages, JSONArray sent, int budget, int maxTokens, boolean stream,
                            Engine engine) throws JSONException {
        ConnectAnswer a = new ConnectAnswer();
        int limit = tools.select ? Math.min(ConnectTools.SELECT_TOKENS, maxTokens) : maxTokens;
        Reply reply = engine.write(sent, limit);
        if (reply == null) return a.fail(503, "The model is answering another question and the queue is full. Try again in a moment.");
        if (reply.cut && reply.tokens < limit) return a.interrupted();
        a.tokens = reply.tokens;
        if (tools.select) {
            // Half a name may be another function's name: a reply that was cut chooses only with a call it had begun.
            boolean full = reply.tokens >= limit;
            if (full && limit == maxTokens) {
                a.finish = "length";
                return a;
            }
            String name = full ? tools.cutChoice(reply.text) : tools.choice(reply.text);
            if (name == null) return a.fail(500, "The model did not choose one function.");
            if (name.equals(ConnectTools.SKIP) && !tools.has(name)) {
                a.skipped = true;
                return a;
            }
            if (!tools.hasParameters(name)) {
                a.call = ConnectTools.plainCall(name, stream);
                a.finish = "tool_calls";
                return a;
            }
            // The values may already stand beside the name.
            if (!full) a.call = tools.lineCall(reply.text, stream);
            if (a.call != null) {
                a.finish = "tool_calls";
                return a;
            }
            tools = tools.only(name);
            limit = maxTokens - a.tokens;
            reply = engine.write(tools.prepare(messages, budget), limit);
            if (reply == null) return a.fail(503, "The model chose a function, but got no turn to write its values. Try again in a moment.");
            if (reply.cut && reply.tokens < limit) return a.interrupted();
            a.tokens += reply.tokens;
        }
        a.content = reply.text;
        if (reply.tokens >= limit && !reply.whole) a.finish = "length";
        if (!tools.enabled()) return a;
        // A length stop is recoverable even for required calls. Never dispatch a partial
        // block or expose it as text in either the JSON response or the buffered SSE delta.
        if (a.finish.equals("length")) {
            a.content = tools.truncatedContent(reply.text);
            return a;
        }
        a.call = tools.parse(reply.text, stream);
        if (a.call != null) a.finish = "tool_calls";
        // Plain prose with no tool markup in call mode returns 200 stop (JSON and SSE); broken/ambiguous markup and select-mode fill stay 500.
        else if (tools.fill || tools.hasMarkup(reply.text))
            return a.fail(500, "The model did not produce a valid single function call.");
        return a;
    }

    // Stop, or the app was closed: half an answer is not called finished.
    private ConnectAnswer interrupted() { return fail(503, "The answer was interrupted on the phone. Try again."); }
}
