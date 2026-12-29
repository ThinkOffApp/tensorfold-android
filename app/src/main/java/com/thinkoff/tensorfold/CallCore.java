package com.thinkoff.tensorfold;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Call Margit" (23 Dec 2026): who is meant and which number, without the model. No Android classes, so the
 * tests run anywhere; the iPhone app has the same rules in CallCore.swift. The rule that matters most: a call starts
 * by itself only for the user's own words and one clear match. Anything less is a question.
 */
final class CallCore {
    private CallCore() {}

    static final String TOOL = "call_contact";
    static final String TOOL_LINE = "\ncall_contact: name (phones a person in the user's contacts; the user confirms)";

    /** What the user asked for: a name, or a number they said themselves. */
    static final class Ask {
        final String who;
        /** "mobile", "work", "home" or "". */
        final String kind;
        /** Digits and a leading plus, or null. */
        final String number;
        /** Finnish "soita Margitille": the name is inflected. */
        final boolean finnish;
        /** Clearly a person, so the app itself says when no contact fits; else the model gets the line. */
        final boolean certain;
        /** Said as an order. "Just call Margit?" and "ring bell" are not quite: with a match, the app asks first. */
        final boolean sure;
        /** Reads like a call and not like "ring theory": worth asking for the contacts. */
        final boolean likely;

        Ask(String who, String kind, String number, boolean finnish, boolean certain, boolean likely, boolean sure) {
            this.sure = sure;
            this.likely = certain || likely;
            this.who = who;
            this.kind = kind;
            this.number = number;
            this.finnish = finnish;
            this.certain = certain;
        }
    }

    /** One number of one person. */
    static final class Entry {
        /** The contact card: two people can have the same name. */
        final String id, name, nick, number, kind;
        /** The number the user marked as the default for this person. */
        final boolean preferred;

        Entry(String id, String name, String nick, String number, String kind, boolean preferred) {
            this.id = id;
            this.name = name == null ? "" : name.trim();
            this.nick = nick == null ? "" : nick.trim();
            this.number = number == null ? "" : number.trim();
            this.kind = kind == null ? "" : kind;
            this.preferred = preferred;
        }

        String label() {
            return name + (kind.isEmpty() ? "" : " (" + kind + ")");
        }
    }

    /** {@code call}: that number, at once. Else {@code ask}: the choices, or none at all. */
    static final class Found {
        final Entry call;
        final List<Entry> ask;

        Found(Entry call, List<Entry> ask) {
            this.call = call;
            this.ask = ask;
        }
    }

    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern LEAD = Pattern.compile("^(?:(?:hey|hi|please|ok|okay|now|and|then|just|qwen|can you|could you|would you|will you|"
            + "i want to|i want you to|i need to|i'd like to|let's|go ahead and)[\\s,]+)+", F);
    /** "Can you call Margit?" is an order with a question mark; "Just call Margit?" is not. */
    private static final Pattern ASKING = Pattern.compile("\\b(?:can|could|would|will) you\\b|^\\W*soita(?:tko|isitko)\\b", F);
    private static final Pattern TAIL = Pattern.compile("[\\s,]+(?:please|now|right now|for me|back|thanks|thank you|bitte|jetzt|kiitos|nyt|heti)$", F);
    private static final Pattern[] ORDERS = {
            Pattern.compile("^(?:make|place|start) a (?:phone )?call (?:to|with) (.+)$", F),
            Pattern.compile("^give (.+?) a (?:phone )?(?:call|ring)$", F),
            Pattern.compile("^get (.+?) on the phone$", F),
            Pattern.compile("^(?:call|phone|ring|dial)(?: up)? (.+)$", F),
            Pattern.compile("^rufe? (?:bitte )?(.+?)(?: bitte)? an$", F),
    };
    private static final Pattern FINNISH = Pattern.compile("^soita(?:tko|isitko)?(?: numeroon)? (.+)$", F);
    private static final Pattern KIND = Pattern.compile("(?:'s|\u2019s)?(?:\\s+(?:on|at|in)(?:\\s+(?:his|her|their|the|my))?)?\\s+(mobile|cell|cell phone|mobile phone|cellphone|work|office|home)"
            + "(?:\\s+(?:number|phone))?$", F);
    private static final Pattern DIGITS = Pattern.compile("^\\+?[0-9][0-9 ()./\\-]*$");
    /** First words that make it something else: "call me later", "call it a day", "call of duty", "ring a bell". */
    private static final Set<String> NOT_A_NAME = new HashSet<>(Arrays.asList("me", "it", "this", "that", "these", "those", "a", "an",
            "of", "off", "for", "him", "her", "them", "you", "us", "on", "out", "in", "into", "to", "everyone", "anyone", "someone",
            "somebody", "anybody", "nobody", "back", "again", "upon", "center", "centre", "waiting", "forwarding", "log", "logs", "history", "recording", "recorder", "tone", "sign", "sheet", "option", "options", "stack", "function", "method",
            "one", "mich", "ihn", "sie", "uns", "minulle", "mulle", "hanelle", "sille"));

    static Ask asked(String raw) {
        if (raw == null || raw.indexOf('\n') >= 0 || raw.length() > 90) return null;
        String t = raw.trim().replaceAll("[\\s.!?\u2026]+$", "").replaceAll("\\s+", " ");
        t = LEAD.matcher(t).replaceFirst("");
        for (Matcher m = TAIL.matcher(t); m.find(); m = TAIL.matcher(t)) t = t.substring(0, m.start());
        String who = null;
        boolean finnish = false;
        Matcher fi = FINNISH.matcher(t);
        if (fi.find()) {
            who = fi.group(1);
            finnish = true;
        }
        for (int i = 0; who == null && i < ORDERS.length; i++) {
            Matcher m = ORDERS[i].matcher(t);
            if (m.find()) who = m.group(1);
        }
        if (who == null) return null;
        who = who.trim();
        String digits = who.replaceFirst("(?i)^(?:the )?number ", "");
        if (DIGITS.matcher(digits).matches()) {
            String n = dialable(digits);
            int count = n.replace("+", "").length();
            return count >= 3 && count <= 15 ? new Ask("", "", n, false, true, true, true) : null;
        }
        String kind = "";
        Matcher k = KIND.matcher(who);
        if (k.find() && k.start() > 0) {
            kind = kindOf(k.group(1));
            who = who.substring(0, k.start()).trim();
        }
        who = who.replaceFirst("(?i)^(?:my|the)\\s+", "").trim();
        List<String> words = words(who);
        if (words.isEmpty() || words.size() > 4 || NOT_A_NAME.contains(words.get(0))) return null;
        boolean other = t.matches("(?i)(?:phone|ring|dial) .*") && !t.matches("(?i)(?:phone|ring|dial) up .*");
        boolean name = capitals(who), doubt = raw.trim().endsWith("?") && !ASKING.matcher(raw).find();
        return new Ask(who, kind, null, finnish, name && !other, !other && (name || words.size() <= 2), !other && !doubt);
    }

    /** Every word starts with a capital, as the speech recognizer writes a name it knows. */
    private static boolean capitals(String who) {
        String[] w = who.split("[\\s\\-]+");
        if (w.length > 3) return false;
        for (String s : w) if (s.isEmpty() || !Character.isUpperCase(s.codePointAt(0))) return false;
        return true;
    }

    static String kindOf(String word) {
        String w = word == null ? "" : word.toLowerCase(Locale.ROOT);
        if (w.contains("mobile") || w.contains("cell") || w.contains("iphone") || w.contains("main")) return "mobile";
        if (w.contains("work") || w.contains("office")) return "work";
        if (w.contains("home")) return "home";
        return "";
    }

    /** What the phone dials: digits, a leading plus, and a contact's own pauses and star codes. */
    static String dialable(String number) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < number.length(); i++) {
            char c = number.charAt(i);
            int d = Character.digit(c, 10);
            if (d >= 0) b.append((char) ('0' + d));
            else if (c == '+' && b.length() == 0 || c == '*' || c == '#' || (c == ',' || c == ';') && b.length() > 0) b.append(c);
        }
        return b.toString();
    }

    /** Short numbers (112, service numbers) and star codes are only shown in the phone app; the user presses call. */
    static boolean mayCallAtOnce(String dialable) {
        return dialable.matches("\\+?[0-9]{7,}(?:[,;][0-9,;]*)?");
    }

    /** A number the model names counts only when the user wrote it: a mail or a web page must not choose it. */
    static boolean userSaid(String number, String userText) {
        String n = number.replaceAll("[^0-9]", ""), u = userText == null ? "" : userText.replaceAll("[ ()./\\-]", "");
        return n.length() >= 3 && Pattern.compile("(?<![0-9])\\+?" + n + "(?![0-9])").matcher(u).find();
    }

    static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replace("\u00df", "ss").replace("\u00f8", "o").replace("\u0142", "l").replace("\u00e6", "ae").replace("\u0131", "i");
    }

    static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        for (String w : fold(s).replaceAll("['\u2019`]s(?=\\s|$)", "").replaceAll("['\u2019`]", "").split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) out.add(w);
        return out;
    }

    /**
     * The Finnish "to" form of a name: Margitille, Markukselle, Virtaselle, Matille (Matti), \u00e4idille (\u00e4iti), Kallelle.
     * Built from the contact's name and compared whole. Taking endings off what was said instead made "Kallelle" fit
     * Kal and "Matille" fit Matt (a reviewer's try, 23 Dec 2026).
     */
    static List<String> toForms(String n) {
        List<String> out = new ArrayList<>();
        if (n.length() < 2) return out;
        if (n.endsWith("nen")) out.add(n.substring(0, n.length() - 3) + "selle");
        else if (n.endsWith("s")) {
            out.add(n.substring(0, n.length() - 1) + "kselle");
            out.add(n + "ille");
        } else if ("aeiouy".indexOf(n.charAt(n.length() - 1)) < 0) out.add(n + "ille");
        else {
            out.add(n + "lle");
            if (n.endsWith("e")) out.add(n + "elle");   // Laine, Laineelle
            String end = n.substring(n.length() - 1), stem = n.substring(0, n.length() - 1);
            if (stem.endsWith("tt") || stem.endsWith("kk") || stem.endsWith("pp")) out.add(stem.substring(0, stem.length() - 1) + end + "lle");
            else if (stem.length() > 1 && stem.endsWith("t") && "aeiouy".indexOf(stem.charAt(stem.length() - 2)) >= 0)
                out.add(stem.substring(0, stem.length() - 1) + "d" + end + "lle");
        }
        return out;
    }

    private static boolean inflected(String said, String name, boolean close) {
        if (said.equals(name)) return true;
        for (String f : toForms(name)) if (f.equals(said) || close && near(said, f)) return true;
        return false;
    }

    private static boolean all(List<String> said, Entry e, boolean finnish, boolean close) {
        for (String own : new String[]{e.name, e.nick}) {
            List<String> left = words(own);
            boolean ok = !left.isEmpty();
            for (String w : said) {
                int at = -1;
                for (int i = 0; i < left.size() && at < 0; i++) {
                    String n = left.get(i);
                    if (n.equals(w) || finnish && inflected(w, n, close) || close && near(w, n)) at = i;
                }
                if (at < 0) {
                    ok = false;
                    break;
                }
                left.remove(at);
            }
            if (ok) return true;
        }
        return false;
    }

    /** One letter apart (two in a long name): "Marit" for Margit. Only ever a question. */
    private static boolean near(String a, String b) {
        int most = Math.min(a.length(), b.length()) >= 8 ? 2 : Math.min(a.length(), b.length()) >= 4 ? 1 : 0;
        if (Math.abs(a.length() - b.length()) > most) return false;
        int[] row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int diagonal = row[0];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int up = row[j];
                row[j] = Math.min(Math.min(row[j], row[j - 1]) + 1, diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                diagonal = up;
            }
        }
        return row[b.length()] <= most;
    }

    /** The same line written differently: +358 40 123 4567 and 040 1234567. */
    private static String line(String number) {
        String d = number.replaceAll("[,;].*$", "").replaceAll("[^0-9]", "");
        return d.length() > 9 ? d.substring(d.length() - 9) : d.replaceFirst("^0", "");
    }

    static Found find(Ask ask, List<Entry> contacts) {
        List<String> said = words(ask.who);
        if (said.isEmpty()) return new Found(null, new ArrayList<>());
        List<Entry> hits = hits(said, contacts, ask.finnish, false);
        boolean close = hits.isEmpty();
        if (close) hits = hits(said, contacts, ask.finnish, true);
        // A full name said in full means that person, not "Margit Laine-Korhonen" as well.
        if (!close && said.size() > 1) {
            List<Entry> exact = new ArrayList<>();
            Set<String> names = new HashSet<>();
            for (Entry e : hits) if (words(e.name).equals(said)) {
                exact.add(e);
                names.add(fold(e.name));
            }
            if (names.size() == 1) hits = exact;
        }
        // One line saved twice (phone and Google, or two cards of one person) is one choice.
        Map<String, Entry> lines = new LinkedHashMap<>();
        for (Entry e : hits) {
            String key = line(dialable(e.number));
            if (key.isEmpty()) continue;
            Entry old = lines.get(key);
            if (old == null || e.preferred && !old.preferred) lines.put(key, e);
        }
        List<Entry> left = new ArrayList<>(lines.values());
        if (left.isEmpty()) return new Found(null, left);
        Set<String> people = new HashSet<>();
        for (Entry e : left) people.add(e.id);
        if (!ask.kind.isEmpty()) {
            List<Entry> of = only(left, ask.kind);
            if (!of.isEmpty()) left = of;
            else if (people.size() == 1) return new Found(null, cut(left));   // no such number: show the ones there are
        }
        if (people.size() == 1) {
            if (left.size() > 1) {
                List<Entry> best = new ArrayList<>();
                for (Entry e : left) if (e.preferred) best.add(e);
                if (best.size() != 1) best = only(left, "mobile");
                if (best.size() == 1) left = best;
            }
            if (left.size() == 1 && !close && ask.sure) return new Found(left.get(0), new ArrayList<>());
        }
        return new Found(null, cut(left));
    }

    private static List<Entry> hits(List<String> said, List<Entry> contacts, boolean finnish, boolean close) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : contacts) if (all(said, e, finnish, close)) out.add(e);
        return out;
    }

    private static List<Entry> only(List<Entry> from, String kind) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : from) if (e.kind.equals(kind)) out.add(e);
        return out;
    }

    private static List<Entry> cut(List<Entry> l) {
        return l.size() > 8 ? new ArrayList<>(l.subList(0, 8)) : l;
    }

    /** The label, with the end of the number when another choice reads the same (one person's two mobiles). */
    static String label(Entry e, List<Entry> choices) {
        int same = 0;
        for (Entry o : choices) if (o.label().equals(e.label())) same++;
        String d = e.number.replaceAll("[^0-9]", "");
        return same < 2 || d.length() < 4 ? e.label() : e.label() + " ending " + d.substring(d.length() - 4);
    }

    /**
     * What the voice asks. It never ends in a name: the microphone opens right after it, and the tail of the app's own
     * question must not count as the answer ("... Matti Korhonen" would have phoned him).
     */
    static String spoken(List<Entry> choices) {
        return choices.size() == 1 ? question(choices) + " Shall I?" : question(choices) + " Say which.";
    }

    /** The card's question: "Call Margit Laine?" or "Which one: Margit Laine or Margit Korhonen?" */
    static String question(List<Entry> choices) {
        if (choices.size() == 1) return "Call " + label(choices.get(0), choices) + "?";
        StringBuilder b = new StringBuilder("Which one: ");
        int n = Math.min(choices.size(), 4);
        for (int i = 0; i < n; i++) b.append(i == 0 ? "" : i == n - 1 ? " or " : ", ").append(label(choices.get(i), choices));
        return b.append("?").toString();
    }

    /** The choice a spoken answer names ("Korhonen", "the mobile", "the second one"), or null when it is not one. */
    static Entry pick(List<Entry> choices, String heard) {
        Ask again = asked(heard);
        List<String> said = words(again != null && again.number == null ? again.who + " " + again.kind : heard);
        said.removeAll(Arrays.asList("the", "one", "number", "please", "call", "her", "his", "on", "at", "ending"));
        if (said.isEmpty()) return null;
        String[][] order = {{"first", "1"}, {"second", "2"}, {"third", "3"}, {"fourth", "4"}};
        if (said.size() == 1) for (int i = 0; i < order.length && i < choices.size(); i++)
            if (Arrays.asList(order[i]).contains(said.get(0))) return choices.get(i);
        Entry one = null;
        for (Entry e : choices) {
            List<String> own = words(e.name + " " + e.nick + " " + e.kind);
            boolean ok = true;
            String digits = e.number.replaceAll("[^0-9]", "");
            for (String w : said) ok &= own.contains(w) || w.matches("[0-9]{3,}") && digits.endsWith(w) || !kindOf(w).isEmpty() && kindOf(w).equals(e.kind);
            if (!ok) continue;
            if (one != null) return null;
            one = e;
        }
        return one;
    }

    private static final Pattern CALL_WORDS = Pattern.compile("(?<!\\p{L})(?:call|phone|ring|dial|soita|soitta|soitto|puhelu|anruf|ruf|telefon|appel|t[eé]l[eé]phon|llam|ligar|ligue|liga|chiam|bellen)\\p{L}*", F);
    /** The model's own wish to call: only when the user's line is about a call, or has the name. A mail or web page the
     *  model read must not make the app look somebody up. */
    static boolean userMeantCall(String who, String userText) {
        String u = userText == null ? "" : userText, w = who == null ? "" : who.trim();
        if (CALL_WORDS.matcher(u).find()) return true;
        for (String part : w.split("[^\\p{L}]+"))
            if (part.length() > 2 && Pattern.compile("(?<!\\p{L})" + Pattern.quote(part), F).matcher(u).find()) return true;
        return false;
    }

    // When a spoken conversation goes on after a call it started.
    /** The call needs a moment to begin. Android even puts the chat in front again for 0.2 s before the call screen
     *  comes (emulator, 26 Dec 2026), so being back in the chat says nothing before a call was seen. */
    static final long CALL_SCREEN_MS = 8_000;
    /** Back in the chat long after the call: the microphone does not open by itself any more. */
    static final long CALL_RETURN_MS = 30 * 60_000;
    enum AfterCall { WAIT, LISTEN, OFF }
    /** {@code freeMs}: since the line was last seen busy, or since the order when no call was seen yet. */
    static AfterCall afterCall(long freeMs, boolean callSeen, boolean lineBusy) {
        if (lineBusy || !callSeen && freeMs < CALL_SCREEN_MS) return AfterCall.WAIT;
        return freeMs > CALL_RETURN_MS ? AfterCall.OFF : AfterCall.LISTEN;
    }
}
