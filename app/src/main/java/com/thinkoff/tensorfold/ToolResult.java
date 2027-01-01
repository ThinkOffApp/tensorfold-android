package com.thinkoff.tensorfold;

import org.json.JSONObject;

/** Preserve structured MCP replies atomically. A partial string can change the
 * meaning of an operation or discard the server's continuation cursor. */
final class ToolResult {
    private ToolResult() {}

    static String transport(String body) {
        return body.length() <= 100_000 ? body : oversized(body);
    }

    static String forModel(String body, int promptBudget) {
        return ChatContext.tokens(body) <= promptBudget / 3 ? body : oversized(body);
    }

    private static String oversized(String body) {
        String message = "Result too large. Request fewer rows or a smaller range. "
                + "Do not repeat a state-changing action.";
        return "{\"ok\":false,\"truncated\":true,\"characters\":" + body.length()
                + ",\"error\":{\"code\":\"RESULT_TOO_LARGE\",\"message\":" + JSONObject.quote(message) + "}}";
    }

    static boolean oversizedResult(String result) {
        if (!result.contains("RESULT_TOO_LARGE")) return false;
        try {
            JSONObject error = new JSONObject(result).optJSONObject("error");
            return error != null && "RESULT_TOO_LARGE".equals(error.optString("code"));
        } catch (org.json.JSONException plainText) {
            return false;
        }
    }
}
