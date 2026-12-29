package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure voice-recognition language selection & on-device support classification.
 * Kept free of Android runtime calls so it can be unit-tested on the host JVM.
 */
final class VoiceLanguage {
    static final String PREF = "voice_language";
    static final String SYSTEM = "system";
    static final String ENGLISH = "en-US";
    static final String FINNISH = "fi-FI";

    enum Support {
        UNKNOWN,
        INSTALLED,
        DOWNLOADABLE,
        UNSUPPORTED
    }

    private VoiceLanguage() {}

    static String normalize(String stored) {
        if (ENGLISH.equals(stored)) return ENGLISH;
        if (FINNISH.equals(stored)) return FINNISH;
        return SYSTEM;
    }

    /** If Finnish was saved earlier on a device where it is no longer supported, fall back safely to system. */
    static String effectiveChoice(String stored, Support finnishSupport) {
        String norm = normalize(stored);
        if (FINNISH.equals(norm) && finnishSupport == Support.UNSUPPORTED) {
            return SYSTEM;
        }
        return norm;
    }

    /** BCP-47 language tag passed to RecognizerIntent.EXTRA_LANGUAGE. */
    static String resolveTag(String choice, Locale deviceLocale) {
        String norm = normalize(choice);
        if (ENGLISH.equals(norm)) return ENGLISH;
        if (FINNISH.equals(norm)) return FINNISH;
        Locale loc = (deviceLocale != null) ? deviceLocale : Locale.US;
        String tag = loc.toLanguageTag();
        return (tag == null || tag.isEmpty() || "und".equals(tag)) ? ENGLISH : tag;
    }

    /** ISO-639 language code ("en", "fi", ...) used to prefer a matching offline TTS voice. */
    static String resolveIsoLanguage(String choice, Locale deviceLocale) {
        String norm = normalize(choice);
        if (ENGLISH.equals(norm)) return "en";
        if (FINNISH.equals(norm)) return "fi";
        Locale loc = (deviceLocale != null) ? deviceLocale : Locale.US;
        String lang = loc.getLanguage();
        return (lang == null || lang.isEmpty()) ? "en" : lang.toLowerCase(Locale.ROOT);
    }

    /** True if any BCP-47 tag in {@code tags} matches {@code isoLang} (e.g. "fi", "fi-FI", "fi_FI"). */
    static boolean listHasLanguage(List<String> tags, String isoLang) {
        if (tags == null || isoLang == null || isoLang.isEmpty()) return false;
        String target = isoLang.toLowerCase(Locale.ROOT);
        for (String raw : tags) {
            if (raw == null) continue;
            String t = raw.trim().toLowerCase(Locale.ROOT);
            if (t.equals(target) || t.startsWith(target + "-") || t.startsWith(target + "_")) {
                return true;
            }
        }
        return false;
    }

    /** Classify on-device support from RecognitionSupport language lists. */
    static Support classify(List<String> installed, List<String> pending, List<String> supported, String isoLang) {
        if (listHasLanguage(installed, isoLang)) return Support.INSTALLED;
        if (listHasLanguage(pending, isoLang) || listHasLanguage(supported, isoLang)) return Support.DOWNLOADABLE;
        return Support.UNSUPPORTED;
    }

    /** Offered choices in Settings: always Phone's language and English; Suomi only where confirmed supported. */
    static List<String> offeredChoices(Support finnishSupport) {
        List<String> out = new ArrayList<>(3);
        out.add(SYSTEM);
        out.add(ENGLISH);
        if (finnishSupport == Support.INSTALLED || finnishSupport == Support.DOWNLOADABLE) {
            out.add(FINNISH);
        }
        return out;
    }

    private static final java.util.Set<String> FI = new java.util.HashSet<>(java.util.Arrays.asList(
            "ja", "ei", "ett\u00E4", "mutta", "niin", "kun", "joka", "ovat", "oli", "olen", "olet", "my\u00F6s", "nyt", "kiitos", "hei",
            "moi", "tai", "jos", "vain", "kuin", "kanssa", "sitten", "viel\u00E4", "miss\u00E4", "mit\u00E4", "min\u00E4", "sin\u00E4", "tulen", "menen"));
    private static final java.util.Set<String> EN = new java.util.HashSet<>(java.util.Arrays.asList(
            "the", "and", "is", "are", "of", "to", "in", "it", "you", "for", "that", "with", "this", "not", "have", "was", "will",
            "what", "be", "can", "your", "my", "from", "now", "at", "i", "we", "do", "but", "if"));

    /** "fi" or "en" when a message is clearly one of them, else null: a room mixes languages, and an English message
     *  read by a Finnish voice (or the other way round) cannot be understood. */
    static String of(String text) {
        int fi = 0, en = 0;
        for (String w : (text == null ? "" : text).toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
            if (FI.contains(w)) fi++;
            else if (EN.contains(w)) en++;
            else if (w.indexOf('\u00E4') >= 0 || w.indexOf('\u00F6') >= 0) fi++;
        }
        return fi > en ? "fi" : en > fi ? "en" : null;
    }

    static String label(String choice, Support finnishSupport) {
        String norm = normalize(choice);
        if (ENGLISH.equals(norm)) return "English";
        if (FINNISH.equals(norm)) {
            return (finnishSupport == Support.DOWNLOADABLE) ? "Suomi (downloads pack)" : "Suomi";
        }
        return "Phone's language";
    }
}
