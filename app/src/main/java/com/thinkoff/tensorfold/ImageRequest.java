package com.thinkoff.tensorfold;

/** Both processes parse and check the same input. A refused line is never saved in a chat. */
final class ImageRequest {
    final String line, description, language, refusal;

    private ImageRequest(String line, String description, String language, String refusal) {
        this.line = line;
        this.description = description;
        this.language = language;
        this.refusal = refusal;
    }

    static ImageRequest parse(String line) {
        ImagePrompt prompt = ImagePrompt.parse(line);
        if (prompt == null) return null;
        ImageSafety.Result result = ImageSafety.check(line);
        if (result.allowed()) result = ImageSafety.check(prompt.description);
        return result.allowed() ? new ImageRequest(line, prompt.description, prompt.language, null)
                : new ImageRequest(null, null, null, result.message);
    }

    boolean translate(String kind) {
        return "sd15".equals(kind) && !"en".equals(language);
    }

    /** The model's words are a new input. Stop if it answered with anything but a short translation. */
    static String checkTranslation(String text) {
        if (text == null || text.trim().isEmpty() || text.length() > ImagePrompt.MAX_LENGTH
                || text.contains("\n") || text.contains("<") || text.contains("\uFFFD")) {
            return "Please describe the picture in English for Stable Diffusion 1.5.";
        }
        ImageSafety.Result result = ImageSafety.check(text);
        return result.allowed() ? null : result.message;
    }
}
