package com.thinkoff.tensorfold;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Qwen4 with the tools wrote its thoughts in front of the answer, as plain text: "The user just said "hello" - a
 * simple greeting. No tool needed, just a friendly response." and the voice read them out (a tester on the S26,
 * 19 Dec 2026). This finds such an opening and leaves it out of what is shown and spoken.
 *
 * It works on a reply still being written and only ever grows: while the opening may still be thoughts nothing is
 * given, and once a sentence is plainly the answer everything from it on is given. A reply that does not open like
 * thoughts is given whole, and so is one that only talks about a user ("The user is authenticated with a password."):
 * some sentence of the opening must plainly be about the message or the reply.
 */
final class Musing {
    /** "Okay, " and the like in front of a thought. */
    private static final String LEAD = "(?:ok(?:ay)?|alright|so|hmm+|well)[,.]?\\s+";
    private static final String OPENS = "(?:the\\s+user|user|the\\s+person)(?:'s|\\s+(?:just|has|had|is|was|wants|wanted|asked|asks|said|says|"
            + "greet\\w*|sent|wrote|writes|typed|request\\w*(?!\\s+(?:are|were|is|was|can|go|changes)\\b)|seems|might|would|needs|mentioned|is\\s+asking))\\b";
    /** How thoughts open: someone is talked about, not talked to. */
    private static final Pattern OPENER = Pattern.compile("(?i)^\\s*(?:" + LEAD + ")?" + OPENS);
    /** "Okay, the user wants ...": nobody begins an answer like that. */
    private static final Pattern LED = Pattern.compile("(?i)^" + LEAD + OPENS + ".*$", Pattern.DOTALL);
    /** "Markus just said hello.": a thought only when another sentence is plainly about the reply (REPLYING). */
    private static final String[] NAME_VERBS = {"just", "said", "says", "asked", "asks", "wants", "greeted", "greets",
            "is asking", "is saying", "is greeting"};
    private static final Pattern NAME = Pattern.compile("^(?!This |That |They |There )\\p{Lu}\\p{Ll}{2,} (?:"
            + String.join("|", NAME_VERBS) + ")\\b.*$", Pattern.DOTALL);
    /** A sentence about the person: a thought when another one is plainly a thought. */
    private static final Pattern ABOUT = Pattern.compile("(?i)^(?:" + LEAD + ")?"
            + "(?:the\\s+user|user|the\\s+person(?!\\s+(?:who|that|whose)\\b))\\b.*$", Pattern.DOTALL);
    /** A greeting right after such a sentence is the answer, so the sentence was a thought. */
    private static final Pattern GREETING = Pattern.compile("(?i)^(?:hi|hello(?!\\s+world)|hey|hei|moi|hallo)(?:\\s+\\p{L}+)?[!,.?].*$", Pattern.DOTALL);
    private static final String NO_TOOL = "no\\s+tools?\\s+(?:is\\s+|are\\s+)?(?:needed|required|necessary)|(?:don't|do\\s+not|doesn't)\\s+need\\s+(?:a\\s+|any\\s+)?tools?"
            + "|just\\s+(?:a\\s+)?(?:friendly|simple|short|brief|quick)\\s+(?:response|reply|answer|greeting)|keep\\s+it\\s+(?:short|brief|friendly)";
    /** A sentence that can only be about the reply to write. */
    private static final Pattern REPLYING = Pattern.compile("(?i)^.*\\b(?:" + NO_TOOL
            + "|i\\s+(?:should|need\\s+to|must)\\s+(?:just\\s+)?(?:respond|reply|answer|greet))\\b.*$", Pattern.DOTALL);
    /**
     * A sentence that is plainly thinking about the message or the reply. What a user of some system does ("The user
     * is authenticated", "wants to log in", "needs an account") is not: that may be the answer.
     */
    private static final Pattern THOUGHT = Pattern.compile("(?i)^\\s*(?:" + LEAD + ")?(?:"
            + "(?:the\\s+user|user|the\\s+person)(?:\\s+(?:(?:is|was)\\s+(?:just\\s+)?(?:asking|saying|greeting|requesting|curious"
            + "|sharing\\s+(?:that|how|about|their\\s+(?:plans?|day|thoughts|feelings|news))|telling\\s+me|letting\\s+me\\s+know|expressing|making\\s+(?:small\\s+talk|conversation)"
            + "|trying\\s+to\\s+(?:test|ask|say|tell|figure|understand|make\\s+me|get\\s+me|trick|see\\s+(?:if|whether|how)|find\\s+out|check\\s+(?:if|whether)|start|talk|chat|be|know|learn))"
            + "|(?:has\\s+)?(?:just|asked|asks|said|says|greet\\w*|sent|wrote|writes|typed|request\\w*|mentioned)"
            + "|seems|would\\s+like|wants\\s+(?:to\\s+(?:know|talk|chat|hear|learn|understand|test"
            + "|(?:set|start|cancel)\\s+(?:an?|the|my)\\s+(?:[\\w-]+\\s+){0,2}(?:timer|alarm|reminder)|(?:send|write)\\s+an?\\s+(?:text|message|e-?mail))|(?!to\\b)\\S+)"
            + "|needs\\s+(?:me|help|(?:an?|some)\\s+(?:[\\w-]+\\s+){0,3}(?:answer|reply|response|greeting|explanation|summary|translation|joke|poem|story)))\\b"
            + "|'s\\s+(?:(?:last|latest|first|new|current)\\s+)?(?:message|question|request)\\s+(?:(?:is|was)\\s+(?:just\\s+|only\\s+|simply\\s+)?"
            + "(?:about|asking|unclear|vague|short|simple|(?:an?\\s+)?(?:very\\s+)?(?:simple|short|casual|friendly|common|basic|quick|general|greeting|question|joke|test|hello|hi))"
            + "|seems|says|asks)\\b).*"
            + "|(?:this|that|it)(?:'s|\\s+is|\\s+seems\\s+(?:to\\s+be|like))\\s+(?:just\\s+|only\\s+)?an?\\s+(?:casual|friendly|simple|personal)\\s+(?:conversation|chat|greeting|question|message|statement|remark|comment)\\b.*"
            + "|.*\\b(?:" + NO_TOOL + "|i\\s+(?:should|need\\s+to|must)\\b"
            + "|i\\s+(?:will|'ll|can)\\s+(?:just\\s+(?:respond|reply|answer|greet|say|keep|give|be)"
            + "|(?:respond|reply|answer|greet|say|give)\\s+(?:with|briefly|directly|the\\s+user|them|him|her)|keep\\s+it)"
            + "|let\\s+me\\s+(?:respond|reply|answer|greet|think)|(?:a|the)\\s+(?:simple|friendly|casual)\\s+greeting)\\b.*)$",
            Pattern.DOTALL);
    /**
     * What the model was told, said again before the thoughts about the person ("I'm running on TensorFold engine. The
     * date is Thursday 2026-12-31. The user is Anna. I should respond warmly.", 31 Dec 2026). "The time is 11:30." may be
     * the answer as well: only a plain thought right after it makes it one (thoughtAhead).
     */
    private static final Pattern RECITAL = Pattern.compile("(?i)^(?:(?:i'm|i\\s+am)\\s+running\\s+on\\s+(?:the\\s+)?tensorfold\\b|(?:the\\s+|today's\\s+)?(?:current\\s+)?(?:date|time)\\s+is\\b|today\\s+is\\b)");
    private static final String[] TOLD_OPENINGS = {"i'm running on tensorfold", "i'm running on the tensorfold", "i am running on tensorfold",
            "i am running on the tensorfold", "the date is", "the time is", "the current date is", "the current time is", "today's date is", "today is"};
    /** "Maybe ask if they need help.": a thought right after another one. */
    private static final Pattern ASIDE = Pattern.compile("(?i)^(?:maybe|perhaps|or)\\b.*\\b(?:they|them|their|the\\s+user)\\b.*$", Pattern.DOTALL);
    /** What to write, planned: such a sentence makes the ones before it thoughts too, whatever they say. */
    private static final Pattern PLAN = Pattern.compile("(?i)\\b(?:i\\s+(?:should|need\\s+to|must)\\s+(?:just\\s+|also\\s+)?(?:respond|reply|answer|greet|acknowledge|suggest|offer|ask|give|keep|mention|be|provide|help)|let\\s+me\\s+(?:respond|reply|answer|greet|think|give|suggest|offer|keep|provide))\\b");
    /** "The user is Markus and he wants a greeting." */
    private static final Pattern NAMED = Pattern.compile("^(?:The user|User|The person) (?:is|was) \\p{Lu}\\p{Ll}+(?:,| and\\b| who\\b).*$",
            Pattern.DOTALL);
    /**
     * Thinking about the app's own tools ("The tool to use is save_note with the text parameter.", RedMagic, 24 Dec 2026).
     * It can go on for paragraphs with half an answer in between, so all of it is held back until the reply is done.
     * An apology is said to the user: "I'm sorry, but I don't have any tool to check the weather."
     */
    private static final Pattern TOOLS = Pattern.compile("(?i)^(?!(?:(?:i'm|i\\s+am)\\s+)?sorry\\b|unfortunately\\b).*(?:\\b(?:set_timer|set_alarm|add_event|send_message|save_note|search_notes|web_search|market_quote"
            + "|call_contact|phone_status|where_am_i|(?:gmail|slack|drive|calendar|outlook)_[a-z]+)\\b(?!\\s*\\()"
            + "|\\bthe\\s+(?:available\\s+)?tools\\s+(?:are|i\\s+have)\\b|\\bavailable\\s+tools\\b|\\btools\\s+available\\b"
            + "|\\b(?:no|(?:don't|do\\s+not)\\s+have\\s+an?y?)\\s+(?:[\\w\"'-]+\\s+){0,3}tools?\\b).*$", Pattern.DOTALL);
    private static final Pattern RETHINK = Pattern.compile("(?i)^(?:(?:actually|wait|hmm+|but|however|so)[,.]?\\s+)*(?:let\\s+me\\s+(?:re)?(?:consider|think|check|look)\\b|wait\\b).*$", Pattern.DOTALL);
    private static final Pattern TO_YOU = Pattern.compile("(?i)\\byou(?:r|'d|'re|'ll)?\\b");
    /** A sentence can also end inside a quotation ("... How are you?" I'm fine.). "e.g." ends none, and "U.S." none before a small letter. */
    private static final Pattern SENTENCE_END = Pattern.compile("(?<!\\b(?:Dr|Mr|Mrs|Ms|St|Prof|e\\.g|i\\.e))(?!(?<=\\bU\\.[SKN])\\.\\s+(?:\\p{Ll}|\\z))[.!?](?:(?=\\s)|[\"\u201d\u201c]+(?=\\s+[\\p{Lu}\\d]))|\\n");
    /** "I don't have a weather tool.": the answer when nothing else follows, or only an apology. */
    private static final Pattern NO_SUCH_TOOL = Pattern.compile("(?i)^(?:(?:but|so|however)[,]?\\s+)?(?!.*[,;_])(?:i\\s+(?:don't|do\\s+not)\\s+have|there(?:'s|\\s+is))\\s+(?:no|an?y?)\\s+(?:[\\w\"'-]+\\s+){0,3}tools?\\b.*$", Pattern.DOTALL);
    private static final Pattern SORRY_ONLY = Pattern.compile("(?i)^(?:(?:i'm|i\\s+am)\\s+)?(?:(?:so|very)\\s+)?sorry(?:\\s+about\\s+that)?[.!]*$");

    /**
     * Sent as a user turn, unseen, after a reply that opened with such a thought. More than half of those had no answer
     * at all, so nothing was left to show; asked again, the model answered (31 Dec 2026).
     */
    static final String ASK_AGAIN = "[App: That was a note to yourself, and the person has not seen it. If a tool is needed, call it now. Otherwise write your reply to the person.]";
    private static final Pattern USERS = Pattern.compile("(?i)\\b(?:users?|the\\s+person)\\b");

    private Musing() {
    }

    /**
     * The thought a reply opens with, to its first stop that makes it plainly one, or null: there is none, it cannot be
     * told yet, or the answer has begun as well. {@code finished}: the whole reply, so its end ends the last sentence too.
     */
    static String noteOpening(String reply, boolean finished) {
        if (reply == null || !strip(reply, finished).trim().isEmpty()) return null;
        Matcher end = SENTENCE_END.matcher(reply);
        while (end.find()) {
            String note = reply.substring(0, end.end());
            if (!note.trim().isEmpty() && strip(note, true).trim().isEmpty()) return note;
        }
        return finished && !reply.trim().isEmpty() ? reply : null;
    }

    /** What was asked is about a user itself ("Summarise this: The user is ..."), so an answer may open like a thought. */
    static boolean aboutUsers(java.util.List<String> asked) {
        if (asked != null) for (String a : asked) if (a != null && USERS.matcher(a).find()) return true;
        return false;
    }

    /** A reply still being written: a sentence counts as ended only when something follows its stop. */
    static String strip(String partial) {
        return strip(partial, false);
    }

    /** The finished reply without its thoughts; the reply as written when it was nothing but thoughts. */
    static String orWhole(String reply) {
        String s = strip(reply, true);
        return s.trim().isEmpty() ? (reply == null ? "" : reply) : s;
    }

    /** The finished reply when it is nothing but thoughts and calls no tool, else null. */
    static String onlyThought(String reply) {
        String s = reply == null ? "" : reply.trim();
        return s.isEmpty() || AgentTools.callAt(s) >= 0 || !strip(s, true).trim().isEmpty() ? null : s;
    }

    /** The chat as it was sent, with the thought and a request for the answer after it. */
    static String askAgain(String messages, String thought) throws org.json.JSONException {
        return new org.json.JSONArray(messages).put(new org.json.JSONObject().put("role", "assistant").put("content", thought))
                .put(new org.json.JSONObject().put("role", "user").put("content", "That was only your thought. Write just the answer to my message now."))
                .toString();
    }

    /** {@code finished}: the whole reply, so its end ends the last sentence too. */
    static String strip(String partial, boolean finished) { return strip(partial, finished, false); }

    /** strict, for a room, where everyone reads it: every sentence about the user in the opening is a thought. */
    static String strip(String partial, boolean finished, boolean strict) {
        if (partial == null || partial.isEmpty()) return partial == null ? "" : partial;
        String lead = partial.replaceFirst("^\\s+", "");
        final boolean user = OPENER.matcher(lead).find(), recites = !user && RECITAL.matcher(lead).find();
        final boolean name = !user && !recites && NAME.matcher(lead).matches();
        if (!user && !recites && !name) {
            // Too short to tell yet: "The us" may become "The user just said", and is held back until it can be told.
            return !finished && mayStillOpen(lead) ? "" : partial;
        }
        int start = partial.length() - lead.length();
        Matcher end = SENTENCE_END.matcher(partial);
        int from = start;
        boolean thinking = false;
        while (from < partial.length()) {
            int stop;
            if (end.find(from)) stop = end.end();
            else if (finished) stop = partial.length();
            else break;
            String sentence = partial.substring(from, stop).trim();
            if ((user || recites && thinking) && !TO_YOU.matcher(sentence).find() && TOOLS.matcher(sentence).matches()) return finished ? afterTools(partial, start) : "";
            if (quoted(partial, start, from, finished)) {   // more of what the person said
                from = stop;
                continue;
            }
            boolean thought = recites && !thinking ? plainly(sentence)
                    : name ? from > start && REPLYING.matcher(sentence).matches()
                    : THOUGHT.matcher(sentence).matches() || NAMED.matcher(sentence).matches()
                    || from == start && LED.matcher(sentence).matches() || strict && ABOUT.matcher(sentence).matches()
                    || thinking && (ASIDE.matcher(sentence).matches() || plainly(sentence));
            if (thought) thinking = true;
            else if (!sentence.isEmpty() && !(name ? NAME : ABOUT).matcher(sentence).matches()) {
                int after = name || spoken(sentence) ? 0 : thoughtAhead(partial, stop, finished, thinking);
                if (after < 0) return "";   // the next sentences tell
                if (after > 0) {
                    thinking = true;
                    from = after;
                    continue;
                }
                return thinking || user && GREETING.matcher(sentence).matches()
                        ? partial.substring(from).replaceFirst("^\\s+", "") : partial;
            }
            from = stop;
        }
        // Every whole sentence so far may be thoughts; the one being written is held back until it ends.
        return finished && !thinking ? partial : "";
    }

    /** A sentence that can only be a thought, whatever stands before it. */
    private static boolean plainly(String s) {
        return !TO_YOU.matcher(s).find() && (REPLYING.matcher(s).matches() || PLAN.matcher(s).find() || NAMED.matcher(s).matches()
                || ABOUT.matcher(s).matches() && THOUGHT.matcher(s).matches());
    }

    /** Said to the person: the answer has begun. */
    private static boolean spoken(String s) {
        return TO_YOU.matcher(s).find() || GREETING.matcher(s).matches() || s.endsWith("!") || s.endsWith("?");
    }

    /**
     * Between two thoughts anything can stand ("They mention a free day. I should respond warmly."): where the first plain
     * thought of the next sentences ends, 0 when there is none, -1 while those are still being written.
     */
    private static int thoughtAhead(String reply, int from, boolean finished, boolean thinking) {
        Matcher end = SENTENCE_END.matcher(reply);
        int left = thinking ? 2 : 3;
        while (left > 0 && (from < reply.length() || !finished)) {
            int stop = from < reply.length() && end.find(from) ? end.end() : finished ? reply.length() : -1;
            if (stop < 0) return -1;
            String s = reply.substring(from, stop).trim();
            from = stop;
            if (s.isEmpty()) continue;
            if (plainly(s) || thinking && !TO_YOU.matcher(s).find() && THOUGHT.matcher(s).matches()) return stop;
            if (spoken(s)) return 0;
            left--;
        }
        return 0;
    }

    /** A finished reply that thought about its tools: what comes after the last thought, or else its last paragraph. */
    private static String afterTools(String reply, int start) {
        Matcher end = SENTENCE_END.matcher(reply);
        int answer = start, limit = -1;
        for (int from = start, stop; from < reply.length(); from = stop) {
            stop = end.find(from) ? end.end() : reply.length();
            String s = reply.substring(from, stop).trim();
            if (answer == from && from > start && quoted(reply, start, from, true)) {
                answer = stop;
                limit = -1;
                continue;
            }
            if (!s.isEmpty() && !TO_YOU.matcher(s).find() && (TOOLS.matcher(s).matches() || THOUGHT.matcher(s).matches()
                    || ABOUT.matcher(s).matches() || RETHINK.matcher(s).matches()
                    || answer == from && from > start && ASIDE.matcher(s).matches())) {
                answer = stop;
                limit = NO_SUCH_TOOL.matcher(s).matches() ? from : -1;
            }
        }
        String rest = reply.substring(answer).trim();
        // Nothing left, or only "I'm sorry.": the thought right before it is what the user has to know.
        if (limit >= 0 && (rest.isEmpty() || SORRY_ONLY.matcher(rest).matches())) return reply.substring(limit).trim();
        int last = reply.trim().lastIndexOf("\n\n");
        return !rest.isEmpty() || last < 0 ? rest : reply.trim().substring(last).trim();
    }

    /**
     * Whether the sentence at {@code from} begins inside a quotation: "The user said "Hi there! How are you?" ...". A mark
     * after a digit or a letter opens none (a 24" screen), and one that is not closed in its line does not count.
     */
    private static boolean quoted(String s, int start, int from, boolean finished) {
        boolean open = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n') {
                if (i >= from) return false;
                open = false;
            }
            if (i >= from && !open) return false;
            if (c != '"' && c != '\u201c' && c != '\u201d' && c != '\u201e') continue;
            char before = i == start ? ' ' : s.charAt(i - 1);
            boolean space = c == '\u201e' || Character.isWhitespace(before) || Character.isSpaceChar(before);
            if (i >= from) return !space;
            open = open ? space : space || "([:-\u2013\u2014".indexOf(before) >= 0;
        }
        return open && !finished;
    }

    /**
     * Whether the start of a reply could still grow into a thoughts opening: it is the start of "the user" (or the
     * like), or it begins with one and its first sentence has not ended yet ("The user manual says..." is let through
     * at its first stop).
     */
    private static boolean mayStillOpen(String lead) {
        if (lead.length() > 80) return false;
        String l = lead.toLowerCase(java.util.Locale.ROOT);
        for (String o : TOLD_OPENINGS) if (o.startsWith(l)) return true;
        for (String said : new String[]{"", "okay", "ok", "alright", "so", "hmm", "well"}) {
            for (String mark : said.isEmpty() ? new String[]{""} : new String[]{" ", ", "}) {
                for (String who : new String[]{"the user", "user", "the person"}) {
                    String o = said + mark + who;
                    if (o.startsWith(l)) return true;
                    if (l.startsWith(o) && !SENTENCE_END.matcher(l.substring(said.length() + mark.length())).find()) return true;
                }
            }
        }
        // "Pet" may become "Markus just said".
        int space = lead.indexOf(' ');
        if (!lead.substring(0, space < 0 ? lead.length() : space).matches("\\p{Lu}\\p{Ll}*")) return false;
        if (space < 0) return true;
        if (space < 3) return false;
        for (String verb : NAME_VERBS) if (verb.startsWith(lead.substring(space + 1))) return true;
        return false;
    }
}
