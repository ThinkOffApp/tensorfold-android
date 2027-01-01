package com.thinkoff.tensorfold;

import android.app.Activity;

/** Plain-text template document: user text surrounds a clearly marked, regenerated prompt block. */
final class PromptDocument {
    private static final String BEGIN_PREFIX = "# BEGIN LOCALFRONTIER-GENERATED PROMPT";
    private static final String END = "# END LOCALFRONTIER-GENERATED PROMPT";

    private PromptDocument() {}

    static String targetLabel(Activity activity) {
        return ModelSpec.current(activity).label + " · " + (EngineSetup.coderMode(activity) ? "Coder" : "Chat");
    }

    /** Renders the actual system message with comments that make the replaceable section editable by any text editor. */
    static String forEditor(String userText, String effectivePrompt, String model, String mode) {
        String body = userText == null ? "" : userText.trim();
        String prompt = effectivePrompt == null ? "" : effectivePrompt;
        String generated = prompt.startsWith(body) ? prompt.substring(body.length()) : prompt;
        String target = model + " · " + mode;
        String begin = BEGIN_PREFIX + " for " + target
                + " — refreshed for the selected model and Chat/Coder mode";
        return body + (body.isEmpty() ? "" : "\n\n") + begin + "\n" + generated.trim() + "\n" + END;
    }

    /** Removes only the generated block. Text before and after it remains user-owned template text. */
    static String userText(String document) {
        String text = document == null ? "" : document;
        // Only a single, complete pair of marker lines is safe to remove. A quoted
        // marker or a second pasted template must not consume the text between them.
        java.util.regex.Matcher start = java.util.regex.Pattern.compile(
                "(?m)^" + BEGIN_PREFIX + "(?: for [^\r\n]*)?$").matcher(text);
        java.util.regex.Matcher finish = java.util.regex.Pattern.compile(
                "(?m)^" + END + "$").matcher(text);
        if (!start.find() || !finish.find() || finish.start() <= start.end()) return text.trim();
        int begin = start.start();
        int end = finish.start();
        if (start.find() || finish.find()) return text.trim();
        String before = text.substring(0, begin).trim();
        String after = text.substring(end + END.length()).trim();
        if (before.isEmpty()) return after;
        if (after.isEmpty()) return before;
        return before + "\n\n" + after;
    }

    /** Rebuilds the generated block after a model, mode, or live tool catalog change. */
    static String rebuild(String document, String effectivePrompt, String model, String mode) {
        return forEditor(userText(document), effectivePrompt, model, mode);
    }
}
