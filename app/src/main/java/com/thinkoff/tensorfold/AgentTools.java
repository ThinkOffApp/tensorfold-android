package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.provider.AlarmClock;
import android.provider.CalendarContract;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The assistant's tools, kept light: the phone prefills the tool text at about 6 tok/s, so every token of it is
 * waiting time on the first reply of a chat. The list is written in one compact block instead of the chat template's
 * JSON schemas, with one example call in the template's own format. Measured on the Mac (10 Dec 2026, 12 questions):
 * this wording made 7 of 8 tool requests clean calls and answered all 4 plain questions without a tool; a list with
 * NAME placeholders made 4 of 8; the template's JSON schemas, shortened, cost 372 tokens and did worse.
 *
 * Nothing runs silently. A timer, alarm, event or message opens the phone's own app with the fields filled in, and
 * the user confirms there. Notes stay in a file in the app's own folder.
 */
final class AgentTools {
    private AgentTools() {}

    static final String PREF = "agent_tools";

    /** Appended to the system text. Its wording is what was tried on the Mac; change it only with a new test run. */
    static String systemBlock(Date now) {
        return systemBlock(now, false);
    }

    /** With {@code webSearch} (only while the user has saved a search key) the list gains web_search. */
    static String systemBlock(Date now, boolean webSearch) {
        return systemBlock(now, webSearch, "");
    }

    /** {@code phoneLines}: the phone-control tools (PhoneControl.toolLines, control edition), or "". */
    static String systemBlock(Date now, boolean webSearch, String phoneLines) {
        return systemBlock(now, webSearch, phoneLines, false);
    }

    /** {@code gmail}: Gmail is connected (Play builds), so the list gains gmail_search and gmail_read (read-only). */
    static String systemBlock(Date now, boolean webSearch, String phoneLines, boolean gmail) {
        return systemBlock(now, webSearch, phoneLines, gmail, false, false, false, false);
    }

    /**
     * {@code calendar} and {@code drive}: Google Calendar or Google Drive is connected with Premium (Play builds), so
     * the list gains calendar_events and calendar_read, or drive_search and drive_read (read-only).
     * {@code outlook}: Microsoft Outlook (mail + calendar, read-only) is connected with Premium active.
     * {@code slack}: Slack (read-only) is connected with Premium active, in a private chat (not a room).
     */
    static String systemBlock(Date now, boolean webSearch, String phoneLines, boolean gmail, boolean calendar, boolean drive,
                              boolean outlook, boolean slack) {
        SimpleDateFormat day = new SimpleDateFormat("EEEE yyyy-MM-dd", Locale.US);
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.US);
        return "Today is " + day.format(now) + ", the time is " + time.format(now) + ". "
                + "Use a tool only when the request needs one.\n"
                + "To use a tool, reply only with a call like this:\n"
                + "<tool_call>\n<function=set_timer>\n<parameter=minutes>\n10\n</parameter>\n</function>\n</tool_call>\n"
                + "Tools and their parameters:\n"
                + "set_timer: minutes\n"
                + "set_alarm: time (HH:MM)\n"
                + "add_event: title, start (YYYY-MM-DD HH:MM), minutes (optional)\n"
                + "send_message: to, text (the user taps Send)\n"
                + "save_note: text (a fact to remember)\n"
                + "search_notes: query"
                + (GroupEdition.OFFERED ? "\nwhere_am_i: none (this phone's place and surroundings now: city, altitude, air pressure, light, "
                + "battery; for any question about where it is or what is around it)" : "")
                + (webSearch ? "\nweb_search: query (internet, for news or facts you may not know)\n"
                        + "market_quote: symbol (live price now: index, stock, crypto, currency, e.g. Nasdaq, AAPL, bitcoin)\n"
                        + "These two go online: use them for anything current; never say you are offline." : "")
                + (slack ? SlackCore.TOOLS : "")
                + (gmail ? GmailCore.TOOL_LINES : "")
                + (calendar ? CalendarCore.TOOL_LINES : "")
                + (drive ? DriveCore.TOOL_LINES : "")
                + (outlook ? OutlookCore.TOOL_LINES : "")
                + (phoneLines == null ? "" : phoneLines);
    }

    /**
     * The native chat template supplies the tool call format. Only add the other available tools here.
     */
    static String systemBlockOpenMcp(Date now, boolean webSearch, String phoneLines, boolean gmail, boolean calendar,
            boolean drive, boolean outlook, boolean slack) {
        SimpleDateFormat day = new SimpleDateFormat("EEEE yyyy-MM-dd", Locale.US);
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.US);
        return "\n### Built-in tools\nThese tools can be called directly.\n\n| Name | Arguments |\n|---|---|\n"
                + "| set_timer | minutes |\n| set_alarm | time (HH:MM) |\n"
                + "| add_event | title, start (YYYY-MM-DD HH:MM), minutes? |\n"
                + "| send_message | to, text (user confirms in Messages) |\n"
                + "| save_note | text |\n| search_notes | query |"
                + (GroupEdition.OFFERED ? "\n| where_am_i | none |" : "")
                + (webSearch ? "\n| web_search | query |\n| market_quote | symbol |" : "")
                + "\n\nToday is " + day.format(now) + ", the time is " + time.format(now) + ".\n"
                + (slack ? SlackCore.TOOLS : "")
                + (gmail ? GmailCore.TOOL_LINES : "")
                + (calendar ? CalendarCore.TOOL_LINES : "")
                + (drive ? DriveCore.TOOL_LINES : "")
                + (outlook ? OutlookCore.TOOL_LINES : "")
                + (phoneLines == null ? "" : phoneLines);
    }

    static final class Call {
        final String name;
        final Map<String, String> args;

        Call(String name, Map<String, String> args) {
            this.name = name;
            this.args = args;
        }

        JSONObject toJson() throws JSONException {
            JSONObject a = new JSONObject();
            for (Map.Entry<String, String> e : args.entrySet()) a.put(e.getKey(), e.getValue());
            return new JSONObject().put("type", "function")
                    .put("function", new JSONObject().put("name", name).put("arguments", a));
        }
    }

    static final class Parsed {
        final String text;
        final List<Call> calls;

        Parsed(String text, List<Call> calls) {
            this.text = text;
            this.calls = calls;
        }
    }

    // The engine leaves out special tokens when it turns ids into text, and <tool_call> is one, so a call reaches
    // the app as the bare <function=...> block. Both spellings are accepted, and so is "function=NAME>" without its
    // "<": with this short tool text the model wrote that in 3 of 12 test replies, the rest of the block intact.
    private static final Pattern BLOCK = Pattern.compile(
            "(?:<tool_call>\\s*)?<?function=([A-Za-z0-9_.-]+)>(.*?)(?:</function>(?:\\s*</tool(?:_call)?>)?|</tool(?:_call)?>|\\z)",
            Pattern.DOTALL);
    // The end may also be </tool_call> alone or the end of the reply: Qwen4 on the Fold8 wrote
    // "<tool_call>\n<function=read_screen>\n</tool_call>" (18 Dec 2026). Missed, the call was hidden as one being
    // written and the chat sat on "…" for good.
    private static final Pattern CALL_START = Pattern.compile("<tool_call>|<?function=[A-Za-z0-9_.-]+>");
    private static final Pattern PARAM = Pattern.compile("<parameter=([A-Za-z_]+)>\\s*(.*?)\\s*</parameter>", Pattern.DOTALL);

    /**
     * Only the calls that end the reply run: a call followed by more prose is an example the model is explaining, and
     * a call inside a ``` or ~~~ code block is a quoted sample. Both stay in the text.
     */
    static Parsed parse(String reply) {
        reply = ConnectTools.normalizeOpening(BridgesCore.callForm(reply));
        List<int[]> spans = new ArrayList<>();
        List<Call> found = new ArrayList<>();
        Matcher m = BLOCK.matcher(reply);
        while (m.find()) {
            // A second frame may follow the first on the same line. Only extend an
            // already accepted call sequence, never an example or quoted block.
            boolean adjacent = !spans.isEmpty()
                    && reply.substring(spans.get(spans.size() - 1)[1], m.start()).trim().isEmpty();
            if (!adjacent && quotedExample(reply, m.start())) continue;
            Map<String, String> args = new LinkedHashMap<>();
            Matcher p = PARAM.matcher(m.group(2));
            while (p.find()) args.put(p.group(1), p.group(2).trim());
            if (args.isEmpty()) looseArgs(m.group(2), args);
            else openTail(m.group(2), args);
            spans.add(new int[]{m.start(), m.end()});
            found.add(new Call(realName(m.group(1), m.group(2)), args));
        }
        // "<tool_call> open_app: Calculator </tool_call>": the tool list's own "name: arguments" line, written as the call
        // (Qwen4 on the Fold8, 18 Dec 2026). The value goes on as "_raw", for the tool to read as its main argument.
        Matcher plain = PLAIN_CALL.matcher(reply);
        while (plain.find()) {
            if (quotedExample(reply, plain.start()) || overlaps(spans, plain.start(), plain.end())) continue;
            Map<String, String> args = new LinkedHashMap<>();
            String v = plain.group(2) == null ? "" : plain.group(2).trim();
            if (!v.isEmpty()) args.put("_raw", v.length() > 200 ? v.substring(0, 200) : v);
            int at = 0;
            while (at < spans.size() && spans.get(at)[0] < plain.start()) at++;
            spans.add(at, new int[]{plain.start(), plain.end()});
            found.add(at, new Call(plain.group(1), args));
        }
        Matcher eq = EQ_CALL.matcher(reply);
        while (eq.find()) {
            if (quotedExample(reply, eq.start()) || overlaps(spans, eq.start(), eq.end())) continue;
            Map<String, String> args = new LinkedHashMap<>();
            Matcher p = PARAM.matcher(eq.group(2));
            while (p.find()) args.put(p.group(1), p.group(2).trim());
            if (args.isEmpty()) looseArgs(eq.group(2), args);
            else openTail(eq.group(2), args);
            int at = 0;
            while (at < spans.size() && spans.get(at)[0] < eq.start()) at++;
            spans.add(at, new int[]{eq.start(), eq.end()});
            found.add(at, new Call(eq.group(1), args));
        }
        // "<gmail_search>\n<query>\nor seed\n</query>\n</tool>": the tool's name and its arguments as plain tags (Qwen4 on
        // the Duo, 20 Dec 2026, read off a tester's screen). Only for the tool names below.
        Matcher tag = NAME_TAG.matcher(reply);
        while (tag.find()) {
            if (!TAG_TOOLS.contains(tag.group(1)) || quotedExample(reply, tag.start()) || overlaps(spans, tag.start(), tag.end())) continue;
            Map<String, String> args = new LinkedHashMap<>();
            looseArgs(tag.group(2), args);
            int at = 0;
            while (at < spans.size() && spans.get(at)[0] < tag.start()) at++;
            spans.add(at, new int[]{tag.start(), tag.end()});
            found.add(at, new Call(tag.group(1), args));
        }
        if (spans.isEmpty()) {
            Parsed json = jsonCall(reply);
            if (json != null) return json;
        }
        // Walk back from the end: a call counts while only whitespace (or a closing tag) follows it.
        int first = spans.size();
        int tail = reply.length();
        for (int k = spans.size() - 1; k >= 0; k--) {
            String after = reply.substring(spans.get(k)[1], tail).replace("</tool_call>", "").replace("<tool_call>", "");
            if (!after.trim().isEmpty()) break;
            first = k;
            tail = spans.get(k)[0];
        }
        List<Call> calls = new ArrayList<>(found.subList(first, found.size()));
        String text = first < spans.size() ? reply.substring(0, spans.get(first)[0]) : reply;
        return new Parsed(text.replace("<tool_call>", "").replace("</tool_call>", "").trim(), calls);
    }

    /**
     * Qwen's own call form, which it falls back to now and then instead of the <function=...> one it is shown:
     * {"name": "gmail_search", "arguments": {"query": "is:unread"}}, alone, in <tool_call> tags or in a ```json block,
     * as the whole reply or (with the tag) its last part. A tester saw it as "code output" on the Duo, 20 Dec 2026.
     */
    private static final Pattern JSON_CALL = Pattern.compile(
            "\\A(.*?)(?:<tool_call>\\s*)?(?:```(?:json)?\\s*)?\\{\\s*\"name\"\\s*:\\s*\"([A-Za-z0-9_.-]+)\"\\s*,\\s*\"(?:arguments|parameters)\"\\s*:\\s*\\{(.*?)\\}\\s*\\}"
                    + "\\s*(?:```)?\\s*(?:</tool(?:_call)?>)?\\s*\\z", Pattern.DOTALL);

    static Parsed jsonCall(String reply) {
        Matcher m = JSON_CALL.matcher(reply);
        if (!m.find()) return null;
        String lead = m.group(1).trim();
        // Prose before it needs the <tool_call> tag: "Here is the format: {...}" is the model explaining.
        if (!lead.isEmpty() && !reply.substring(m.end(1)).trim().startsWith("<tool_call>")) return null;
        if (!lead.isEmpty() && quotedExample(reply, m.end(1))) return null;
        Map<String, String> args = new LinkedHashMap<>();
        Matcher j = JSON_PAIR.matcher(m.group(3));
        while (j.find()) args.put(j.group(1), j.group(2) != null ? j.group(2).trim() : j.group(3));
        List<Call> calls = new ArrayList<>();
        calls.add(new Call(m.group(2), args));
        return new Parsed(lead, calls);
    }

    private static final Pattern NAME_TAG = Pattern.compile(
            "(?:<tool_call>\\s*)?<([a-z_]+)>(.*?)(?:</\\1>(?:\\s*</tool(?:_call)?>)?|</tool(?:_call)?>|</function>|\\z)", Pattern.DOTALL);
    private static final Pattern TAG_PAIR = Pattern.compile("<([A-Za-z_]+)>\\s*(.*?)\\s*</\\1>", Pattern.DOTALL);
    /** Tool names that may be written as a tag. Each has an underscore, so plain words in angle brackets never match. */
    private static final Set<String> TAG_TOOLS = new HashSet<>(java.util.Arrays.asList(
            "set_timer", "set_alarm", "add_event", "send_message", "save_note", "search_notes", "web_search", "market_quote",
            "where_am_i", "gmail_search", "gmail_read", "calendar_events", "calendar_read", "drive_search", "drive_read",
            "outlook_search", "outlook_read", "outlook_calendar", "slack_search", "slack_read", "slack_send", "open_app",
            "open_url",
            "read_screen", "tap_visual", "long_press"));

    private static final Pattern INNER = Pattern.compile("^\\s*<?function=([A-Za-z0-9_.-]+)>");

    /** "function=tool_call>" around the real "function=open_app>": the inner name is the tool's. */
    private static final Pattern PLAIN_CALL = Pattern.compile(
            "<tool_call>\\s*([a-z_]+)\\s*(?::\\s*([^<]*?))?\\s*</tool(?:_call)?>", Pattern.DOTALL);
    /** "<tool_call> =open_app <parameter=name> ..." with "function" left out (Qwen4 in exact mode, Fold8, 18 Dec 2026). */
    private static final Pattern EQ_CALL = Pattern.compile(
            "<tool_call>\\s*=\\s*([a-z_]+)\\s*>?(.*?)(?:</function>\\s*(?:</tool(?:_call)?>)?|</tool(?:_call)?>|\\z)", Pattern.DOTALL);

    private static boolean overlaps(List<int[]> spans, int start, int end) {
        for (int[] s : spans) if (start < s[1] && end > s[0]) return true;
        return false;
    }

    private static final Pattern LOOSE_PARAM = Pattern.compile("<parameter=([A-Za-z_]+)>\\s*([^<]*)");
    private static final Pattern JSON_PAIR = Pattern.compile("\"([A-Za-z_]+)\"\\s*:\\s*(?:\"([^\"]*)\"|(-?[0-9.]+))");

    /**
     * A call whose arguments are not in the strict form: a <parameter=...> without its closing tag, or a JSON object.
     * On the Fold8 (18 Dec 2026) Qwen4 sent "tap" eleven times with arguments the strict form missed, so each came back
     * "needs the id" and the run spent minutes repeating it. What still cannot be read is kept as "_raw", for the log.
     */
    /**
     * A last parameter left open after closed ones: "<parameter=channel>#team</parameter><parameter=text>Heads up
     * ...</tool_call>" lost the text and the Slack send failed (Qwen4, codexmb's replay, 20 Dec 2026). The closed ones
     * stay as read.
     */
    static void openTail(String body, Map<String, String> args) {
        Matcher p = LOOSE_PARAM.matcher(body);
        while (p.find()) {
            String v = p.group(2).trim();
            if (!args.containsKey(p.group(1)) && !v.isEmpty()) args.put(p.group(1), v);
        }
    }

    static void looseArgs(String body, Map<String, String> args) {
        Matcher p = LOOSE_PARAM.matcher(body);
        while (p.find()) if (!p.group(2).trim().isEmpty()) args.put(p.group(1), p.group(2).trim());
        if (!args.isEmpty()) return;
        Matcher j = JSON_PAIR.matcher(body);
        while (j.find()) args.put(j.group(1), j.group(2) != null ? j.group(2).trim() : j.group(3));
        if (!args.isEmpty()) return;
        Matcher t = TAG_PAIR.matcher(body);
        while (t.find()) if (!t.group(2).trim().isEmpty()) args.put(t.group(1), t.group(2).trim());
        if (!args.isEmpty()) return;
        String rest = INNER.matcher(body).replaceAll("").replaceAll("</?parameter[^>]*>", " ").trim();
        if (!rest.isEmpty()) args.put("_raw", rest.length() > 200 ? rest.substring(0, 200) : rest);
    }

    private static String realName(String name, String body) {
        if (!name.equals("tool_call") && !name.equals("function")) return name;
        Matcher m = INNER.matcher(body);
        return m.find() ? m.group(1) : name;
    }

    private static final Pattern EXAMPLE_LEAD = Pattern.compile(
            "(?i)(for example|for instance|e\\.g\\.|an example|example|like this|such as|looks like|look like|the format is|the syntax is)\\s*:?\\s*$");

    /**
     * True when the call at {@code at} is quoted rather than made: inside a code block, after unfinished prose or an
     * inline `code` span, or right after "for example:" or the like.
     */
    static boolean quotedExample(String s, int at) {
        if (insideFence(s, at)) return true;
        int lineStart = s.lastIndexOf('\n', at - 1) + 1;
        // Text before it on its line makes it an example, unless that text is a finished sentence ("Sure! " then the
        // call, when the engine dropped the <tool_call> line break). A call inside an open inline code span is quoted.
        String lead = s.substring(lineStart, at).trim();
        if (!lead.isEmpty() && (insideInlineCode(s, lineStart, at)
                || !(lead.endsWith(".") || lead.endsWith("!") || lead.endsWith("?")))) {
            return true;
        }
        String before = s.substring(0, lineStart).replace("<tool_call>", "").replace("</tool_call>", "").trim();
        return EXAMPLE_LEAD.matcher(before).find();
    }

    /** Inline Markdown code only quotes a call while the matching backtick delimiter is open. */
    private static boolean insideInlineCode(String text, int from, int to) {
        int delimiter = 0;
        for (int i = from; i < to;) {
            if (text.charAt(i) != '`') { i++; continue; }
            int end = i + 1;
            while (end < to && text.charAt(end) == '`') end++;
            int width = end - i;
            if (width >= 3) { i = end; continue; }
            if (delimiter == 0) delimiter = width;
            else if (delimiter == width) delimiter = 0;
            i = end;
        }
        return delimiter != 0;
    }

    /** True when {@code at} lies inside a ``` or ~~~ code block: an odd number of that fence opens before it. */
    static boolean insideFence(String s, int at) {
        for (String f : new String[]{"```", "~~~"}) {
            int n = 0;
            for (int i = s.indexOf(f); i >= 0 && i < at; i = s.indexOf(f, i + 3)) n++;
            if (n % 2 == 1) return true;
        }
        return false;
    }

    /** What to show (and speak) while a reply streams: everything before a call starts. */
    static String visible(String partial) {
        int cut = partial.length();
        Matcher m = CALL_START.matcher(partial);
        while (m.find()) {
            if (!insideFence(partial, m.start())) { cut = m.start(); break; }
        }
        // A half-written mark at the very end ("<func", "function=set_ti") is not shown either.
        if (!insideFence(partial, partial.length())) for (String mark : new String[]{"<tool_call>", "<function=", "function="}) {
            for (int len = Math.min(mark.length() + 24, partial.length()); len > 0; len--) {
                String tail = partial.substring(partial.length() - len);
                boolean partialMark = mark.startsWith(tail)
                        || (tail.startsWith(mark) && tail.substring(mark.length()).matches("[A-Za-z_]*"));
                if (partialMark) {
                    cut = Math.min(cut, partial.length() - len);
                    break;
                }
            }
        }
        return partial.substring(0, cut).trim();
    }

    /**
     * A reply that says something was set, saved or sent although no tool ran. The model does this now and then
     * ("I've saved your bike lock code", seen in the 10 Dec Mac test), so nothing counts as done unless a tool ran.
     * The patterns are the iPhone app's, English only.
     */
    private static final Pattern[] CLAIMS = {
            Pattern.compile("\\b(i've|i have|i just)\\s+(also\\s+|now\\s+)?(set|saved|noted|scheduled|started|added|created|jotted|recorded|stored|sent|texted|messaged)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(timer|reminder|note|alarm|event|message|text)\\b[^.!?]{0,40}\\b(is set|set for|started|saved|scheduled|has been (set|saved|added|created|scheduled|noted|sent))", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bhas been (saved|set|added|noted|scheduled|created|sent)\\b", Pattern.CASE_INSENSITIVE),
    };

    private static final String LOOKUP_SERVICE = "(gmail|google mail|e-?mails?|mail|inbox|slack|calendar|drive|outlook)";
    /** The iPhone app's patterns: the reply states what a search of Gmail, Slack, the calendar or Drive gave. With no
     *  tool call behind it the statement is made up (Qwen4 on the Duo, 20 Dec 2026). */
    private static final Pattern[] LOOKUPS = {
            Pattern.compile("\\b(search(ed|ing)?|look(ed|ing)?|check(ed|ing)?)\\b[^.!?]{0,60}\\b" + LOOKUP_SERVICE
                    + "\\b[^.!?]{0,60}\\b(returned|found|shows?|showed|came (back|up)|no results?|nothing|didn't|did not|couldn't|could not)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(no|zero|0) (results?|matches|e-?mails?|messages?|events?|files?)\\b[^.!?]{0,60}\\b" + LOOKUP_SERVICE + "\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b" + LOOKUP_SERVICE + "\\b[^.!?]{0,60}\\b(returned|shows?|has|had) (no|zero|0|nothing)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(couldn't|could not|didn't|did not|can't|cannot) find\\b[^.!?]{0,60}\\b(in|on) (your |the )?" + LOOKUP_SERVICE + "\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bI (found|see) (\\d+|no|some|a few|several) (e-?mails?|messages?|results?|events?|files?)\\b", Pattern.CASE_INSENSITIVE),
    };
    static boolean claimsLookup(String text) {
        for (Pattern p : LOOKUPS) if (p.matcher(text).find()) return true;
        return false;
    }
    static final String LOOKUP_NUDGE = "[App] No tool was called, so nothing was searched or sent and that answer is not true. Do not answer from memory or from earlier messages. Call the tool for the user's last request now: to find something, a search tool (gmail_search, slack_search, calendar_events or drive_search) with a short query of one or two key words; to send a Slack message, slack_send.";

    static boolean claimsAction(String text) {
        for (Pattern p : CLAIMS) if (p.matcher(text).find()) return true;
        return false;
    }

    /** Sent as a user turn, unseen, after such a reply. On the iPhone the model then made the call it had claimed. */
    static final String ANSWER_NOW = "[App] You already have that tool's result above. Answer the user now from it, in plain words. Do not call a tool.";
    static final String NUDGE = "[App] No tool was called, so nothing has been done yet. Call the tool now for what you just said you did.";

    static final class Result {
        /** The tool message the model reads. */
        final String forModel;
        /** The line the user sees under the reply. */
        final String shown;
        /** The model must read the result and answer (a lookup). */
        final boolean answer;

        Result(String forModel, String shown, boolean answer) {
            this.forModel = forModel;
            this.shown = shown;
            this.answer = answer;
        }

        static Result refused(String why) {
            return new Result("Not done: " + why + ".", "⚠️ Not done: " + why, false);
        }
    }

    static Result run(Activity a, Call c) {
        try {
            switch (c.name) {
                case "set_timer": return timer(a, c);
                case "set_alarm": return alarm(a, c);
                case "add_event": return event(a, c);
                case "send_message": return message(a, c);
                case "save_note": return saveNote(a, c);
                case "search_notes": return searchNotes(a, c);
                // Goes over the network, so ChatActivity runs it off the main thread (WebSearch.run).
                case "web_search": return Result.refused("web search is not available right now");
                case "market_quote": return Result.refused("live quotes are not available right now");
                // Gmail goes over the network too: ChatActivity runs it on the same thread (GmailTools.run).
                case "slack_search": case "slack_read": return Result.refused("Slack is unavailable in this chat.");
                case "gmail_search": case "gmail_read": return Result.refused("Gmail is not connected. Connect it in Settings first");
                // So do Calendar and Drive (CalendarTools.run, DriveTools.run): here only when not offered.
                case "calendar_events": case "calendar_read": return Result.refused(GoogleCalendar.connected(a)
                        ? GoogleText.premium(CalendarCore.TITLE) : GoogleText.notConnected(CalendarCore.TITLE));
                case "drive_search": case "drive_read": return Result.refused(GoogleDrive.connected(a)
                        ? GoogleText.premium(DriveCore.TITLE) : GoogleText.notConnected(DriveCore.TITLE));
                // Outlook goes over the network too: ChatActivity runs it on the same thread (OutlookTools.run).
                case "outlook_search": case "outlook_read": case "outlook_calendar":
                    return Result.refused("Outlook is not connected. Connect it in Settings first");
                // Waits for the sensors, so it runs off the main thread too (ChatActivity, FaceToFaceClient).
                case "where_am_i": return Result.refused("the sensors are not available right now");
                // The model reads this and calls again by the right name (ChatActivity: twice at most).
                default: return new Result("Not done: there is no tool " + c.name + ". Call one of your tools by its own "
                        + "name, in the form <function=NAME>.", "⚠️ Not done: the model asked for a tool that does not exist (" + c.name + ")", true);
            }
        } catch (ActivityNotFoundException e) {
            return Result.refused("no app on this phone handles " + c.name);
        } catch (Exception e) {
            return Result.refused(c.name + " failed: " + e.getMessage());
        }
    }

    private static String arg(Call c, String name) {
        String v = c.args.get(name);
        return v == null ? "" : v.trim();
    }

    private static Result timer(Activity a, Call c) {
        double minutes;
        try {
            minutes = Double.parseDouble(arg(c, "minutes").replace(',', '.'));
        } catch (NumberFormatException e) {
            return Result.refused("the timer length is not a number");
        }
        if (!(minutes >= 0.1 && minutes <= 1440)) return Result.refused("a timer can be 0.1 to 1440 minutes");
        int seconds = (int) Math.round(minutes * 60);
        a.startActivity(new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false));
        String len = seconds % 60 == 0 ? (seconds / 60) + " min" : seconds + " s";
        return new Result("Opened the clock app with a " + len + " timer; the user starts it there.",
                "⏱ Timer " + len + ": opened Clock", false);
    }

    private static final Pattern HHMM = Pattern.compile("^(\\d{1,2})[:.](\\d{2})$");

    private static Result alarm(Activity a, Call c) {
        Matcher m = HHMM.matcher(arg(c, "time"));
        if (!m.matches()) return Result.refused("the alarm time is not HH:MM");
        int h = Integer.parseInt(m.group(1)), min = Integer.parseInt(m.group(2));
        if (h > 23 || min > 59) return Result.refused("the alarm time is not a time of day");
        a.startActivity(new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, h)
                .putExtra(AlarmClock.EXTRA_MINUTES, min)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false));
        String t = String.format(Locale.US, "%02d:%02d", h, min);
        return new Result("Opened the clock app with an alarm at " + t + "; the user saves it there.",
                "⏰ Alarm " + t + ": opened Clock", false);
    }

    static final int CALENDAR_REQUEST = 4711;
    /** The words a calendar line ends with when the event was added without the Calendar editor. */
    static final String EVENT_ADDED = "added to Calendar";

    /** What the voice says after add_event. */
    static String eventSpoken(Result r) {
        return r != null && r.shown != null && r.shown.endsWith(EVENT_ADDED) ? "Added to your calendar."
                : "Opened the calendar with the event. Save it there.";
    }

    private static boolean calendarAllowed(Activity a) {
        return a.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
                && a.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /** Adds the event to the primary visible calendar the user can write to (a Google one first). Returns its id or -1. */
    private static long insertEvent(Activity a, String title, long begin, long end) {
        android.content.ContentResolver cr = a.getContentResolver();
        long calendar = -1;
        int best = -1;
        String[] cols = {CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY,
                CalendarContract.Calendars.ACCOUNT_TYPE};
        try (android.database.Cursor q = cr.query(CalendarContract.Calendars.CONTENT_URI, cols,
                CalendarContract.Calendars.VISIBLE + "=1 AND " + CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + ">="
                        + CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR, null, null)) {
            while (q != null && q.moveToNext()) {
                int score = (q.getInt(1) == 1 ? 2 : 0) + ("com.google".equals(q.getString(2)) ? 1 : 0);
                if (score > best) {
                    best = score;
                    calendar = q.getLong(0);
                }
            }
        } catch (RuntimeException e) {
            return -1;
        }
        if (calendar < 0) return -1;
        android.content.ContentValues v = new android.content.ContentValues();
        v.put(CalendarContract.Events.CALENDAR_ID, calendar);
        v.put(CalendarContract.Events.TITLE, title);
        v.put(CalendarContract.Events.DTSTART, begin);
        v.put(CalendarContract.Events.DTEND, end);
        v.put(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().getID());
        try {
            Uri made = cr.insert(CalendarContract.Events.CONTENT_URI, v);
            return made == null ? -1 : android.content.ContentUris.parseId(made);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private static Result event(Activity a, Call c) {
        String title = arg(c, "title");
        if (title.isEmpty()) return Result.refused("the event has no title");
        Date start;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            f.setLenient(false);
            start = f.parse(arg(c, "start"));
        } catch (ParseException e) {
            return Result.refused("the start is not YYYY-MM-DD HH:MM");
        }
        int minutes = 60;
        if (!arg(c, "minutes").isEmpty()) {
            try {
                minutes = (int) Math.round(Double.parseDouble(arg(c, "minutes")));
            } catch (NumberFormatException ignored) {}
            if (minutes < 5 || minutes > 1440) minutes = 60;
        }
        String when = new SimpleDateFormat("EEE d MMM HH:mm", Locale.US).format(start);
        if (calendarAllowed(a)) {
            // a tester, 21 Dec 2026: "add directly". With calendar access the event goes straight into the main calendar.
            long id = insertEvent(a, title, start.getTime(), start.getTime() + minutes * 60_000L);
            if (id >= 0) {
                android.util.Log.i("TensorFold", "add_event: added directly to the calendar");
                return new Result("Added \"" + title + "\" at " + arg(c, "start") + " to the user's calendar. It is saved; do not ask "
                        + "the user to save it.", "📅 " + title + ", " + when + ": " + EVENT_ADDED, false);
            }
            android.util.Log.i("TensorFold", "add_event: no writable calendar, the Calendar editor opens instead");
        } else {
            android.util.Log.i("TensorFold", "add_event: no calendar access yet, asked for it; the Calendar editor opens this time");
            a.requestPermissions(new String[] {android.Manifest.permission.READ_CALENDAR,
                    android.Manifest.permission.WRITE_CALENDAR}, CALENDAR_REQUEST);
        }
        a.startActivity(new Intent(Intent.ACTION_INSERT)
                .setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.getTime())
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start.getTime() + minutes * 60_000L));
        return new Result("Opened the calendar with \"" + title + "\" at " + arg(c, "start") + "; the user saves it there.",
                "📅 " + title + ", " + when + ": opened Calendar", false);
    }

    private static final Pattern NUMBER = Pattern.compile("^\\+?[0-9 ()-]{3,}$");

    private static Result message(Activity a, Call c) {
        String to = arg(c, "to"), text = arg(c, "text");
        if (text.isEmpty()) return Result.refused("the message is empty");
        // A name is not looked up in the contacts (that needs the contacts permission); the user picks the person.
        boolean number = NUMBER.matcher(to).matches();
        Uri uri = Uri.parse("smsto:" + (number ? Uri.encode(to.replaceAll("[ ()-]", "")) : ""));
        a.startActivity(new Intent(Intent.ACTION_SENDTO, uri).putExtra("sms_body", text));
        return new Result("Opened Messages with the text" + (number ? " to " + to : "; the user picks " + to) + " and taps Send.",
                "💬 Message" + (to.isEmpty() ? "" : " to " + to) + ": opened Messages" + (number ? "" : ", pick the person there"), false);
    }

    // Notes: a JSON array of {"t": text, "at": millis} in the app's own files folder.

    private static File notesFile(Activity a) {
        return new File(a.getFilesDir(), "notes.json");
    }

    private static JSONArray loadNotes(Activity a) {
        try {
            return readNotes(a);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    /** The saved notes for NotesMemory: ids from 1 in file order, told = when saved. Empty when there are none. */
    static List<NotesMemory.Note> notesForLookup(Activity a) {
        JSONArray arr = loadNotes(a);
        List<NotesMemory.Note> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !o.optString("t").trim().isEmpty()) {
                out.add(new NotesMemory.Note(i + 1, o.optString("t"), o.optLong("at")));
            }
        }
        return out;
    }

    /** Throws when the file exists but cannot be read or parsed; an absent file is an empty list. */
    private static JSONArray readNotes(Activity a) throws Exception {
        File f = notesFile(a);
        if (!f.exists()) return new JSONArray();
        return new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    private static Result saveNote(Activity a, Call c) throws Exception {
        String text = arg(c, "text");
        if (text.isEmpty()) return Result.refused("the note is empty");
        JSONArray notes;
        String keptAs = null;
        try {
            notes = readNotes(a);
        } catch (Exception e) {
            // Unreadable or damaged: keep the old file aside instead of writing over it.
            File aside = new File(a.getFilesDir(), "notes-damaged-" + System.currentTimeMillis() + ".json");
            if (!notesFile(a).renameTo(aside)) throw new IllegalStateException("the notes file can't be read and could not be kept aside");
            keptAs = aside.getName();
            notes = new JSONArray();
        }
        notes.put(new JSONObject().put("t", text).put("at", System.currentTimeMillis()));
        File tmp = new File(a.getFilesDir(), "notes.json.tmp");
        Files.write(tmp.toPath(), notes.toString().getBytes(StandardCharsets.UTF_8));
        if (!tmp.renameTo(notesFile(a))) throw new IllegalStateException("could not write the notes file");
        if (keptAs != null) {
            return new Result("Saved. The old notes file could not be read; it was kept as " + keptAs + ".",
                    "📝 Saved: " + text + " (old notes file was damaged, kept as " + keptAs + ")", false);
        }
        return new Result("Saved.", "📝 Saved: " + text, false);
    }

    private static Set<String> words(String s) {
        Set<String> out = new HashSet<>();
        for (String w : s.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() >= 3) out.add(w.length() > 5 ? w.substring(0, 5) : w);
        }
        return out;
    }

    private static Result searchNotes(Activity a, Call c) throws JSONException {
        JSONArray notes = loadNotes(a);
        Set<String> q = words(arg(c, "query"));
        List<String> hits = new ArrayList<>();
        for (int i = notes.length() - 1; i >= 0 && hits.size() < 5; i--) {
            String t = notes.getJSONObject(i).optString("t");
            Set<String> w = words(t);
            w.retainAll(q);
            if (!w.isEmpty() || q.isEmpty()) hits.add(t);
        }
        if (hits.isEmpty()) return new Result("No saved note matches.", "🔎 Notes: nothing found", true);
        StringBuilder sb = new StringBuilder("Saved notes:");
        for (String h : hits) sb.append("\n- ").append(h);
        return new Result(sb.toString(), "🔎 Notes: " + hits.size() + " found", true);
    }
}
