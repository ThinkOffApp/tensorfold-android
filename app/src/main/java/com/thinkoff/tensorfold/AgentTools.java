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
import java.util.Arrays;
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

    /** With {@code webSearch} (only while the user has saved a search key, or turned on the built-in search) the list gains web_search. */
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
        return systemBlock(now, webSearch, phoneLines, gmail, calendar, drive, outlook, slack, false);
    }

    static String systemBlock(Date now, boolean webSearch, String phoneLines, boolean gmail, boolean calendar, boolean drive,
                              boolean outlook, boolean slack, boolean pendant) {
        return systemBlock(now, webSearch, phoneLines, gmail, calendar, drive, outlook, slack, pendant, false);
    }

    /** {@code calls}: this is a phone, in a private chat, so the list gains call_contact. */
    static String systemBlock(Date now, boolean webSearch, String phoneLines, boolean gmail, boolean calendar, boolean drive,
                              boolean outlook, boolean slack, boolean pendant, boolean calls) {
        return systemBlock(now, webSearch, phoneLines, gmail, calendar, drive, outlook, slack, pendant, calls, true);
    }

    /** {@code slackSearch}: this build may search and read Slack, not only send. */
    static String systemBlock(Date now, boolean webSearch, String phoneLines, boolean gmail, boolean calendar, boolean drive,
                              boolean outlook, boolean slack, boolean pendant, boolean calls, boolean slackSearch) {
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
                + (calls ? CallCore.TOOL_LINE : "")
                + (GroupEdition.OFFERED ? "\nwhere_am_i: none (this phone's place and surroundings now: city, altitude, air pressure, light, "
                + "battery; for any question about where it is or what is around it)" : "")
                + (webSearch ? "\nweb_search: query (internet, for news or facts you may not know)\n"
                        + "market_quote: symbol (live price now: index, stock, crypto, currency, e.g. Nasdaq, AAPL, bitcoin)\n"
                        + "These two go online: use them for anything current; never say you are offline." : "")
                + (slack ? SlackCore.tools(slackSearch) : "")
                + (gmail ? GmailCore.TOOL_LINES : "")
                + (calendar ? CalendarCore.TOOL_LINES : "")
                + (drive ? DriveCore.TOOL_LINES : "")
                + (outlook ? OutlookCore.TOOL_LINES : "")
                + (pendant ? PendantHIDCore.TOOL_LINES : "")
                + (phoneLines == null ? "" : phoneLines);
    }

    /**
     * The native chat template supplies the tool call format. Only add the other available tools here.
     */
    static String systemBlockOpenMcp(Date now, boolean webSearch, String phoneLines, boolean gmail, boolean calendar,
            boolean drive, boolean outlook, boolean slack) {
        return systemBlockOpenMcp(now, webSearch, phoneLines, gmail, calendar, drive, outlook, slack, false, false);
    }

    static String systemBlockOpenMcp(Date now, boolean webSearch, String phoneLines, boolean gmail, boolean calendar,
            boolean drive, boolean outlook, boolean slack, boolean pendant, boolean calls) {
        return systemBlockOpenMcp(now, webSearch, phoneLines, gmail, calendar, drive, outlook, slack, pendant, calls, true);
    }

    static String systemBlockOpenMcp(Date now, boolean webSearch, String phoneLines, boolean gmail, boolean calendar,
            boolean drive, boolean outlook, boolean slack, boolean pendant, boolean calls, boolean slackSearch) {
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
                + (slack ? SlackCore.tools(slackSearch) : "")
                + (gmail ? GmailCore.TOOL_LINES : "")
                + (calendar ? CalendarCore.TOOL_LINES : "")
                + (drive ? DriveCore.TOOL_LINES : "")
                + (outlook ? OutlookCore.TOOL_LINES : "")
                + (pendant ? PendantHIDCore.TOOL_LINES : "")
                + (calls ? CallCore.TOOL_LINE : "")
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
            if (args.isEmpty()) looseArgs(realName(m.group(1), m.group(2)), m.group(2), args);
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
            if (args.isEmpty()) looseArgs(eq.group(1), eq.group(2), args);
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
            looseArgs(tag.group(1), tag.group(2), args);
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
     * as the whole reply or (with the tag) its last part. a tester saw it as "code output" on the Duo, 20 Dec 2026.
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
        jsonArgs(m.group(2), m.group(3), args);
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
            "where_am_i", "call_contact", "gmail_search", "gmail_read", "calendar_events", "calendar_read", "drive_search", "drive_read",
            "outlook_search", "outlook_read", "outlook_calendar", "slack_search", "slack_read", "slack_send", "phone_control", "open_app",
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
    /** The tools' own argument names: only these are read without quotes (start: "..."). */
    private static final String ARG_NAMES = "to|text|title|start|minutes|time|query|q|name|id|days|symbol|channel|action";
    /**
     * One argument of a JSON object. The text ends at the quote before the next argument or the object's end, so
     * "Anna said \"yes\" to the plan" is read whole, also when the model forgot the backslashes. The next argument may come
     * after a comma, a semicolon or only a line break. Read from the words, not with JSONObject: Android's turns an
     * unquoted 0401234567 into another number.
     */
    private static Pattern jsonPair(String names) {
        return Pattern.compile("(?:\"([A-Za-z_]+)\"|(?<![\\w\"\\\\])(" + names + "))\\s*:\\s*(?:\"([^\"\\\\]*(?:(?:\\\\."
            + "|\"(?!\\s*(?:,\\s*\"[^\"]*\"\\s*:|;?\\s*\"[A-Za-z_]+\"\\s*:|[,;]?\\s*" + names + "\\s*:\\s*\"|\\s*[,;\\n]\\s*" + names
            + "\\s*:\\s*[0-9]|[,;]?\\s*\\}|[,;]?\\s*\\z)))[^\"\\\\]*)*)\""
            // Without quotes, up to the comma, the line's end or the next argument: 07:30, 2026-12-25 10:00.
            + "|([-+]?[0-9.](?:(?!\\s+[A-Za-z_]+\\s*:)[^,;\\}\\n\"])*|true|false))", Pattern.DOTALL);
    }
    private static final Pattern MINUTES = Pattern.compile("^([-+]?[0-9.]+)\\s*min(?:ute)?s?\\.?$", Pattern.CASE_INSENSITIVE);

    /**
     * The arguments without quotes around their names that {@code tool} can still get. A note has only its text, so in
     * {"text": "Film "Dune", time: 20:00, hall 3"} "time:" belongs to the text.
     */
    private static String openNames(String tool, Set<String> set) {
        String all;
        switch (tool) {
            case "save_note": all = "text"; break;
            case "send_message": all = "to|text"; break;
            case "slack_send": all = "channel|text"; break;
            case "add_event": all = "title|start|minutes"; break;
            default: all = ARG_NAMES;
        }
        StringBuilder out = new StringBuilder();
        for (String name : all.split("\\|")) if (!set.contains(name)) out.append(out.length() == 0 ? "" : "|").append(name);
        return out.length() == 0 ? "(?:\\zx)" : "(?:" + out + ")";
    }

    private static void jsonArgs(String tool, String body, Map<String, String> args) {
        int at = 0;
        while (true) {
            Matcher j = jsonPair(openNames(tool, args.keySet())).matcher(body);
            if (!j.find(at)) return;
            at = j.end();
            String key = j.group(1) != null ? j.group(1) : j.group(2);
            // "to:"Anna" invoice" for gmail_search: that is Gmail's own word in the query, not an argument.
            if (j.group(1) == null && tool.endsWith("_search") && !key.startsWith("q")) continue;
            String value = j.group(3) != null ? unescape(j.group(3)).trim() : j.group(4).trim();
            if (key.equals("minutes")) value = MINUTES.matcher(value).replaceAll("$1");
            args.put(key, value);
        }
    }

    /** A JSON string's codes as the letters they stand for: \" \n \u00e4. */
    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 == s.length()) {
                out.append(c);
                continue;
            }
            char e = s.charAt(++i);
            if (e == 'u' && s.length() - i > 4 && s.substring(i + 1, i + 5).matches("[0-9a-fA-F]{4}")) {
                out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                i += 4;
            } else if (e == '"' || e == '\\' || e == '/') {
                out.append(e);
            } else {
                int k = "ntrbf".indexOf(e);
                if (k >= 0) out.append("\n\t\r\b\f".charAt(k));
                else out.append(c).append(e);
            }
        }
        return out.toString();
    }

    /**
     * A call whose arguments are not in the strict form: a <parameter=...> without its closing tag, or a JSON object.
     * On the Fold8 (18 Dec 2026) Qwen4 sent "tap" eleven times with arguments the strict form missed, so each came back
     * "needs the id" and the run spent minutes repeating it. What still cannot be read is kept as "_raw", for the log.
     */
    /**
     * A last parameter left open after closed ones: "<parameter=channel>#team</parameter><parameter=text>Heads up
     * ...</tool_call>" lost the text and the Slack send failed (Qwen4, a reviewer's replay, 20 Dec 2026). The closed ones
     * stay as read.
     */
    static void openTail(String body, Map<String, String> args) {
        Matcher p = LOOSE_PARAM.matcher(body);
        while (p.find()) {
            String v = p.group(2).trim();
            if (!args.containsKey(p.group(1)) && !v.isEmpty()) args.put(p.group(1), v);
        }
    }

    static void looseArgs(String tool, String body, Map<String, String> args) {
        Matcher p = LOOSE_PARAM.matcher(body);
        while (p.find()) if (!p.group(2).trim().isEmpty()) args.put(p.group(1), p.group(2).trim());
        if (!args.isEmpty()) return;
        jsonArgs(tool, body, args);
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

    /** Where a call starts in a reply still being written, or -1. What is visible does not grow after that. */
    static int callAt(String partial) {
        Matcher m = CALL_START.matcher(partial);
        while (m.find()) if (!insideFence(partial, m.start())) return m.start();
        return -1;
    }

    /** What to show (and speak) while a reply streams: everything before a call starts. */
    static String visible(String partial) { return visible(partial, false); }

    /** finished: the reply will not grow, so a last word that only begins like a mark ("Beef", "function") is a word. */
    static String visible(String partial, boolean finished) {
        int call = callAt(partial), cut = call < 0 ? partial.length() : call;
        // A half-written mark at the very end ("<func", "function=set_ti") is not shown either.
        if (!insideFence(partial, partial.length())) for (String mark : new String[]{"<tool_call>", "<function=", "function="}) {
            for (int len = Math.min(mark.length() + 24, partial.length()); len > 0; len--) {
                String tail = partial.substring(partial.length() - len);
                boolean partialMark = mark.startsWith(tail)
                        || (tail.startsWith(mark) && tail.substring(mark.length()).matches("[A-Za-z_]*"));
                if (partialMark && (!finished || tail.indexOf('=') > 0 || tail.startsWith("<") && len > 1)) {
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
            Pattern.compile("\\b(i've|i have|i just)\\s+(also\\s+|now\\s+)?(set(?!\\s+aside\\b|\\s+(?:an?|the)\\s+(?:\\p{L}+\\s+){0,3}(?:tone\\b|(?:mood|scene|stage|pace)\\b(?!\\s+to\\b)))"
                    + "|saved|noted|scheduled|added|jotted|recorded|stored|sent|texted|messaged|called|phoned|dialed|dialled"
                    + "|(started|created)\\b[^.!?]{0,40}\\b(timer|alarm|reminder|note|event|appointment|meeting|message))\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(i'm|i am)\\s+(now\\s+)?(calling|phoning|dialing|dialling)\\b", Pattern.CASE_INSENSITIVE),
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

    /** A sentence that asks about something and asks for nothing to be done ("how do I set a timer?"). */
    private static final Pattern ASKS_ABOUT = Pattern.compile("^\\s*(?:(?:and|ok|okay|so|but|also)[, ]+)*(?:how (?:do|does|did|can|could|would|should|to|is|are|many|much|long)\\b"
            + "|what(?:['\u2019]s| is| are| was| were| does| do| did| will| happens| time| kind)\\b|(?:when|where|who|which|why)\\b"
            + "|(?:is|are|was|were)\\b(?! (?:it|there) (?:possible|ok|okay|a way|any way)\\b| you able\\b)|(?:does|did|do i|have i|have you|has|am i)\\b"
            + "|explain|describe|tell me (?:about|a|how|what|why)\\b)", Pattern.CASE_INSENSITIVE);
    /** The request's parts: "What's the weather tomorrow, and set an alarm for 7" asks about one thing and for another. */
    private static final Pattern PARTS = Pattern.compile(",\\s*(?:and\\s+|then\\s+|if (?:so|yes|it (?:is|does))\\s+)*(?=(?:please\\s+)?(?:set|add|put|save|send|text|message|tell|remind|wake|start|schedule|note|write down)\\b)"
            + "|\\s+(?:and|then)\\s+(?=(?:please\\s+)?(?:set|add|put|save|send|text|message|remind|wake)\\b)", Pattern.CASE_INSENSITIVE);
    /** "Did you add it?", "Is it in my calendar?": a true "Yes, I've added it" is about an earlier turn. Told to make the call,
     *  the model saved the event a second time. */
    private static final Pattern ASKS_IF_DONE = Pattern.compile("^\\s*(?:(?:and|ok|okay|so|but|also|wait|sorry)[, ]+)*(?:(?:did|have) you\\b"
            + "|(?:is|was|are|were|has|have|did)\\s+(?:it|that|this|they|these|those|the|my)\\b[^.!?]*\\b(?:in|on|added|saved|set|sent|scheduled|done|there|go through|work(?:ed)?)\\b)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HOW_TO = Pattern.compile("^\\s*(?:how\\b|explain\\b|describe\\b|(?:tell|show) me how\\b|what happens\\b)", Pattern.CASE_INSENSITIVE);
    /** Somebody a message goes to: "ask my wife if she is home". */
    private static final String PERSON = "(?:boss|wife|husband|mom|mum|mother|dad|father|son|daughter|brother|sister|kids?|children|parents?|uncle|aunt|cousin|grand\\p{L}+|landlord|landlady"
            + "|neighbou?rs?|doctor|dentist|teacher|coach|team|friends?|colleagues?|manager|partner|girlfriend|boyfriend|family|office|school|clients?|customers?|roommate|flatmate|plumber)";
    /** The request asks for something a tool does: a timer, an alarm, a reminder, a note, an event, a message. */
    private static final Pattern ASKS_ACTION = Pattern.compile("\\b(?:timer|alarm|wake me|remind|reminder|remember|don['\u2019]?t forget|jot|write (?:(?:this|that|it) )?down"
            + "|note (?:this|that|it|down|to)|(?:make|take|add|save|write|keep) [^.!?]{0,20}\\bnotes?|(?:save|store|log) (?:this|that|it|my|the)|save a"
            + "|keep (?:this|that|it|my)(?! (?:\\p{L}+ )?(?:short|shorter|simple|brief|formal|informal|casual|friendly|polite|light|tone|style|text|answer)\\b)"
            + "|keep the (?:\\p{L}+ ){0,3}(?:code|number|password|pin|address|date|\\d{2,})"
            + "|keep (?:track|in mind|a (?:note|record|list))|(?<!\\bi can )(?<!\\bi could )(?<!\\bi will )(?<!\\bi should )send"
            + "|tell (?!(?:me|us|a|an|another|more|some|the|\\p{L}+['\u2019]s)\\b)"
            + "|tell the " + PERSON + " (?!an? |about )|(?:reply|respond|write) to (?:my|our|the) (?:\\p{L}+ )?" + PERSON + "|ask (?:my|our|the) (?:\\p{L}+ )?" + PERSON
            + "|(?:plan|make|create|arrange) (?:(?:an?|the|my|our|us|me|new|quick|team) ){0,2}(?:breakfast|brunch|lunch|dinner|supper|drinks|coffee|call|date|visit|entry)\\b(?! (?:ideas?|menu|recipes?|plan|for \\d))[^.!?]{0,60}\\bat \\d+"
            + "|keep [^.!?]{0,40}\\b(?:on|in) (?:my|the|our) (?:\\p{L}+ ){0,2}list"
            + "|tell the (?!(?:difference|story|tale|truth|joke|history)\\b)(?:\\p{L}+ ){1,2}(?:that|to|i|i['\u2019]m|we|we['\u2019]re|he|she|my|our)|let \\p{L}+(?: \\p{L}+)? know"
            + "|(?:add|put|save|book|plan|schedule|create|make|set)\\b[^.!?]{0,60}\\b(?:calendar|appointment|event|meeting|(?:to|on|in) (?:my|the|our) (?:\\p{L}+ ){0,2}list)"
            + "|(?:add|put|save|book|(?<!\\b(?:a|my|the|our) )schedule|set)\\b[^.!?]{0,60}\\bat \\d+"
            // The voice, Canvas, a saved place (the model has no tool for these, so "I've set it" is never true) and a message to
            // somebody by name.
            + "|(?:set|change|switch|turn|use)\\b[^.!?]{0,30}\\b(?:voice(?! to (?:the )?(?:passive|active|first|second|third)\\b)|canvas (?:mode )?(?:to )?(?:on|off)|mood (?:to|on|off))|(?:turn|switch) (?:on|off) (?:the |my )?canvas|speak (?:slower|faster|louder|aloud|out loud)"
            + "|turn (?:on|off) speech|mark (?:this|that|my|the) (?:place|spot|location)|parked"
            + "|(?:reply|respond|write) to (?!(?:this|that|these|those|the|my|a|an|it|me|us|all|everyone)\\b)\\p{L}+|reply (?:him|her|them)"
            + "|ask (?!(?:me|us|for|about|a|an|the|this|that|yourself|questions?)\\b)\\p{L}+ (?:if|whether|when|what|where|how|why|to|for|about))\\b"
            + "|^\\s*(?:(?:please|ok|okay|and|now|can you|could you)[, ]+)*(?:text|message|e-?mail|sms|schedule|book|save|note|log|store)\\b", Pattern.CASE_INSENSITIVE);
    private static final String DID = "\\b(?:i['\u2019]ve|i have|i just)\\s+(?:(?:also|now|just|already)\\s+)*";
    /** "I've set an alarm for 7", "I've added milk to your shopping list": whatever was asked, only a tool does that. Not a
     *  "timer app", nor "a button to the timer". */
    private static final Pattern CLAIMED_THING = Pattern.compile(DID + "(?:set|scheduled|started|created|added|saved)\\s+(?:(?!\\b(?:to|about|with|where|when|that|for|in|of|on|around|into)\\b)[^.!?]){0,40}"
            + "\\b(?:timer|alarm|reminder)s?\\b(?!\\s+(?:app|page|button|component|function|class|widget|code|feature|screen|script|section|scene|design|game|program))"
            + "|" + DID + "(?:added|saved|put|scheduled|noted|set|created)\\b[^.!?]{0,60}\\b(?:(?:to|in|on) your (?:\\p{L}+ ){0,3}(?:calendar|reminders?|notes?|list|schedule|agenda)|(?:to|in|on) the calendar)\\b", Pattern.CASE_INSENSITIVE);
    private static final String SOME_DAY = "(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day|today|tonight|tomorrow|next (?:week|month)|(?:the )?\\d+(?:st|nd|rd|th|am|pm)?|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*)\\b";
    /** "I've sent Anna a message", "I've set the voice to male", "I've saved this place", "I've added your dentist appointment
     *  for Friday": never true without a tool either, unless the request is for a text or a program. */
    private static final Pattern CLAIMED_DEED = Pattern.compile(DID + "(?:sent (?!(?:you|me|us)\\b)(?:\\p{L}+ ){1,3}(?:an? |the |your )(?:message|text|reply)|sent (?:an? |the |your )(?:message|text|reply) to)\\b"
            + "|" + DID + "(?:messaged|texted) (?!(?:you|me|us)\\b)\\p{L}"
            + "|" + DID + "set (?:the |my |your )?(?:voice (?!to (?:the )?(?:passive|active|first|second|third)\\b)to|canvas (?:mode )?(?:to )?(?:on|off)|mood to|speech (?:to )?(?:on|off))\\b"
            + "|" + DID + "(?:saved|noted|stored|recorded) (?:this|your|the) (?:\\p{L}+ )?(?:place|location|spot)\\b"
            + "|" + DID + "(?:added|scheduled|saved|noted|set) (?:up )?(?:your|the|an?)\\b[^.!?]{0,40}\\b(?:appointment|meeting|event|visit)\\b[^.!?]{0,30}\\b(?:for|on|at) " + SOME_DAY, Pattern.CASE_INSENSITIVE);
    /** A plan is a text too: "plan my wedding", "make a weekly plan". Not "plan dinner with Anna at 7". */
    private static final String A_PLAN = "(?<!\\bto )plan (?:(?:an?|my|our|the|us|me|for|out|\\d+|two|three|four|five|six|seven|ten|next|perfect|nice|long|romantic|birthday|team|summer|winter) ){0,4}"
            + "(?:days?|trip|week|weekend|month|year|wedding|party|holidays?|vacation|honeymoon|route|menu|meals|tour|offsite|conference|birthday|evening|night|journey)"
            + "|(?<!\\bto )(?:make|create|write|give|draw up|prepare|build|need|want|suggest)\\b(?:(?!\\b(?:to|on|in|into) (?:my|the|our)\\b)[^.!?]){0,40}\\b(?:plan|agenda|schedule|timetable|programme|outline|checklist)";
    private static final Pattern ASKS_PLAN = Pattern.compile("\\b(?:" + A_PLAN + ")\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAN_AND_DO = Pattern.compile("\\b(?:calendar|remind\\p{L}*|alarm|timer|send|tell|message|text|notes?|list)\\b", Pattern.CASE_INSENSITIVE);
    // "Write a message to Anna that I'm late" is a message to send, not a text to show.
    private static final Pattern ASKS_TEXT = Pattern.compile("\\b(?:(?:re)?write (?!to\\b|(?:(?:an?|the|another|my|quick|short|new|text) ){0,3}(?:message|text|sms|e-?mail|reply) to\\b"
            + "|(?:(?-i:\\p{Lu})\\p{L}+|him|her|them|(?:my|our|the) " + PERSON + ") (?:(?:an?|quick|short) ){0,2}(?:message|text|sms|e-?mail)\\b)|rephrase|reword|edit|draft|compose|translate|story|poem|scene|chapter"
            + "|verse|paragraph|sentence|essay|dialogue|itinerary|ideas?|examples?|correct (?:this|that|my|the)|table"
            + "|in (?:english|german|finnish|swedish|french|spanish|italian|portuguese|dutch|danish|norwegian|polish|turkish|russian|chinese|japanese|korean|arabic)|" + A_PLAN + ")\\b", Pattern.CASE_INSENSITIVE);
    /** Words in quotation marks in a reply. */
    private static final Pattern QUOTED = Pattern.compile("\"[^\"\\n]{1,300}\"|\u201c[^\u201d\\n]{1,300}\u201d|\u201e[^\u201c\u201d\\n]{1,300}[\u201c\u201d]|\u00ab[^\u00bb\\n]{1,300}\u00bb"
            + "|(?<![\\p{L}\\d])['\u2018](?:[^'\u2019\\n]|['\u2019](?=\\p{L})){1,300}['\u2019](?!\\p{L})");
    /** A quoted "I have sent Anna a message" is an example or somebody's words, no claim. */
    private static String withoutQuotedClaims(String reply) {
        Matcher m = QUOTED.matcher(reply);
        StringBuilder out = new StringBuilder();
        int at = 0;
        while (m.find()) {
            // All of the reply in quotation marks is the reply itself.
            if (!claimsAction(m.group()) || m.group().length() == reply.trim().length()) continue;
            out.append(reply, at, m.start()).append("\"\"");
            at = m.end();
        }
        return at == 0 ? reply : out.append(reply, at, reply.length()).toString();
    }
    /** "Your alarm is set for 7:00", "Done. The reminder has been set." */
    private static final Pattern THING_IS_SET = Pattern.compile("\\b(?:your|the)\\b[^.!?]{0,40}\\b(?:timer|alarm|reminder|calendar)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern I_DID = Pattern.compile(DID, Pattern.CASE_INSENSITIVE);
    private static final Pattern I_ADDED = Pattern.compile(DID + "added\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern I_MADE = Pattern.compile(DID + "(?:added|set|created|started|scheduled)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DATED_THING = Pattern.compile("\\b(?:calendar|reminder|notes?|event|appointment|meeting|(?:to|on|in) my (?:\\p{L}+ ){0,2}list)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern AT_A_TIME = Pattern.compile("\\bat \\d", Pattern.CASE_INSENSITIVE);
    /** Parts of a text, a page or a program: written in the answer, no tool needed. */
    private static final Pattern WRITTEN_THING = Pattern.compile("\\b(?:scene|story|poem|chapter|verse|paragraph|sentence|line|section|joke|greeting|dialogue|character|detail|example|bullet"
            + "|row|column|heading|slide|button|function|feature|component|widget|page|website|app|script|code|program|game|style)s?\\b(?!\\s+(?:review|team|meeting|call)\\b)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INTO_TEXT = Pattern.compile("\\b(?:to|in|into) (?:the|my|this|that) (?:story|poem|scene|chapter|paragraph|essay|text|letter|article|script|dialogue|page|table|game|itinerary)\\b", Pattern.CASE_INSENSITIVE);

    /**
     * The reply claims an action the user asked for. "I've added more detail to the second paragraph" about a story is
     * a plain answer: it got "Not done yet: no tool ran" under it and two more replies.
     */
    static boolean claimsAction(String request, String reply) { return claimsAction(request, reply, false); }

    /** {@code lookedUp}: a look-up ran for this request, so "the meeting is scheduled for 10" may be what it found. */
    static boolean claimsAction(String request, String reply, boolean lookedUp) {
        if (request == null || !claimsAction(reply)) return false;
        reply = withoutQuotedClaims(reply);
        boolean onlyAbout = true, asks = false;
        for (String sentence : request.split("[.!?;\\n]+")) {
            // "How do I open Clock and set a timer?" is one question.
            for (String part : HOW_TO.matcher(sentence).find() ? new String[] {sentence} : PARTS.split(sentence)) {
                if (part.trim().isEmpty() || ASKS_ABOUT.matcher(part).find()) continue;
                onlyAbout = false;
                asks |= ASKS_ACTION.matcher(part).find();
            }
        }
        if (onlyAbout && ASKS_IF_DONE.matcher(request).find()) return false;
        boolean code = reply.contains("```") && BridgesCore.asksForCode(request), writing = ASKS_TEXT.matcher(request).find();
        boolean plan = ASKS_PLAN.matcher(request).find() && !PLAN_AND_DO.matcher(request).find();
        for (String s : reply.split("(?<=[.!?])\\s+|\\n")) {
            if (!claimsAction(s) || code && I_MADE.matcher(s).find()) continue;
            if (CLAIMED_THING.matcher(s).find()) return true;
            // "Did you add the dentist?" may be answered with a true "Yes, I've added it", from an earlier turn.
            if (!onlyAbout && !code && !writing && CLAIMED_DEED.matcher(s).find()) return true;
            if (plan && I_MADE.matcher(s).find()) continue;
            boolean mine = I_DID.matcher(s).find();
            if (onlyAbout || lookedUp && !mine && !asks) continue;
            if (!mine && THING_IS_SET.matcher(s).find()) return true;
            if (!asks || lookedUp && !mine) continue;
            if (I_MADE.matcher(s).find() && (WRITTEN_THING.matcher(s).find() || INTO_TEXT.matcher(request).find())) continue;
            if (I_ADDED.matcher(s).find() && !DATED_THING.matcher(s).find() && !DATED_THING.matcher(request).find()
                    && !AT_A_TIME.matcher(request).find()) continue;
            return true;
        }
        return false;
    }

    private static final java.util.Set<String> LOOK_UPS = new java.util.HashSet<>(java.util.Arrays.asList("web_search", "market_quote",
            "where_am_i", "search_notes", "gmail_search", "gmail_read", "slack_search", "slack_read", "calendar_events", "calendar_read",
            "drive_search", "drive_read", "outlook_search", "outlook_read", "outlook_calendar"));
    /** Of the calls run for a request ("name|arguments"), one did something: a look-up sets no alarm. */
    static boolean anyAction(java.util.List<String> calls) {
        for (String c : calls) if (!LOOK_UPS.contains(c.substring(0, Math.max(0, c.indexOf('|'))))) return true;
        return false;
    }

    /** Sent as a user turn, unseen, after such a reply. On the iPhone the model then made the call it had claimed. */
    static final String ANSWER_NOW = "[App] You already have that tool's result above. Answer the user now from it, in plain words. Do not call a tool.";
    static final String NUDGE = "[App] No tool was called, so nothing has been done yet. Call the tool now for what you just said you did."
            + " Reply only with the call, in this form:\n" + BridgesCore.CALL_FORM;

    /**
     * Go after the user's words, unseen, when they ask for one of the phone's own tools: SURE_HINT with a plain order
     * ("Set a timer for 3 minutes"), CALL_HINT when the words only hint at one. With the tool list alone Qwen4 answered 7 of
     * 16 such requests in words ("I've set a timer for 10 minutes", nothing set) and wrote 3 calls in odd forms (Mac,
     * 24 Dec 2026). SURE_HINT: 19 of 20 orders called the tool in English, Finnish and German. CALL_HINT: 9 of 10 English,
     * 10 of 12 others, and plain questions stayed words. An "if ..., reply only with the call" first gave 3 of 8.
     */
    static final String CALL_HINT = "\n\n[App: if this only asks a question or wants a text, just answer it. If it asks for a timer, an alarm, a note, an event or a message, it needs a tool: reply only with the call, in this form:\n"
            + BridgesCore.CALL_FORM + "]";
    static final String SURE_HINT = "\n\nThis needs a tool. Reply only with the call, in this form:\n" + BridgesCore.CALL_FORM;

    private static final Pattern SURE = Pattern.compile("^\\s*(?:(?:please|hey|ok|okay|qwen|now|and|so|then|bitte|ole hyv[\u00e4a]|(?:can|could|will|would) you)[,!. ]+)*(?:(?:set|start|put|make|create|add) (?:(?:me|up|an?|the|my|another|new) ){0,3}(?:[\\p{L}\\d:.,-]+ ){0,3}(?:timer|alarm|reminder)(?!\\p{L})|(?:timer|alarm) (?:for |at |in )?\\d|wake me|remind me (?:to|about|that|at|in|on|tomorrow|tonight|every)|remember (?:that|to|my|our)(?!\\p{L})|(?:make a )?note (?:that|down|to self)|don['\u2019]?t (?:let me )?forget (?:that|to|my)|(?:save|add|make|take|write) (?:(?:a|this|that|it|as|to|in|my|the|new) ){0,3}notes?(?!\\p{L}| about)|(?:text|message|sms) (?!me|us|about|of|for|with|size)\\p{L}+(?::| (?:that|to|and|saying|i['\u2019]?m|i will|i['\u2019]ll|we))|jot (?:down|this|that|it)|send (?:an? |the )?(?:text|message|sms) to |(?:add|put) [^?]{1,80} (?:to|in|on|into) (?:my|the|our) calendar|(?:laita|aseta|k[\u00e4a]ynnist[\u00e4a]|pist[\u00e4a]) (?:\\p{L}+ ){0,2}(?:ajasti|her[\u00e4a]tys)\\p{L}*|her[\u00e4a]t[\u00e4a] minut|muistuta minua|muista,? ett[\u00e4a]|merkitse muistiin|l[\u00e4a]het[\u00e4a] \\p{L}+ (?:teksti)?viesti|(?:ajastin|her[\u00e4a]tys) (?:kello |klo )?\\d|stelle? (?:\\p{L}+ ){0,3}(?:timer|wecker)(?!\\p{L})|weck(?:e)? mich|erinnere? mich|merke? dir|notiere?(?!\\p{L})|schick(?:e)? \\p{L}+ (?:eine )?nachricht|schreib(?:e)? \\p{L}+,? dass)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** The hint for this request, "" for an ordinary one. A question ("...?") is never taken for a plain order. */
    static String callHint(String request) {
        if (!mayAskTool(request)) return "";
        return SURE.matcher(request).find() && !request.trim().endsWith("?") ? SURE_HINT : CALL_HINT;
    }

    private static final Pattern MAY_ASK = Pattern.compile("(?<!\\p{L})(?:timers?|alarms?|wake|remind(?:er|ers)?|remember|forget|notes?|jot|calendar|appointments?|events?|meetings?|schedule"
            + "|texts?|messages?|sms|send|save|book|tell(?! (?:me|us)(?!\\p{L}))"
            // Finnish, with and without the dots, and German
            + "|ajasti\\p{L}*|her[\u00e4a]t\\p{L}*|muist(?!o)\\p{L}*|viesti\\p{L}*|kalenteri\\p{L}*|l[\u00e4a]het[\u00e4a]\\p{L}*|tallenna\\p{L}*|merkitse\\p{L}*|kerro(?! (?:minulle|mulle|meille)(?!\\p{L}))"
            + "|weck\\p{L}*|aufwecken|erinner\\p{L}*|merke? dir|notier\\p{L}*|notiz\\p{L}*|termine?|nachricht(?:en)?|kalender|schick\\p{L}*|sende?|speicher[en]?)(?!\\p{L})", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** The request may be for a timer, an alarm, a note, an event or a message: {@link #CALL_HINT} goes with it. */
    static boolean mayAskTool(String request) {
        return request != null && (MAY_ASK.matcher(request).find() || ASKS_ACTION.matcher(request).find());
    }

    static final class Result {
        /** The tool message the model reads. */
        final String forModel;
        /** The line the user sees under the reply. */
        final String shown;
        /** The model must read the result and answer (a lookup). */
        final boolean answer;
        /** What the saved chat keeps in place of {@link #forModel}; null: the same text (all but the built-in web search). */
        final String kept;
        /** Not done, and Premium would do it: the chat opens the Premium screen. */
        final boolean premium;

        Result(String forModel, String shown, boolean answer) {
            this(forModel, shown, answer, null, false);
        }

        Result(String forModel, String shown, boolean answer, String kept, boolean premium) {
            this.forModel = forModel;
            this.shown = shown;
            this.answer = answer;
            this.kept = kept;
            this.premium = premium;
        }

        boolean failed() { return forModel.startsWith("Not done: "); }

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
                case "web_search": return Result.refused(WebSearch.key(a) == null ? "web search needs your own key. Add one in Settings, under web search" : "web search is not available right now");
                case "market_quote": return Result.refused(WebSearch.key(a) == null ? "live quotes need a web search key. Add one in Settings, under web search" : "live quotes are not available right now");
                // Gmail goes over the network too: ChatActivity runs it on the same thread (GmailTools.run).
                case "slack_search": case "slack_read": return Result.refused("Slack is unavailable in this chat.");
                // A card in the private chat (ChatActivity, PhoneCalls); never from a room or another phone.
                case "call_contact": return Result.refused("calls are made only from a private chat");
                case "phone_control": return Result.refused("Pendant is not connected.");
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
                : r != null && r.shown != null && r.shown.contains(": already in Calendar") ? "It is already in your calendar."
                : "Opened the calendar with the event. Save it there.";
    }

    /** Calendar editors waiting for the answer to Android's calendar question. Main thread only. */
    private static final java.util.ArrayDeque<Intent> EDITORS = new java.util.ArrayDeque<>();

    /** Android's calendar question was answered or closed (ChatActivity): opens the editors that waited for it. */
    static void calendarAnswered(Activity a, int request) {
        if (request != CALENDAR_REQUEST) return;
        java.util.List<Intent> waiting = new java.util.ArrayList<>(EDITORS);
        EDITORS.clear();
        try {
            for (Intent editor : waiting) a.startActivity(editor);
        } catch (ActivityNotFoundException e) {
            android.widget.Toast.makeText(a, "No calendar app was found.", android.widget.Toast.LENGTH_LONG).show();
        }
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

    private static final Pattern ONCE_MORE = Pattern.compile("\\b(?:again|once more|one more time|twice|nochmals?|noch ?mal|noch einmal|erneut|uudelleen|uudestaan|igen|otra vez|encore|di nuovo)\\b", Pattern.CASE_INSENSITIVE);

    private static java.util.Set<String> titleWords(String t) {
        java.util.Set<String> out = new java.util.HashSet<>(java.util.Arrays.asList(t.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")));
        out.remove("");
        return out;
    }

    /**
     * The event was added earlier in this chat, as its replies ({@code shown}) tell: it is not saved a second time, however the
     * user asked about it and whatever the model made of it. Null: add it. "Add it again" adds it again.
     */
    static Result addedBefore(Call c, String request, java.util.List<String> shown) {
        if (!c.name.equals("add_event")) return null;
        Date start = startOf(arg(c, "start"));
        String title = arg(c, "title");
        if (start == null || title.isEmpty() || request != null && ONCE_MORE.matcher(request).find() && !ASKS_IF_DONE.matcher(request).find()) return null;
        String when = new SimpleDateFormat("EEE d MMM HH:mm", Locale.US).format(start), end = ", " + when + ": " + EVENT_ADDED;
        java.util.Set<String> mine = titleWords(title);
        for (String text : shown) {
            for (String line : text.split("\n")) {
                if (!line.startsWith("\uD83D\uDCC5 ") || !line.endsWith(end)) continue;
                java.util.Set<String> other = titleWords(line.substring(3, line.length() - end.length()));
                if (!other.containsAll(mine) && !mine.containsAll(other)) continue;
                return new Result("\"" + title + "\" (" + arg(c, "start") + ") is in the calendar since earlier in this chat. It was not added again.",
                        "\uD83D\uDCC5 " + title + ", " + when + ": already in Calendar. Say \"add it again\" to add it once more", false);
            }
        }
        return null;
    }

    private static final Pattern START = Pattern.compile("^(\\d{4}-\\d{1,2}-\\d{1,2})[ T]+(\\d{1,2})[:.](\\d{2})(?::\\d{2})?(?:\\s*([ap])\\.?m\\.?)?$", Pattern.CASE_INSENSITIVE);

    /** The event's start, or null if any part of the text is not understood: SimpleDateFormat alone read "02:30 PM" as 02:30. */
    static Date startOf(String text) {
        Matcher m = START.matcher(text == null ? "" : text.trim());
        if (!m.matches()) return null;
        int h = Integer.parseInt(m.group(2));
        // "14:30 PM" is 14:30; "14:30 AM" and "0:30 PM" are no times.
        if (m.group(4) != null) {
            boolean pm = m.group(4).equalsIgnoreCase("p");
            if (h == 0 && pm || h > 12 && !pm) return null;
            if (h <= 12) h = h % 12 + (pm ? 12 : 0);
        }
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            f.setLenient(false);
            return f.parse(m.group(1) + " " + h + ":" + m.group(3));
        } catch (ParseException e) {
            return null;
        }
    }

    private static Result event(Activity a, Call c) {
        String title = arg(c, "title");
        if (title.isEmpty()) return Result.refused("the event has no title");
        Date start = startOf(arg(c, "start"));
        if (start == null) return Result.refused("the start is not YYYY-MM-DD HH:MM");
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
        }
        Intent editor = new Intent(Intent.ACTION_INSERT)
                .setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.getTime())
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start.getTime() + minutes * 60_000L);
        if (calendarAllowed(a)) {
            a.startActivity(editor);
        } else {
            // One window at a time: the editor opens when Android's question is answered (calendarAnswered), whatever the answer.
            android.util.Log.i("TensorFold", "add_event: no calendar access yet, asked for it; the Calendar editor opens after the answer");
            boolean asking = !EDITORS.isEmpty();
            EDITORS.add(editor);
            // A second question while the first is on screen would come back at once, unanswered.
            if (!asking) a.requestPermissions(new String[] {android.Manifest.permission.READ_CALENDAR,
                    android.Manifest.permission.WRITE_CALENDAR}, CALENDAR_REQUEST);
        }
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

    /** The user asked for an email: a draft in the mail app; the user picks the person and taps Send. */
    static Result email(Activity a, Call c) {
        String to = arg(c, "to"), text = arg(c, "text");
        if (text.isEmpty()) return Result.refused("the email is empty");
        boolean address = to.matches("\\S+@\\S+\\.\\S+");
        try {
            a.startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + (address ? Uri.encode(to, "@") : "")))
                    .putExtra(Intent.EXTRA_TEXT, text));
        } catch (android.content.ActivityNotFoundException e) {
            return Result.refused("no mail app was found");
        }
        return new Result("Opened a mail draft with the text" + (address ? " to " + to + "; the user" : "; the user picks " + to + " and") + " taps Send.",
                "\u2709\ufe0f Email" + (to.isEmpty() ? "" : " to " + to) + ": opened your mail app" + (address ? "" : ", pick the person there"), false);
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

    private static final Set<String> SMALL = new HashSet<>(Arrays.asList("a", "i", "my", "me", "we", "is", "it", "in", "on", "at", "to", "of", "do"));

    private static Set<String> allWords(String s) {
        Set<String> out = new HashSet<>(Arrays.asList(s.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")));
        out.remove("");
        return out;
    }

    /** Whether a note answers the query. Only an empty query asks for the latest notes: "TV" is a word too. */
    static boolean noteMatches(String note, String query) {
        return allWords(query).isEmpty() || !sharedWords(note, query).isEmpty();
    }

    /** The words of the query that a note has too. */
    private static Set<String> sharedWords(String note, String query) {
        Set<String> q = words(query), told = allWords(query), out = new HashSet<>();
        // Chinese, Japanese and Korean words are written together with others, so theirs are looked for inside the text.
        for (String s : told) if (s.matches(".*[\\u3040-\\u30ff\\u3400-\\u9fff\\uac00-\\ud7a3].*") && note.contains(s)) out.add(s);
        if (!q.isEmpty()) {
            q.retainAll(words(note));
            out.addAll(q);
            return out;
        }
        if (!SMALL.containsAll(told)) told.removeAll(SMALL);
        // "TV" also finds "TVs", and Finnish "y\u00f6" finds "y\u00f6ll\u00e4". A single letter has to be the whole word.
        for (String w : allWords(note)) for (String s : told) if (s.length() == 1 ? w.equals(s) : w.startsWith(s)) out.add(s);
        return out;
    }

    /** The notes that answer the query, best first, at most limit. A word that few notes have counts more, so "the" and
     *  "for" do not hide the right note. notes come newest first, and that order decides between equals. */
    static List<String> bestNotes(List<String> notes, String query, int limit) {
        List<String> hits = new ArrayList<>();
        List<Set<String>> shared = new ArrayList<>();
        Map<String, Integer> notesWith = new java.util.TreeMap<>();
        for (String t : notes) {
            if (!noteMatches(t, query)) continue;
            Set<String> s = sharedWords(t, query);
            hits.add(t);
            shared.add(s);
            for (String w : s) notesWith.merge(w, 1, Integer::sum);
        }
        double[] score = new double[hits.size()];
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < score.length; i++) {
            order.add(i);
            for (Map.Entry<String, Integer> w : notesWith.entrySet())
                if (shared.get(i).contains(w.getKey())) score[i] += Math.log((double) notes.size() / w.getValue());
        }
        order.sort((x, y) -> Double.compare(score[y], score[x]));   // a stable sort: equals stay newest first
        List<String> best = new ArrayList<>();
        for (int i : order.subList(0, Math.min(limit, order.size()))) best.add(hits.get(i));
        return best;
    }

    private static Result searchNotes(Activity a, Call c) {
        JSONArray notes;
        try {
            notes = readNotes(a);
        } catch (Exception e) {
            return new Result("The notes file could not be read. Tell the user.", "🔎 Notes: the notes file could not be read", true);
        }
        String query = arg(c, "query");
        List<String> newest = new ArrayList<>();
        for (int i = notes.length() - 1; i >= 0; i--) {
            JSONObject o = notes.optJSONObject(i);
            if (o != null) newest.add(o.optString("t"));
        }
        List<String> hits = bestNotes(newest, query, 5);
        if (hits.isEmpty()) return new Result("No saved note matches.", "🔎 Notes: nothing found", true);
        StringBuilder sb = new StringBuilder("Saved notes:");
        for (String h : hits) sb.append("\n- ").append(h);
        return new Result(sb.toString(), "🔎 Notes: " + hits.size() + " found", true);
    }
}
