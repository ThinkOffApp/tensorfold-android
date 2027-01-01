package com.thinkoff.tensorfold;

import java.util.List;
import java.util.function.UnaryOperator;

/** Which system instruction a chat gets: the user's own text, or the default for the model in use. */
final class SystemText {
    private SystemText() {}

    /**
     * saved: what Settings stored, or null. label: the model in use. labels: every model's. standard: a model's default.
     * Settings store the default as text too, so a saved default of any model counts as "no text of one's own".
     */
    static String resolve(String saved, String label, List<String> labels, UnaryOperator<String> standard) {
        return resolve(saved, label, labels, standard, standard);
    }

    /** Recognizes both built-in defaults so switching chat/coder mode does not turn the old default into custom text. */
    static String resolve(String saved, String label, List<String> labels, UnaryOperator<String> standard,
            UnaryOperator<String> alternateStandard) {
        if (saved == null) return standard.apply(label);
        for (String l : labels) {
            if (saved.equals(standard.apply(l)) || saved.equals(alternateStandard.apply(l))
                    || saved.equals("You are " + l + ", a coding assistant. Complete the requested work; "
                        + "use available tools when useful. Report changes and verification clearly."))
                return standard.apply(label);
        }
        // A text saved while another model was in use (older versions wrote the default out) names that model.
        for (String l : labels) {
            String start = "You are " + l + " ";
            if (saved.startsWith(start)) return "You are " + label + " " + saved.substring(start.length());
        }
        return saved;
    }

    /** Personal answers and model-list prose belong to Chat. Coder uses the operator's template. */
    static String compose(String body, boolean coder, String personal, String instructions) {
        if (coder) return body;
        String text = body;
        if (personal != null && !personal.isEmpty()) text = join(text, personal);
        return instructions.isEmpty() ? text : join(text, instructions);
    }

    private static String join(String first, String second) {
        return first.isEmpty() ? second : first + " " + second;
    }

    /**
     * Older chats saved the assembled system message. Only remove the exact generated prefix
     * for the current template and model. Preserve custom text, tool instructions and approvals.
     */
    static String resumeCoder(String saved, String body, String personal, String instructions) {
        if (instructions.isEmpty()) return saved;
        String old = compose(body, false, personal, instructions);
        if (saved.equals(old)) return body;
        if (!saved.startsWith(old + "\n")) return saved;
        return body + saved.substring(old.length());
    }

    /** Shared by the built-in local template and Connect. Never include local preferences in API requests. */
    static String coderInstruction(String model, boolean tools) {
        String base = "You are " + model + ", a coding assistant. Complete the requested work. "
                + "Before returning code, briefly check your implementation against the supplied examples "
                + "and one edge case. Check syntax, imports, function calls and loop termination. "
                + "Correct any mistakes before answering. Follow the requested output format. "
                + "Report changes and verification clearly.";
        return tools ? base + " Use available tools when useful." : base;
    }

    static String defaultInstruction(String model, String device, boolean coder) {
        if (coder) return coderInstruction(model, false);
        return "You are " + model + " running fully offline on " + device
                + " on its own GPU with the TensorFold engine. No internet and no cloud are used. Keep replies to one or two short sentences.";
    }
}
