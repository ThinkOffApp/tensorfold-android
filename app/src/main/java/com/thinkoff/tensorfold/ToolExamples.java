package com.thinkoff.tensorfold;

import org.json.*;

/** Handwritten argument examples. Never invoke a tool to generate documentation. */
final class ToolExamples {
    static JSONArray local(String name) throws JSONException {
        switch (name) {
            case "get_current_time": return new JSONArray().put(new JSONObject("{\"timezone\":\"UTC\"}"));
            case "app_build_info": return new JSONArray().put(new JSONObject("{}"));
            case "read_engine_stderr": return new JSONArray().put(new JSONObject("{\"max_bytes\":256}"));
            case "list_tool_providers": return new JSONArray().put(new JSONObject("{\"name\":\"*termux*|adbmcp|a??\"}"));
            case "list_tools": return new JSONArray().put(new JSONObject("{\"name\":\"adbmcp\"}"));
            case "search_tools": return new JSONArray().put(new JSONObject("{\"name\":\"*read*\"}"));
            case "register_tool_provider": return new JSONArray().put(new JSONObject("{\"name\":\"demo\",\"url\":\"https://example.org/mcp\"}"));
            case "update_tool_provider": return new JSONArray().put(new JSONObject("{\"name\":\"demo\",\"new_name\":\"sample\"}"));
            case "enable_tool_provider": return new JSONArray().put(new JSONObject("{\"name\":\"demo\"}"));
            case "disable_tool_provider": return new JSONArray().put(new JSONObject("{\"name\":\"demo\"}"));
            case "unregister_tool_provider": return new JSONArray().put(new JSONObject("{\"name\":\"demo\"}"));
            case "get_info": return new JSONArray().put(new JSONObject("{}"));
            case "file_glob_search": return new JSONArray().put(new JSONObject("{\"query\":\"main\"}"));
            case "grep_search": return new JSONArray().put(new JSONObject("{\"pattern\":\"TODO\"}"));
            case "set_working_directory": return new JSONArray().put(new JSONObject("{\"path\":\"src\"}"));
            case "get_file_info": return new JSONArray().put(new JSONObject("{\"path\":\"README.md\"}"));
            case "read_file": return new JSONArray().put(new JSONObject("{\"path\":\"README.md\"}"));
            case "read_multiple_files": return new JSONArray().put(new JSONObject("{\"paths\":[\"README.md\"]}"));
            case "write_file": return new JSONArray().put(new JSONObject("{\"path\":\"example.txt\",\"content\":\"hello\",\"create_only\":true}"));
            case "edit_file": return new JSONArray().put(new JSONObject("{\"path\":\"example.txt\",\"edits\":[{\"old_text\":\"hello\",\"new_text\":\"hi\"}],\"dry_run\":true}"));
            case "create_directory": return new JSONArray().put(new JSONObject("{\"path\":\"demo\"}"));
            case "directory_tree": return new JSONArray().put(new JSONObject("{\"path\":\".\"}"));
            case "exec_shell_command": return new JSONArray().put(new JSONObject("{\"command\":\"pwd\"}"));
            case "append_file": return new JSONArray().put(new JSONObject("{\"path\":\"example.txt\",\"content\":\"!\"}"));
            case "copy_file": return new JSONArray().put(new JSONObject("{\"source\":\"a\",\"destination\":\"b\"}"));
            case "move_file": return new JSONArray().put(new JSONObject("{\"source\":\"a\",\"destination\":\"b\"}"));
            case "apply_patch": return new JSONArray().put(new JSONObject("{\"patch\":\"--- a/example.txt\\n+++ b/example.txt\\n@@ -1 +1 @@\\n-hello\\n+hi\\n\",\"dry_run\":true}"));
            default: return new JSONArray();
        }
    }

    static JSONObject describe(JSONObject row, JSONObject schema, boolean examples) throws JSONException {
        JSONObject copy = new JSONObject(schema.toString());
        Object samples = copy.remove("examples");
        row.put("input_schema",copy);
        if (examples) row.put("examples", samples instanceof JSONArray ? samples : new JSONArray());
        return row;
    }
}
