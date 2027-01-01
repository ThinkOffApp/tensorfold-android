package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.widget.TextView;

/** Per-role font, size, color and style for chat text. Zero or unset fields keep the built-in default. */
final class ChatFonts {
    enum Role {
        ASSISTANT("Assistant replies", "Main answer text in the chat", 0xFFD2D0DC, 15.5f, Family.DEFAULT, false, false, false),
        USER("Your messages", "Text in your message bubbles", 0xFFFFFFFF, 15.5f, Family.DEFAULT, false, false, false),
        THINKING("Thinking trace", "Collapsed strip and expanded reasoning", 0xFFC4B6D9, 14f, Family.DEFAULT, false, true, false),
        TOOL("Tool calls", "Arguments and results in tool rows", 0xFF9EC8FF, 14f, Family.MONOSPACE, false, false, false),
        CODE("Code in replies", "Fenced and inline code in assistant answers", 0xFFECECEC, 13f, Family.MONOSPACE, false, false, false);

        final String title, help;
        final int defaultColor;
        final float defaultSizeSp;
        final Family defaultFamily;
        final boolean defaultBold, defaultItalic, defaultUnderline;

        Role(String title, String help, int defaultColor, float defaultSizeSp, Family defaultFamily,
                boolean defaultBold, boolean defaultItalic, boolean defaultUnderline) {
            this.title = title;
            this.help = help;
            this.defaultColor = defaultColor;
            this.defaultSizeSp = defaultSizeSp;
            this.defaultFamily = defaultFamily;
            this.defaultBold = defaultBold;
            this.defaultItalic = defaultItalic;
            this.defaultUnderline = defaultUnderline;
        }
    }

    enum Family { DEFAULT, SANS, SERIF, MONOSPACE }

    private static final int USE_DEFAULT_COLOR = 0;
    private static final float USE_DEFAULT_SIZE = 0f;
    private static final int USE_DEFAULT_FAMILY = -1;

    static final int[] COLOR_CHOICES = {
            USE_DEFAULT_COLOR,
            0xFFFFFFFF,
            0xFFD2D0DC,
            0xFF9894A8,
            0xFFC4B6D9,
            0xFFE6B8FF,
            0xFF9EC8FF,
            0xFF80EFA4,
            0xFFFFB3E6,
            0xFFFF69B4,
    };
    static final String[] COLOR_LABELS = {
            "Default", "White", "Soft gray", "Muted", "Lavender", "Light purple", "Sky blue", "Green", "Pink", "Hot pink",
    };
    static final float[] SIZE_CHOICES = { USE_DEFAULT_SIZE, 12f, 13f, 14f, 15.5f, 16f, 17f, 18f };
    static final String[] SIZE_LABELS = { "Default", "12", "13", "14", "15.5", "16", "17", "18" };
    static final String[] FAMILY_LABELS = { "Default", "Sans", "Serif", "Monospace" };

    static final class Look {
        final int color;
        final float sizeSp;
        final Family family;
        final boolean bold, italic, underline;

        Look(int color, float sizeSp, Family family, boolean bold, boolean italic, boolean underline) {
            this.color = color;
            this.sizeSp = sizeSp;
            this.family = family;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
        }
    }

    static Look read(Context context, Role role) {
        SharedPreferences p = EngineSetup.prefs(context);
        String key = role.name().toLowerCase(java.util.Locale.ROOT);
        int color = p.getInt("font_" + key + "_color", USE_DEFAULT_COLOR);
        float size = p.getFloat("font_" + key + "_size_sp", USE_DEFAULT_SIZE);
        int family = p.getInt("font_" + key + "_family", USE_DEFAULT_FAMILY);
        boolean bold = p.contains("font_" + key + "_bold") ? p.getBoolean("font_" + key + "_bold", false) : role.defaultBold;
        boolean italic = p.contains("font_" + key + "_italic") ? p.getBoolean("font_" + key + "_italic", false) : role.defaultItalic;
        boolean underline = p.contains("font_" + key + "_underline")
                ? p.getBoolean("font_" + key + "_underline", false) : role.defaultUnderline;
        return new Look(
                color == USE_DEFAULT_COLOR ? role.defaultColor : color,
                size == USE_DEFAULT_SIZE ? role.defaultSizeSp : size,
                family < 0 || family >= Family.values().length ? role.defaultFamily : Family.values()[family],
                bold, italic, underline);
    }

    static void save(Context context, Role role, int colorChoice, int sizeIndex, int familyIndex,
            boolean bold, boolean italic, boolean underline) {
        String key = role.name().toLowerCase(java.util.Locale.ROOT);
        EngineSetup.prefs(context).edit()
                .putInt("font_" + key + "_color", COLOR_CHOICES[colorChoice])
                .putFloat("font_" + key + "_size_sp", SIZE_CHOICES[sizeIndex])
                .putInt("font_" + key + "_family", familyIndex <= 0 ? USE_DEFAULT_FAMILY : familyIndex - 1)
                .putBoolean("font_" + key + "_bold", bold)
                .putBoolean("font_" + key + "_italic", italic)
                .putBoolean("font_" + key + "_underline", underline)
                .apply();
    }

    static void reset(Context context, Role role) {
        String key = role.name().toLowerCase(java.util.Locale.ROOT);
        EngineSetup.prefs(context).edit()
                .remove("font_" + key + "_color")
                .remove("font_" + key + "_size_sp")
                .remove("font_" + key + "_family")
                .remove("font_" + key + "_bold")
                .remove("font_" + key + "_italic")
                .remove("font_" + key + "_underline")
                .apply();
    }

    static String summary(Context context, Role role) {
        Look look = read(context, role);
        String size = Math.abs(look.sizeSp - Math.round(look.sizeSp)) < 0.01f
                ? Integer.toString(Math.round(look.sizeSp)) : String.format(java.util.Locale.US, "%.1f", look.sizeSp);
        StringBuilder s = new StringBuilder(size).append("sp");
        if (look.family != Family.DEFAULT && look.family != role.defaultFamily)
            s.append(" · ").append(FAMILY_LABELS[look.family.ordinal() + 1]);
        if (look.bold) s.append(" · Bold");
        if (look.italic) s.append(" · Italic");
        if (look.underline) s.append(" · Underline");
        return s.toString();
    }

    static void apply(TextView view, Context context, Role role) {
        Look look = read(context, role);
        view.setTextColor(look.color);
        view.setTextSize(look.sizeSp);
        view.setTypeface(typefaceFor(look.family), styleFlags(look));
    }

    static int syntaxJsonKey(Context context) { return 0xFFE040FB; }
    static int syntaxJsonLiteral(Context context) { return 0xFF80D8FF; }
    static int syntaxJsonString(Context context) { return 0xFFB2FF59; }
    static int syntaxJsonNumber(Context context) { return 0xFFFF9800; }
    static int syntaxJsonLBrace(Context context) { return 0xFFFFD740; }
    static int syntaxJsonRBrace(Context context) { return 0xFFFFB300; }
    static int syntaxJsonLBracket(Context context) { return 0xFF4DD0E1; }
    static int syntaxJsonRBracket(Context context) { return 0xFF00ACC1; }
    static int syntaxJsonColon(Context context) { return 0xFFFF80AB; }
    static int syntaxJsonComma(Context context) { return 0xFF9894A8; }

    static void applyRoleSpan(SpannableStringBuilder text, Context context, Role role) {
        applyRoleSpan(text, context, role, 0, text.length());
    }

    static void applyRoleSpan(SpannableStringBuilder text, Context context, Role role, int start, int end) {
        if (start >= end) return;
        Look look = read(context, role);
        int flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE;
        text.setSpan(new ForegroundColorSpan(look.color), start, end, flags);
        int style = styleFlags(look);
        if (style != Typeface.NORMAL) text.setSpan(new StyleSpan(style), start, end, flags);
        if (look.underline) text.setSpan(new UnderlineSpan(), start, end, flags);
        if (look.family != Family.DEFAULT) {
            String face = familyName(look.family);
            if (face != null) text.setSpan(new TypefaceSpan(face), start, end, flags);
        }
        if (look.sizeSp != role.defaultSizeSp) {
            float scale = look.sizeSp / role.defaultSizeSp;
            if (Math.abs(scale - 1f) > 0.02f) text.setSpan(new RelativeSizeSpan(scale), start, end, flags);
        }
    }

    static Look look(Context context, Role role) { return read(context, role); }

    private static int styleFlags(Look look) {
        if (look.bold && look.italic) return Typeface.BOLD_ITALIC;
        if (look.bold) return Typeface.BOLD;
        if (look.italic) return Typeface.ITALIC;
        return Typeface.NORMAL;
    }

    private static Typeface typefaceFor(Family family) {
        switch (family) {
            case SANS: return Typeface.SANS_SERIF;
            case SERIF: return Typeface.SERIF;
            case MONOSPACE: return Typeface.MONOSPACE;
            default: return Typeface.DEFAULT;
        }
    }

    private static String familyName(Family family) {
        switch (family) {
            case SANS: return "sans-serif";
            case SERIF: return "serif";
            case MONOSPACE: return "monospace";
            default: return null;
        }
    }

    static int colorChoiceIndex(int stored) {
        for (int i = 0; i < COLOR_CHOICES.length; i++) if (COLOR_CHOICES[i] == stored) return i;
        return 0;
    }

    static int sizeChoiceIndex(float stored) {
        for (int i = 0; i < SIZE_CHOICES.length; i++) if (SIZE_CHOICES[i] == stored) return i;
        return 0;
    }

    static int familyChoiceIndex(int stored) {
        if (stored < 0) return 0;
        return Math.min(Family.values().length, stored + 1);
    }

    static String sample(Role role) {
        switch (role) {
            case USER: return "Hello from me";
            case THINKING: return "The user wants a short summary…";
            case TOOL: return "read_file · done";
            case CODE: return "const answer = 42;";
            default: return "Assistant reply with **bold** and `code`.";
        }
    }
}