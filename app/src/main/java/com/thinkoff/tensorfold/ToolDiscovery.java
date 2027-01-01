package com.thinkoff.tensorfold;

import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Model-facing view of a discovery result. The MCP API itself always returns complete schemas. */
final class ToolDiscovery {
    private ToolDiscovery() {}

    // Leave space for the question, the other tool results and the native function declarations.
    static int resultBudget(int promptBudget) {
        return promptBudget / (McpToolChain.CODER_LIMIT + 2);
    }

    static String forModel(String result, int promptBudget) throws JSONException {
        return forModel(result, promptBudget, "search_tools");
    }

    static String forModel(String result, int promptBudget, String searchName) throws JSONException {
        int budget = resultBudget(promptBudget);
        if (ChatContext.tokens(result) <= budget) return result;
        JSONObject parsed = new JSONObject(result);
        JSONArray matches = parsed.getJSONArray("tools");
        JSONArray names = new JSONArray();
        JSONObject index = new JSONObject().put("matched", matches.length()).put("names", names)
                .put("details", "Pick one full name from names. Pass it to " + searchName + " as name. Omit description.");
        if (parsed.optBoolean("incomplete")) {
            index.put("incomplete", true);
            index.put("errors", parsed.optJSONObject("errors"));
        }
        int used = ChatContext.tokens(index.toString());
        for (int i = 0; i < matches.length(); i++) {
            String name = matches.getJSONObject(i).getString("full_name");
            used += ChatContext.tokens(JSONObject.quote(name) + ",");
            if (used > budget) break;
            names.put(name);
        }
        return index.toString();
    }

    static String searchResult(JSONArray tools, JSONObject filters) throws JSONException {
        return searchResult(tools, filters, "search_tools");
    }

    static String searchResult(JSONArray tools, JSONObject filters, String searchName) throws JSONException {
        JSONObject result = new JSONObject().put("tools", tools);
        if (tools.length() == 0 && !filters.optString("description").trim().isEmpty()
                && !filters.optString("name").trim().isEmpty()) {
            result.put("hint", "No tool matched both filters. Retry " + searchName + " with just name. Omit description.");
        } else if (tools.length() == 0) {
            result.put("hint", "No matches. Try a partial name like *read* or a description like *weather*.");
        }
        return result.toString();
    }

    interface Functions {
        JSONObject declared(String fullName) throws Exception;
    }

    /** Only names select functions. Resolve their definitions from the current, allowed catalog. */
    static void activate(JSONArray functions, String result, int budget, Functions catalog) throws Exception {
        JSONArray matches = new JSONObject(result).optJSONArray("tools");
        if (matches == null) return;
        Set<String> active = new HashSet<>();
        for (int i = 0; i < functions.length(); i++)
            active.add(functions.getJSONObject(i).getJSONObject("function").getString("name"));
        int used = ChatContext.tokens(functions.toString());
        for (int i = 0; i < matches.length(); i++) {
            String name = matches.getJSONObject(i).getString("full_name");
            if (!active.add(name)) continue;
            JSONObject fn = catalog.declared(name);
            if (fn == null) continue;
            int cost = ChatContext.tokens(fn.toString() + ",");
            if (used + cost > budget) continue;
            functions.put(fn);
            used += cost;
        }
    }
}
