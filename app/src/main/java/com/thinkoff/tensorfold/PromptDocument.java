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
        return body + (body.isEmpty() ? "" : "\n\n") + begin + "\n" + generated.stripLeading() + "\n" + END;
    }

    /** Removes only the generated block. Text before and after it remains user-owned template text. */
    static String userText(String document) {
        String text = document == null ? "" : document;
        int begin = text.indexOf(BEGIN_PREFIX);
        if (begin < 0) return text.trim();
        int lineEnd = text.indexOf('\n', begin);
        int end = text.indexOf(END, lineEnd < 0 ? begin : lineEnd + 1);
        if (lineEnd < 0 || end < 0) return text.trim();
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
