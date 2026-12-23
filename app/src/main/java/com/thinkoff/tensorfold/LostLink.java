package com.thinkoff.tensorfold;

/** Whether an engine run failed because the link to the AI chip or the GPU was cut before it wrote anything. Plain Java. */
final class LostLink {
    private boolean wrote;
    private String name = "";

    /** True when this piece is the engine naming such a failure as its first words; it is then not shown. */
    boolean holds(byte[] text) {
        if (!wrote && name.isEmpty() && text != null && text.length < 32) {
            String s = new String(text, java.nio.charset.StandardCharsets.UTF_8);
            if (s.equals("HmxGemmFailed") || s.equals("VkSubmitFailed") || s.equals("VkBeginFailed")) {
                name = s;
                return true;
            }
        }
        if (text != null && text.length > 0) wrote = true;
        return false;
    }

    boolean again() { return !wrote && !name.isEmpty(); }

    String name() { return name; }
}
