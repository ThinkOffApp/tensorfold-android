package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class VoiceLanguageTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        // normalize
        check(VoiceLanguage.SYSTEM.equals(VoiceLanguage.normalize(null)), "null -> system");
        check(VoiceLanguage.SYSTEM.equals(VoiceLanguage.normalize("")), "empty -> system");
        check(VoiceLanguage.SYSTEM.equals(VoiceLanguage.normalize("sv-SE")), "unknown -> system");
        check(VoiceLanguage.ENGLISH.equals(VoiceLanguage.normalize("en-US")), "en-US");
        check(VoiceLanguage.FINNISH.equals(VoiceLanguage.normalize("fi-FI")), "fi-FI");

        // resolveTag & resolveIsoLanguage
        Locale fiLocale = Locale.forLanguageTag("fi-FI");
        Locale enLocale = Locale.US;
        check("en-US".equals(VoiceLanguage.resolveTag(VoiceLanguage.SYSTEM, enLocale)), "system en-US");
        check("fi-FI".equals(VoiceLanguage.resolveTag(VoiceLanguage.SYSTEM, fiLocale)), "system fi-FI");
        check("en-US".equals(VoiceLanguage.resolveTag(VoiceLanguage.ENGLISH, fiLocale)), "explicit en overrides fi");
        check("fi-FI".equals(VoiceLanguage.resolveTag(VoiceLanguage.FINNISH, enLocale)), "explicit fi overrides en");
        check("fi".equals(VoiceLanguage.resolveIsoLanguage(VoiceLanguage.FINNISH, enLocale)), "iso fi");
        check("en".equals(VoiceLanguage.resolveIsoLanguage(VoiceLanguage.ENGLISH, fiLocale)), "iso en");
        check("de".equals(VoiceLanguage.resolveIsoLanguage(VoiceLanguage.SYSTEM, Locale.GERMANY)), "iso de");

        // listHasLanguage
        check(VoiceLanguage.listHasLanguage(Arrays.asList("en-US", "fi-FI"), "fi"), "fi-FI matches fi");
        check(VoiceLanguage.listHasLanguage(Arrays.asList("FI_FI"), "fi"), "FI_FI case-insensitive");
        check(VoiceLanguage.listHasLanguage(Collections.singletonList("fi"), "fi"), "bare fi matches");
        check(!VoiceLanguage.listHasLanguage(Arrays.asList("en-US", "fil-PH", "fr-FR"), "fi"), "fil-PH must NOT match fi");
        check(!VoiceLanguage.listHasLanguage(null, "fi"), "null list");

        // classify
        check(VoiceLanguage.classify(Arrays.asList("en-US", "fi-FI"), null, null, "fi") == VoiceLanguage.Support.INSTALLED,
                "installed -> INSTALLED");
        check(VoiceLanguage.classify(Collections.singletonList("en-US"), Collections.singletonList("fi-FI"), null, "fi") == VoiceLanguage.Support.DOWNLOADABLE,
                "pending -> DOWNLOADABLE");
        check(VoiceLanguage.classify(Collections.singletonList("en-US"), null, Arrays.asList("de-DE", "fi-FI"), "fi") == VoiceLanguage.Support.DOWNLOADABLE,
                "supported -> DOWNLOADABLE");
        check(VoiceLanguage.classify(Collections.singletonList("en-US"), Collections.emptyList(), Arrays.asList("de-DE", "fil-PH"), "fi") == VoiceLanguage.Support.UNSUPPORTED,
                "missing -> UNSUPPORTED");

        // offeredChoices & effectiveChoice
        List<String> unknownFi = VoiceLanguage.offeredChoices(VoiceLanguage.Support.UNKNOWN);
        check(unknownFi.size() == 2 && !unknownFi.contains(VoiceLanguage.FINNISH), "Suomi omitted while UNKNOWN");

        List<String> noFi = VoiceLanguage.offeredChoices(VoiceLanguage.Support.UNSUPPORTED);
        check(noFi.size() == 2 && !noFi.contains(VoiceLanguage.FINNISH), "Suomi omitted when UNSUPPORTED");

        List<String> withFi = VoiceLanguage.offeredChoices(VoiceLanguage.Support.INSTALLED);
        check(withFi.size() == 3 && withFi.contains(VoiceLanguage.FINNISH), "Suomi offered when INSTALLED");

        List<String> dlFi = VoiceLanguage.offeredChoices(VoiceLanguage.Support.DOWNLOADABLE);
        check(dlFi.size() == 3 && dlFi.contains(VoiceLanguage.FINNISH), "Suomi offered when DOWNLOADABLE");
        check("Suomi (downloads pack)".equals(VoiceLanguage.label(VoiceLanguage.FINNISH, VoiceLanguage.Support.DOWNLOADABLE)),
                "download label");
        check("Suomi".equals(VoiceLanguage.label(VoiceLanguage.FINNISH, VoiceLanguage.Support.INSTALLED)),
                "installed label");

        check(VoiceLanguage.FINNISH.equals(VoiceLanguage.effectiveChoice(VoiceLanguage.FINNISH, VoiceLanguage.Support.UNKNOWN)),
                "saved fi preserved while UNKNOWN");
        check(VoiceLanguage.SYSTEM.equals(VoiceLanguage.effectiveChoice(VoiceLanguage.FINNISH, VoiceLanguage.Support.UNSUPPORTED)),
                "saved fi falls back to system if unsupported");
        check(VoiceLanguage.FINNISH.equals(VoiceLanguage.effectiveChoice(VoiceLanguage.FINNISH, VoiceLanguage.Support.INSTALLED)),
                "saved fi kept when installed");

        check("en".equals(VoiceLanguage.of("HelperBot says: The milk is in the car.")), "English message");
        check("fi".equals(VoiceLanguage.of("Anna says: Maito on jo autossa, tulen kohta kotiin ja sy\u00F6d\u00E4\u00E4n sitten")), "Finnish message");
        check("fi".equals(VoiceLanguage.of("Anna says: Hei, miss\u00E4 olet?")), "short Finnish message");
        check("en".equals(VoiceLanguage.of("Give me the keys on Monday")), "words both languages share");
        check(VoiceLanguage.of("Anna sent a picture.") == null && VoiceLanguage.of("") == null && VoiceLanguage.of(null) == null, "unclear");

        System.out.println("VoiceLanguageTest: OK");
    }
}
