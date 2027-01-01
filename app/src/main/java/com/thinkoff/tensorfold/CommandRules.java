package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** In-memory grants for a single open chat. No patterns are interpreted by a shell.
 * A pattern matches the entire simple command, one word per position. Additional
 * parameters (including cwd) must be identical to the reviewed call. */
final class CommandRules {
    private final List<Rule> rules = new ArrayList<>();
    private boolean warned;

    static boolean commandTool(String name, String args) {
        for (String part : name.toLowerCase(Locale.ROOT).split("[^a-z]+"))
            if (part.equals("exec") || part.equals("execute") || part.equals("run") ||
                    part.equals("shell") || part.equals("command") || part.equals("bash")) return true;
        try {
            JSONObject obj = new JSONObject(args);
            return obj.has("command") || obj.has("cmd") || obj.has("argv") || obj.has("script");
        } catch (JSONException invalid) { return false; }
    }

    static final class Request {
        final String provider, tool, cwd;
        final CodingWorkspace workspace;
        private String command, parameters;

        Request(String provider, String tool, String args, CodingWorkspace workspace) {
            this.workspace = workspace;
            this.provider = workspace == null ? provider : CodingWorkspace.PROVIDER;
            this.tool = tool;
            cwd = workspace == null ? "" : workspace.cwd();
            try {
                JSONObject obj = new JSONObject(args);
                String key = obj.has("command") ? "command" : obj.has("cmd") ? "cmd" : "argv";
                Object value = obj.remove(key);
                // Do not generalize requests that introduce input, code or environment.
                for (java.util.Iterator<String> it = obj.keys(); it.hasNext();) {
                    String field = it.next();
                    if (!field.equals("cwd") && !field.equals("timeout") && !field.equals("max_output_size")
                            && !field.equals("description")) return;
                }
                boolean array = value instanceof JSONArray;
                String text;
                if (array) {
                    JSONArray argv = (JSONArray)value;
                    StringBuilder words = new StringBuilder();
                    for (int i = 0; i < argv.length(); i++) {
                        if (!(argv.get(i) instanceof String) || !word(argv.getString(i))) return;
                        if (i != 0) words.append(' ');
                        words.append(argv.getString(i));
                    }
                    text = words.toString();
                } else if (value instanceof String) text = (String)value;
                else return;
                if (text.isEmpty() || text.length() > 1024 || text.startsWith(" ") || text.endsWith(" ")) return;
                for (String token : text.split(" +")) if (!word(token)) return;
                command = text;
                parameters = key + (array ? "[]" : "") + obj.toString();
            } catch (JSONException invalid) { command = null; }
        }

        private static boolean word(String token) {
            return token.matches("[a-zA-Z0-9_./:@+-]+");
        }

        String suggestion() { return command == null ? "" : command; }

        boolean matches(String pattern) {
            if (pattern.isEmpty()) return true;
            if (command == null || pattern.length() > 1024 || pattern.endsWith(" ")) return false;
            String[] words = command.split(" +"), parts = pattern.split(" +");
            if (words.length != parts.length || !words[0].equals(parts[0])) return false;
            for (int i = 1; i < parts.length; i++) {
                String part = parts[i], word = words[i];
                if (part.equals(word)) continue;
                int star = part.indexOf('*');
                if (star < 0 || star != part.lastIndexOf('*') || word.startsWith("-")
                        || word.length() < part.length() - 1 || !word.startsWith(part.substring(0, star))
                        || !word.endsWith(part.substring(star + 1))) return false;
                String variable = word.substring(star, word.length() - (part.length() - star - 1));
                if (variable.contains("/") || variable.equals("..") || variable.equals(".")) return false;
            }
            return true;
        }
    }

    private static final class Rule {
        final Request request;
        final String pattern;
        Rule(Request request, String pattern) { this.request = request; this.pattern = pattern; }
        boolean allows(Request next) {
            return request.workspace == next.workspace && request.provider.equals(next.provider)
                    && request.tool.equals(next.tool) && (pattern.isEmpty() ||
                    (request.cwd.equals(next.cwd) && Objects.equals(request.parameters, next.parameters)
                            && next.matches(pattern)));
        }
    }

    boolean allows(Request request) {
        for (Rule rule : rules) if (rule.allows(request)) return true;
        return false;
    }

    boolean needsWarning(String pattern) { return pattern.isEmpty() && !warned; }

    void grant(Request request, String pattern, boolean confirmed) {
        if (needsWarning(pattern) && !confirmed || !request.matches(pattern))
            throw new IllegalArgumentException("Review the command rule");
        if (pattern.isEmpty()) warned = true;
        rules.add(new Rule(request, pattern));
    }

    void clear() { rules.clear(); warned = false; }
    void clearProject() { rules.removeIf(rule -> rule.request.workspace != null); }
    void revoke(int index) { rules.remove(index); }

    String[] labels() {
        String[] labels = new String[rules.size()];
        for (int i = 0; i < labels.length; i++) {
            Rule rule = rules.get(i);
            Request r = rule.request;
            labels[i] = ToolApproval.shownServer(r.provider).text + " · " + ToolApproval.shownTool(r.tool).text
                    + "\n" + (rule.pattern.isEmpty() ? "Any command" : rule.pattern + (r.cwd.isEmpty() ? "" : "\n" + r.cwd));
        }
        return labels;
    }
}
