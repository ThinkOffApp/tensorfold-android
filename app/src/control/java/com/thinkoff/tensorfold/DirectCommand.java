package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Commands plain enough to carry out without the model: "open Settings and tap Battery", "scroll down", "go back",
 * "type hello". A step with the 35B model takes many seconds; these take as long as Android needs. Anything that is not
 * exactly one of these forms is left to the model (an empty list). Every step still goes through PhonePlan: the confirm
 * card and the password rule hold here too. Plain Java, tested off the phone.
 */
final class DirectCommand {
    /** open_app, tap, long_press, type, scroll, back or home: PhonePlan's actions; or open_url, search, web_search and quick (QuickAction), which the model does not get. */
    final String action;
    /** The app, the words on the target, the text, or the direction; in the user's own spelling. */
    final String value;

    private DirectCommand(String action, String value) {
        this.action = action;
        this.value = value;
    }

    /** Works while the chat itself is in front: the others need another app's screen. */
    boolean fromChat() {
        return action.equals("open_app") || action.equals("open_url") || action.equals("home") || action.equals("quick");
    }

    @Override
    public String toString() {
        return value.isEmpty() ? action : action + ":" + value;
    }

    private static final String JOIN = "(?i)\\s*(?:,\\s*and then|,\\s*then|,\\s*and|;|,|\\s+and then|\\s+then|\\s+and)\\s+";

    /** The steps, in order, or an empty list when any part is not a plain command. */
    static List<DirectCommand> parse(String line) {
        String t = line == null ? "" : line.replaceAll("\\s+", " ").trim();
        if (t.isEmpty() || t.length() > 200) return Collections.emptyList();
        if (t.endsWith("?")) {
            // A question goes to the model, unless Android itself has the answer: battery, next alarm, a sum.
            String q = QuickAction.parse(t.replaceFirst("(?i)^(?:(?:hey|ok|okay|please)[, ]+)+", ""));
            if (q != null && q.matches("(?:read|calc):.*")) return Collections.singletonList(new DirectCommand("quick", q));
            String w = weather(t.replaceFirst("(?i)^(?:(?:hey|ok|okay|please)[, ]+)+", "").replaceFirst("[?]+$", ""));
            return w != null ? Collections.singletonList(new DirectCommand("web_search", w)) : Collections.<DirectCommand>emptyList();
        }
        t = t.replaceFirst("(?i)^(?:(?:hey|ok|okay|please|now)[, ]+)+", "");
        // A "please" at the end belongs to no command, except in what is typed (review: "send it please" did nothing).
        if (!t.matches("(?i)(.* )?(type|write) .*")) t = t.replaceFirst("(?i)[, ]+please[.!]*$", "");
        // "tap the first result" on a page of search results (a tester in Google, Fold8, 18 Dec 2026).
        java.util.regex.Matcher nth = java.util.regex.Pattern.compile(
                "(?i)(?:tap|tab|top|click|press|open)(?: on)?(?: the)? (first|second|third|fourth|fifth|1st|2nd|3rd|4th|5th|top) (?:search )?(?:result|link|one)[.!]*").matcher(t);
        if (nth.matches()) {
            String w = nth.group(1).toLowerCase(Locale.ROOT);
            int k = w.startsWith("f") && w.equals("first") || w.equals("1st") || w.equals("top") ? 1 : w.equals("second") || w.equals("2nd") ? 2
                    : w.equals("third") || w.equals("3rd") ? 3 : w.equals("fourth") || w.equals("4th") ? 4 : 5;
            return Collections.singletonList(new DirectCommand("tap", RESULT + k));
        }
        // "take a photo" opens the camera and presses its shutter: opening it alone took no photo (Fold8, 18 Dec 2026).
        if (t.matches("(?i)take (a |another )?(photo|picture)[.!]*")) {
            return java.util.Arrays.asList(new DirectCommand("open_app", "camera"), new DirectCommand("tap", "shutter"));
        }
        // "send it", "send": the Send button, its confirm card as always (review).
        if (t.matches("(?i)send( it| that| the message)?[.!]*")) return Collections.singletonList(new DirectCommand("tap", "send"));
        // "open Spotify and play jazz", "open YouTube and search for cats": the app's own address for it, which is surer than
        // its search box (before: one app named "spotify and play jazz").
        java.util.regex.Matcher openThen = java.util.regex.Pattern.compile("(?i)^(?:open|launch|go to) (youtube|spotify|google maps|maps)"
                + "(?:,? and then|,? and|,? then|,) (play|search for|search|find|look up|watch|show me|listen to|put on) (.+)$").matcher(t);
        if (openThen.matches()) {
            String app = openThen.group(1).toLowerCase(Locale.ROOT).replace("google ", "");
            String[] cut = openThen.group(3).split(JOIN, 2);
            boolean more = cut.length > 1 && !parse(cut[1]).isEmpty();
            DirectCommand link = linkFor(openThen.group(2) + " " + (more ? cut[0] : openThen.group(3)) + " on " + app);
            if (link != null) {
                List<DirectCommand> all = new ArrayList<>(Collections.singletonList(link));
                if (more) all.addAll(parse(cut[1]));
                return all.size() > 5 ? Collections.<DirectCommand>emptyList() : all;
            }
        }
        List<DirectCommand> out = new ArrayList<>();
        String rest = t;
        while (!rest.isEmpty()) {
            // What is typed may have "and" and commas in it: it runs to the end of the line.
            DirectCommand typed = typing(rest);
            if (typed != null) {
                out.add(typed);
                return out;
            }
            String quick = QuickAction.parse(rest);
            if (quick != null) {
                out.add(new DirectCommand("quick", quick));
                return out;
            }
            String w = weather(rest);
            if (w != null) {
                out.add(new DirectCommand("web_search", w));
                return out;
            }
            // "navigate to Alexanderplatz", "cats on YouTube", "play Daft Punk on Spotify": one address the app itself opens.
            // A place or a song name may have "and" in it ("Marks and Spencer"): only cut there when what follows is a command.
            String[] cut = rest.split(JOIN, 2);
            DirectCommand place = cut.length > 1 && !parse(cut[1]).isEmpty() ? linkFor(cut[0]) : null;
            if (place != null) {
                out.add(place);
                rest = cut[1].trim();
                continue;
            }
            place = linkFor(rest);
            if (place != null) {
                out.add(place);
                return out;
            }
            // "search ramen in Chrome": open that browser first, then the results page in it.
            java.util.regex.Matcher in = java.util.regex.Pattern.compile("(?i)^((?:search|look up|google)(?: for)? .+?) (?:in|on|with|using) (?:the )?"
                    + "(chrome|google chrome|firefox|samsung internet|edge|opera|brave|browser)[.!]*$").matcher(rest);
            if (in.matches()) {
                DirectCommand words = searching(in.group(1).replaceFirst("(?i)^google(?: for)? ", "search for "));
                if (words != null) {
                    out.add(new DirectCommand("open_app", in.group(2).equalsIgnoreCase("browser") ? "browser" : in.group(2)));
                    out.add(new DirectCommand("search", words.value));
                    return out;
                }
            }
            DirectCommand search = searching(rest);
            if (search != null) {
                out.add(search);
                return out;
            }
            String[] two = rest.split(JOIN, 2);
            // "open camera and take a photo": the camera once, then its shutter (review: it opened the camera twice).
            if (two[0].trim().matches("(?i)take (a |another )?(photo|picture)[.!]*")) {
                if (out.isEmpty() || !out.get(out.size() - 1).toString().equals("open_app:camera")) out.add(new DirectCommand("open_app", "camera"));
                out.add(new DirectCommand("tap", "shutter"));
                rest = two.length > 1 ? two[1].trim() : "";
                continue;
            }
            DirectCommand c = one(two[0]);
            // "tap Network and internet": the "and" belongs to the name when what follows is no command by itself.
            while (two.length > 1 && c != null && (c.action.equals("tap") || c.action.equals("long_press"))
                    && one(two[1].split(JOIN, 2)[0]) == null && typing(two[1]) == null && searching(two[1]) == null) {
                String[] next = two[1].split(JOIN, 2);
                DirectCommand longer = next[0].split(" ").length > 3 ? null : one(two[0] + " and " + next[0]);
                if (longer == null || !longer.action.equals(c.action)) break;
                two = next.length > 1 ? new String[] {two[0] + " and " + next[0], next[1]} : new String[] {two[0] + " and " + next[0]};
                c = longer;
            }
            if (c == null || out.size() == 5) {
                // "open Food and Drink": one app whose name has "and" in it.
                DirectCommand whole = out.size() == 1 && rest.split(" ").length <= 2 ? one(t) : null;
                return whole == null ? Collections.emptyList() : Collections.singletonList(whole);
            }
            out.add(c);
            rest = two.length > 1 ? two[1].trim() : "";
        }
        // "open Food and back" could be either; the steps win, since each one is a command by itself.
        return out;
    }

    /**
     * A second reading of "open settings and tab battery" or "open settings tap battery": the recognizer writes "tab"
     * or "top" for "tap" and drops or bends the "and" before it, and the rest then looks like one long app name. Only
     * for a line whose first step is an app this phone does not have; empty when this reading is no plain command.
     */
    static List<DirectCommand> misheard(String line) {
        String t = line == null ? "" : line.replaceAll("\\s+", " ").trim();
        String fixed = t.replaceAll("(?i)(?<=\\S),? (?:(?:and then|and|then|in|an|end) )?(?:tap|tab|top)(?= \\S)", " and tap");
        List<DirectCommand> steps = parse(fixed);
        if (steps.toString().equals(parse(t).toString())) return Collections.emptyList();
        return steps.size() > 1 && steps.get(0).action.equals("open_app") ? steps : Collections.emptyList();
    }

    /**
     * "top story" or "tab Story" said over another app: the recognizer's spelling of "tap Story" (a tester in Instagram,
     * 18 Dec 2026). A tap only when those words are on the screen once; else the line stays the model's.
     */
    static List<DirectCommand> heardAsTap(String line, ScreenDump screen) {
        String t = line == null ? "" : line.replaceAll("\\s+", " ").trim().replaceAll("[.!]+$", "");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:tab|top|tap|tub)(?: on)? (?:the )?(.{1,40})$").matcher(t);
        if (!m.matches() || screen == null) return Collections.emptyList();
        String what = m.group(1).replaceFirst("(?i) (button|icon|tab|link)$", "").trim();
        return find(screen, what).size() == 1 ? Collections.singletonList(new DirectCommand("tap", what)) : Collections.<DirectCommand>emptyList();
    }

    /**
     * "make a story", "create a reel", "new post" over another app: the tab with that name when it is on the screen,
     * else the app's Create or New button and then the tab (Instagram: Create, then STORY). Qwen took 100 s for this
     * in three steps (Fold8, 18 Dec 2026). Empty when the screen has neither: then it is the model's.
     */
    /** Apps whose Create, then story/reel/post, was tried on a phone: Instagram (Fold8, 18 Dec 2026). */
    static final java.util.Set<String> RECIPE_APPS = new java.util.HashSet<>(java.util.Arrays.asList("com.instagram.android"));

    static List<DirectCommand> makeOnScreen(String line, ScreenDump screen) {
        String t = line == null ? "" : line.replaceAll("\\s+", " ").trim().replaceAll("[.!]+$", "");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:make|create|start|new|add)(?: a| an| new| my)? ([\\p{L}]+(?: [\\p{L}]+)?)$").matcher(t);
        if (!m.matches() || screen == null) return Collections.emptyList();
        String what = m.group(1);
        // "new message" is a button of its own (WhatsApp's "New chat"), before "message" alone.
        if (find(screen, t).size() == 1) return Collections.singletonList(new DirectCommand("tap", t));
        // Create, then the tab: what "Create" and "New" lead to differs by app, so only in apps it was tried in
        // (18 Dec 2026). Elsewhere the line is the model's.
        if (!RECIPE_APPS.contains(screen.pkg)) return Collections.emptyList();
        if (find(screen, what).size() == 1) return Collections.singletonList(new DirectCommand("tap", what));
        for (String button : new String[] {"Create", "New", "New post"}) {
            if (findWords(screen, button).size() == 1) {
                List<DirectCommand> two = new ArrayList<>();
                two.add(new DirectCommand("tap", button));
                two.add(new DirectCommand("tap", what));
                return two;
            }
        }
        return Collections.emptyList();
    }

    /** Phrases the recognizer is told to expect while phone control is on. */
    static final String[] PHRASES = {"open Settings and tap Battery", "tap", "tap on", "and tap", "long press", "scroll down",
            "scroll up", "go back", "go home", "open Settings", "open Chrome and go to", "search for", "open Chrome and search for",
            "set a timer for", "set an alarm for", "turn on the flashlight", "volume up", "volume down",
            // Names speech does not know by itself (18 Dec 2026: "make it recognise LocalFrontier and Chuteless").
            "LocalFrontier", "open LocalFrontier", "Chuteless", "WhatsApp", "open WhatsApp", "new chat"};

    /**
     * The recognizer's guesses for one spoken line, best first: the first one that is a plain command as it stands,
     * when the best guess already begins like a command ("open settings and tab battery", then "... tap battery").
     * Any other line stays the best guess: a question never becomes a command because of a worse guess.
     */
    static String pick(List<String> guesses) {
        if (guesses == null || guesses.isEmpty() || guesses.get(0) == null) return "";
        String best = guesses.get(0).trim();
        if (!best.matches("(?i)(?:(?:hey|ok|okay|please|now)[, ]+)*(?:open|launch|tap|tab|top|press|click|long press|hold|scroll|go|search|google|look up) .*")) return best;
        for (String g : guesses) {
            if (g != null && !parse(g).isEmpty() && misheard(g).isEmpty()) return g.trim();
        }
        return best;
    }

    private static DirectCommand typing(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:type|write)(?: in)? (.+)$").matcher(s);
        if (!m.matches()) return null;
        String text = m.group(1).trim().replaceAll("^[\"“]|[\"”]$", "");
        return text.isEmpty() ? null : new DirectCommand("type", text);
    }

    /**
     * "search for localfrontier", "look up local ai": the results page of Google, when the app in front is a browser.
     * With "google", "the web" or "online" in it (web_search), from any app. The words run to the end of the line.
     */
    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String dec(String s) {
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
            return s;
        }
    }

    /**
     * Directions and places in Maps, videos on YouTube, music on Spotify: an address those apps open themselves, which is
     * surer than finding and typing into their search box. The words are the user's own, as for any web search. Null when
     * the line is none of these.
     */
    static DirectCommand linkFor(String line) {
        String s = line.trim().replaceAll("[.!]+$", "").replaceFirst("(?i)[, ]+please$", "").trim();
        // Not "take me to" or "get me to": in an app those mean a page of it ("take me to checkout", "take me home").
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:(navigate|drive|directions|get directions|give me directions"
                + "|route|how do i get|how to get|walk|walking directions|bike|cycle|cycling directions)(?: me)? (?:to|for) (?:the )?(.+?)"
                + "|(?:navigate|directions|get directions) (home|to work))$").matcher(s);
        if (m.matches()) {
            String verb = m.group(1) == null ? "" : m.group(1).toLowerCase(Locale.ROOT);
            String where = m.group(2) != null ? m.group(2) : m.group(3).replaceFirst("(?i)^to ", "");
            // Places only: "take me to the home screen" or "to the Wi-Fi settings" is the phone's own, not Maps.
            if (where.matches("(?i)it|this|that|there|here|top|bottom|next.*|previous.*|start|end|home ?screen|home page|start screen|lock screen"
                    + "|main (?:screen|page|menu)|my .*|your .*|(?:cart|checkout|basket|account|profile|log ?in|login|sign ?in|messages|notifications|news|feed"
                    + "|library|subscriptions|history|downloads|favou?rites|bookmarks|search|results?|comments|top of .*|bottom of .*)"
                    + "|.*\\b(?:settings?|app|apps|page|tab|screen|menu|button|chat|inbox|folder|section|link)")) return null;
            String mode = verb.startsWith("walk") ? "walking" : verb.matches("bike|cycl.*") ? "bicycling" : verb.matches("drive|navigate") ? "driving" : "";
            return new DirectCommand("open_url", "https://www.google.com/maps/dir/?api=1&destination=" + enc(where)
                    + (mode.isEmpty() ? "" : "&travelmode=" + mode) + (verb.equals("navigate") ? "&dir_action=navigate" : ""));
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:(?:show|find|search for|search|look up|locate|show me|where is|where's)(?: me)? (.+?) (?:on|in) (?:the )?(?:google )?maps?"
                + "|(?:search|find|look)(?: in| on)? (?:google )?maps (?:for )?(.+)|show me (.+?) on the map|(?:find|show me) (?:the )?(?:nearest|closest) (.+))$").matcher(s);
        // "find the nearest pharmacy", not "show me the closest result" or "find the nearest button".
        if (m.matches() && m.group(4) != null && m.group(4).matches("(?i)(?:button|result|link|tab|icon|one|option|item|match|answer|setting|file|photo|picture|message)s?(?: .*)?")) return null;
        if (m.matches()) {
            String what = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : "nearest " + m.group(4);
            return new DirectCommand("open_url", "https://www.google.com/maps/search/?api=1&query=" + enc(what));
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:(?:search|look up|find|play|watch|show me|put on)(?: for)? (.+?) (?:on|in) youtube"
                + "|(?:search|look) (?:on )?youtube (?:for )?(.+)|youtube (.+))$").matcher(s);
        if (m.matches()) {
            String what = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
            // YouTube's own pages and apps are taps or app names, not searches ("show me the history on YouTube", "YouTube Music").
            if (what.matches("(?i)it|this|that|something|app|(?:my |the )?(?:history|subscriptions|library|shorts|home|downloads|playlists?|notifications"
                    + "|account|settings|channel|you|watch later|liked videos|explore|trending)|music|kids|studio|tv|premium")) return null;
            return new DirectCommand("open_url", "https://www.youtube.com/results?search_query=" + enc(what));
        }
        m = java.util.regex.Pattern.compile("(?i)^(?:(?:search|look up|find|play|put on|listen to)(?: for)? (.+?) (?:on|in) spotify"
                + "|(?:search|look) (?:on )?spotify (?:for )?(.+))$").matcher(s);
        if (m.matches()) {
            String what = m.group(1) != null ? m.group(1) : m.group(2);
            if (what.matches("(?i)it|this|that|something|music")) return null;
            return new DirectCommand("open_url", "https://open.spotify.com/search/" + enc(what));
        }
        return null;
    }

    /** "what's the weather", "weather tomorrow in Helsinki", "will it rain today": the words for a web search; or null. */
    static String weather(String line) {
        // Matched without case, kept with it: "Helsinki" stays a name.
        String l = line.trim().replaceAll("[.!]+$", "").replace('’', '\'');
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:(?:what(?:'s| is| will be)|how(?:'s| is)|show me|tell me|check|get) )?(?:the )?"
                + "(weather|forecast|weather forecast|temperature)(?: like)?((?: (?:today|tonight|tomorrow|this weekend|this week|now|outside|in [\\p{L} .'-]{2,40}|for [\\p{L} .'-]{2,40}))*)"
                + "(?: (?:be|like|going to be|look like))?$").matcher(l);
        if (m.matches()) return ("weather" + m.group(2)).replaceFirst("(?i) for ", " in ").trim();
        m = java.util.regex.Pattern.compile("(?i)^(?:will|is) it (?:going to )?(rain|snow|be (?:sunny|cold|hot|warm|windy))((?: (?:today|tonight|tomorrow|this weekend|in [\\p{L} .'-]{2,40}))*)$").matcher(l);
        if (m.matches()) return ("weather" + m.group(2)).trim();
        return null;
    }

    /** What the chat says for an address it opens: "Directions to Alexanderplatz", "YouTube: cats", or the address. */
    static String shownUrl(String url) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^https://www\\.google\\.com/maps/dir/\\?api=1&destination=([^&]+)(?:&travelmode=(\\w+))?.*$").matcher(url);
        if (m.matches()) return (m.group(2) == null ? "Directions to " : m.group(2).equals("walking") ? "Walking to "
                : m.group(2).equals("bicycling") ? "Cycling to " : "Driving to ") + dec(m.group(1));
        m = java.util.regex.Pattern.compile("^https://www\\.google\\.com/maps/search/\\?api=1&query=(.+)$").matcher(url);
        if (m.matches()) return "Maps: " + dec(m.group(1));
        m = java.util.regex.Pattern.compile("^https://www\\.youtube\\.com/results\\?search_query=(.+)$").matcher(url);
        if (m.matches()) return "YouTube: " + dec(m.group(1));
        m = java.util.regex.Pattern.compile("^https://open\\.spotify\\.com/search/(.+)$").matcher(url);
        if (m.matches()) return "Spotify: " + dec(m.group(1));
        return "Going to " + url.replaceFirst("^https://", "");
    }

    private static DirectCommand searching(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:(google)(?: for)?"
                + "|search (google|the web|the internet|the net|online|on google)(?: for)?"
                + "|search for|search|look up) (.+)$").matcher(s);
        if (!m.matches()) return null;
        boolean web = m.group(1) != null || m.group(2) != null;
        String what = m.group(3).trim().replaceAll("[.!]+$", "").replaceAll("^[\"“]|[\"”]$", "").trim();
        String plain = what.replaceFirst("(?i) (?:on google|online|on the web|on the internet)$", "").trim();
        web |= !plain.equals(what);
        if (plain.isEmpty() || plain.matches("(?i)(?:for )?(?:it|this|that|them|these|those|something)|(?:in|my|this|the page|here)\\b.*")) return null;
        return new DirectCommand(web ? "web_search" : "search", plain);
    }

    /** Apps by what they are for: the phone's own choice opens when no app has that name (PhoneControlService.kind). */
    static final String KINDS = "(?:e-?mails?|mail|calendar|camera|photos|pictures|gallery|browser|web browser|messages|texts|contacts|music|calculator|maps?|clock)";

    private static DirectCommand one(String part) {
        String s = part.trim().replaceAll("[.!]+$", "").replaceFirst("(?i)[, ]+please$", "").trim();
        String quick = QuickAction.parse(s);
        if (quick != null) return new DirectCommand("quick", quick);
        if (s.matches("(?i)take (a |another )?(photo|picture|selfie)")) return new DirectCommand("open_app", "camera");
        String l = s.toLowerCase(Locale.ROOT);
        switch (l) {
            case "back": case "go back":
                return new DirectCommand("back", "");
            case "home": case "go home": case "home screen": case "go to the home screen": case "go to home screen":
                return new DirectCommand("home", "");
            default:
                break;
        }
        // "go to google.com", "open google dot com/maps": a plain web address, always https.
        java.util.regex.Matcher web = java.util.regex.Pattern.compile("^(?:go to|open|visit|browse to) (?:the )?(?:https?://)?"
                + "((?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,24})(/[\\w./%+~-]*)?$", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(s.replaceAll("(?i) dot ", "."));
        if (web.matches()) return new DirectCommand("open_url", "https://" + web.group(1).toLowerCase(Locale.ROOT)
                + (web.group(2) == null ? "" : web.group(2)));
        // "scroll to the top", "go to the bottom": page after page until the screen stays the same.
        if (l.matches("(?:scroll|go|jump|take me) (?:all the way )?(?:back )?(?:up )?to the (?:very )?top(?: of the page)?|back to (?:the )?top")) return new DirectCommand("scroll", "top");
        if (l.matches("(?:scroll|go|jump|take me) (?:all the way )?(?:down )?to the (?:very )?(?:bottom|end)(?: of the page)?")) return new DirectCommand("scroll", "bottom");
        // "show my photos", "open my last photo": the phone's own gallery.
        if (l.matches("(?:show|open)(?: me)? (?:my |the )?(?:photos|pictures|gallery)")) return new DirectCommand("open_app", "photos");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(?:scroll|swipe)(?: (up|down|left|right))?$").matcher(l);
        if (m.matches()) {
            if (l.startsWith("swipe")) return null;   // "swipe up" and "scroll up" go opposite ways
            return new DirectCommand("scroll", m.group(1) == null ? "down" : m.group(1));
        }
        m = java.util.regex.Pattern.compile("(?i)^(open|launch|go to|tap on|tap|press|click on|click|long press|hold) (.+)$").matcher(s);
        if (!m.matches()) return null;
        String verb = m.group(1).toLowerCase(Locale.ROOT);
        String what = m.group(2).trim().replaceAll("^[\"“]|[\"”]$", "").replaceFirst("(?i)^the ", "").trim();
        if (what.isEmpty() || what.length() > 60) return null;
        // "go to Chrome", but not "go to the shop" or an address with more in it than the web form above takes.
        if (verb.equals("go to") && (!m.group(2).matches("[\\p{L}\\p{N}]+(?: [\\p{L}\\p{N}]+){0,2}")
                || m.group(2).matches("(?i)(?:the|my|a|an|next|previous|last|top|bottom|sleep|bed)\\b.*"))) return null;
        if (verb.equals("open") || verb.equals("launch") || verb.equals("go to")) {
            what = what.replaceFirst("(?i) app$", "").replaceFirst("(?i)^(?:my|a) (?=" + KINDS + "$)", "").trim();
            return what.isEmpty() || what.matches("(?i)an? .*|it|this|that|my .*") ? null : new DirectCommand("open_app", what);
        }
        if (what.matches("(?i)it|this|that|here|there")) return null;
        return new DirectCommand(verb.equals("long press") || verb.equals("hold") ? "long_press" : "tap",
                what.replaceFirst("(?i) (button|icon|tab|link)$", "").trim());
    }

    /**
     * How long words still being spoken must stay the same before they run, in ms; 0 = wait for the recognizer to say
     * the line is over. Scrolling, back and home cannot go on into something else; "open Google" can ("Maps"), so a
     * name gets longer. What is typed never runs early.
     */
    static long settleMs(String partial) {
        // "open settings and", "open settings and tap": the sentence goes on.
        String l = partial == null ? "" : partial.trim().toLowerCase(Locale.ROOT);
        if (l.matches("(.*[ ,])?(and|then|the|on|to|my|a|an|open|launch|tap|tab|top|press|click|long|hold|type|swipe|go|please)[,. ]*")) return 0;
        List<DirectCommand> steps = parse(partial);
        if (steps.isEmpty()) return 0;
        if (l.endsWith("scroll")) return 600;
        // "go to google" may go on with "dot com".
        if (l.matches(".*\\bgo to \\w+") && steps.get(steps.size() - 1).action.equals("open_app")) return 1000;
        switch (steps.get(steps.size() - 1).action) {
            case "scroll": case "back": case "home": return 300;
            case "quick": return l.matches(".*\\b(timer|alarm|wake)\\b.*") ? 0 : 600;   // "7" may go on with "30 pm"
            // A tap waits for the end of the line: "tap Kim" may go on with "Hart" (review, 18 Dec 2026).
            // A place or a song name may go on ("Alexander" ... "platz"): those wait for the end of the line.
            case "open_url": return steps.get(steps.size() - 1).value.matches("https://(www\\.google\\.com/maps/|www\\.youtube\\.com/results|open\\.spotify\\.com/search/).*") ? 0 : 600;
            case "open_app": return 600;
            default: return 0;
        }
    }

    // ── Stop ─────────────────────────────────────────────────────────────

    /** While the phone is working: any line with a stop word in it ends the run. Better one stop too many. */
    static boolean hasStop(String heard) {
        for (String w : SensitiveAction.words(heard == null ? "" : heard)) {
            if (w.equals("stop") || w.equals("cancel") || w.equals("don't") || w.equals("wait") || w.equals("seis")
                    || w.equals("stopp")) return true;
        }
        return (heard == null ? "" : heard).toLowerCase(Locale.ROOT).matches(".*\\bdon['’]?t\\b.*");
    }

    /** With nothing running: the line is only "stop", "cancel" or "that's all". */
    private static final java.util.regex.Pattern REQUEST = java.util.regex.Pattern.compile("(?i)^\\s*(?:(?:ok(?:ay)?|hey|now|and|then|"
            + "please|so|alright|can\\s+you|could\\s+you|would\\s+you|will\\s+you|i\\s+want\\s+(?:you\\s+)?to|let'?s)[,]?\\s+)*"
            + "(?:start|open|create|make|draw|sketch|post|share|pick|choose|select|go|search|find|look\\s+up|download|save|"
            + "take|write|add|play|show|put|use|switch|turn|close|tap|press|click|scroll|swipe|type|enter|upload|record|"
            + "edit|crop|change|delete|remove|send|reply|like|follow|comment|read|check)\\b\\s+\\S.{0,200}$");

    /**
     * Over another app, a line said like a request ("start the new story in create mode") goes to the model without a
     * tap on the mic (Fold8, 19 Dec 2026: it said "not a phone command"). Other talk ("he said it's late")
     * still waits for the tap: anybody in the room may be talking.
     */
    static boolean looksLikeRequest(String heard) {
        return heard != null && heard.length() <= 200 && heard.trim().split("\\s+").length >= 2 && REQUEST.matcher(heard).matches();
    }

    static boolean endsListening(String heard) {
        String t = String.join(" ", SensitiveAction.words(heard == null ? "" : heard));
        return t.matches("(ok |okay |hey |please )*(stop|stop listening|cancel|never mind|nevermind|that s all|thats all|thank you|thanks)( please)?");
    }

    // ── Finding the target ───────────────────────────────────────────────

    /**
     * Names apps give the same button: WhatsApp's "New chat" when the user says "new message" (Fold8, 18 Dec
     * 2026), Gmail's "Compose". Tried only when the words themselves are not on the screen.
     */
    private static final String[][] SAME = {
            {"new message", "new chat", "compose", "start chat", "new conversation", "start new conversation", "write"},
            {"more options", "more", "menu", "options"},
            {"search", "search bar", "search box"},
            {"go back", "back", "navigate up"},
            // The camera's shutter, by the names camera apps give it.
            {"shutter", "take picture", "take photo", "capture", "shutter button", "camera button", "take a picture"},
    };

    /** The ids whose words fit best, or those of another name for the same button when the words are not there. */
    /** "tap the second result" is tapped as "#result:2". */
    static final String RESULT = "#result:";

    /**
     * The k-th result on a page of results, top to bottom: an item whose label carries the result's web address
     * ("Aman https://www.aman.com Luxury Hotel in Tokyo"), as Google's results do in Chrome. Read from the page on the
     * Fold8 (18 Dec 2026): the first guess, any title of three words, took "Aman in Tokyo" (Google's "including results
     * for") and the places card. Only what is on screen counts; the tap step scrolls when there is none. 0 when none.
     */
    static int nthResult(ScreenDump d, int k) {
        if (d == null) return 0;
        List<Integer> items = new ArrayList<>();
        for (int id = 1; id <= d.ids.size(); id++) {
            ScreenNode n = d.ids.get(id - 1);
            if (!n.enabled || n.editable || n.checkable) continue;
            String shown = n.shown.isEmpty() ? n.ownLabel() : n.shown;
            if (shown.contains("https://") || shown.contains("http://")) items.add(id);
        }
        items = outermost(d, items);
        java.util.Collections.sort(items, (a, b) -> d.ids.get(a - 1).top != d.ids.get(b - 1).top
                ? Integer.compare(d.ids.get(a - 1).top, d.ids.get(b - 1).top) : Integer.compare(d.ids.get(a - 1).left, d.ids.get(b - 1).left));
        return k >= 1 && k <= items.size() ? items.get(k - 1) : 0;
    }

    static List<Integer> find(ScreenDump d, String label) {
        if (label != null && label.startsWith(RESULT)) {
            int id = nthResult(d, Integer.parseInt(label.substring(RESULT.length())));
            return id == 0 ? new ArrayList<Integer>() : new ArrayList<>(Collections.singletonList(id));
        }
        List<Integer> own = findWords(d, label);
        boolean onlyTyped = !own.isEmpty();
        // A box matched by what was typed into it, not by its hint ("Search…" still taps the search box).
        for (int id : own) {
            ScreenNode n = d.ids.get(id - 1);
            onlyTyped &= n.editable && (" " + norm(n.text) + " ").contains(" " + norm(label) + " ");
        }
        if (onlyTyped) {
            // The words are only in the box they were typed into: the name they were meant for is close to them.
            // Not the box: the words in it are what was typed, not something to tap. None close, or several: none.
            return near(d, label);
        }
        if (!own.isEmpty()) return own;
        List<Integer> same = findSame(d, label);
        return same.isEmpty() ? near(d, label) : same;
    }

    /**
     * A name as speech spells it: "kim heart" for "Kim Hart" (a tester's WhatsApp test, 18 Dec 2026). The one item on
     * the screen whose first words are within a letter or two of what was said; none when two are that close.
     */
    static List<Integer> near(ScreenDump d, String label) {
        List<Integer> out = new ArrayList<>();
        // "K I M H A R T" spelled out and "kim heart" are both compared without spaces.
        String want = norm(label).replace(" ", "");
        if (d == null || want.length() < 4) return out;
        int allowed = want.length() <= 6 ? 1 : 2, best = allowed + 1;
        int[] dist = new int[d.ids.size() + 1];
        for (int id = 1; id <= d.ids.size(); id++) {
            dist[id] = allowed + 1;
            ScreenNode n = d.ids.get(id - 1);
            if (!n.enabled || n.editable) continue;
            String shown = n.shown.isEmpty() ? n.ownLabel() : n.shown;
            int dot = shown.indexOf(" · ");
            String[] w = norm(dot > 0 ? shown.substring(0, dot) : shown).split(" ");
            // The name's first one, two or three words, whichever is closest.
            StringBuilder head = new StringBuilder();
            for (int k = 0; k < Math.min(3, w.length); k++) {
                head.append(w[k]);
                dist[id] = Math.min(dist[id], distance(want, head.toString()));
            }
            best = Math.min(best, dist[id]);
        }
        if (best > allowed) return out;
        // The closest wins only by a clear margin, 2 letters or more: a wrong chat is worse than "say it again".
        // "kim heart" with Kim Hart (1 off) and Kim Hard (2 off) on screen picks neither (the reviewer's W6, over
        // the reviewer's 1-beats-2); an exact name still beats one 2 letters off.
        for (int id = 1; id <= d.ids.size(); id++) if (dist[id] <= best + 1 && dist[id] <= allowed) out.add(id);
        out = outermost(d, out);
        return out.size() == 1 ? out : new ArrayList<Integer>();
    }

    /** For the log when a tap finds nothing, no names: how many items are 1, 2, 3 or 4 letters off, and how many in all. */
    static String nearCounts(ScreenDump d, String label) {
        int[] c = new int[5];
        String want = norm(label).replace(" ", "");
        if (d != null) for (ScreenNode n : d.ids) {
            if (!n.enabled || n.editable) continue;
            String shown = n.shown.isEmpty() ? n.ownLabel() : n.shown;
            int dot = shown.indexOf(" · ");
            String[] w = norm(dot > 0 ? shown.substring(0, dot) : shown).split(" ");
            StringBuilder head = new StringBuilder();
            int dist = 99;
            for (int k = 0; k < Math.min(3, w.length); k++) {
                head.append(w[k]);
                dist = Math.min(dist, distance(want, head.toString()));
            }
            if (dist <= 4) c[dist]++;
        }
        return "off by 0-4: " + c[0] + "," + c[1] + "," + c[2] + "," + c[3] + "," + c[4] + " of " + (d == null ? 0 : d.ids.size()) + " items";
    }

    /**
     * One thing on screen, found twice: a contact's row and the photo or name inside it carry the same name. Keeps the
     * matches that no other match encloses; two separate rows of the same name stay two ("as heart" in WhatsApp found
     * nothing to tap, Fold8, 18 Dec 2026).
     */
    static List<Integer> outermost(ScreenDump d, List<Integer> ids) {
        if (ids.size() < 2) return ids;
        List<Integer> out = new ArrayList<>();
        for (int a : ids) {
            ScreenNode x = d.ids.get(a - 1);
            boolean inside = false;
            for (int b : ids) {
                if (a == b) continue;
                ScreenNode y = d.ids.get(b - 1);
                // Strictly inside only: two at the very same place stay two, since which one is meant is not known.
                boolean same = x.left == y.left && x.top == y.top && x.right == y.right && x.bottom == y.bottom;
                if (!same && y.left <= x.left && y.top <= x.top && y.right >= x.right && y.bottom >= x.bottom) inside = true;
            }
            if (!inside) out.add(a);
        }
        return out;
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    /** Another name for the same button, when the words themselves are not there. */
    private static List<Integer> findSame(ScreenDump d, String label) {
        List<Integer> own = new ArrayList<>();
        String want = norm(label);
        for (String[] group : SAME) {
            boolean in = false;
            for (String g : group) in |= norm(g).equals(want);
            if (!in) continue;
            for (String g : group) {
                if (norm(g).equals(want)) continue;
                List<Integer> other = findWords(d, g);
                if (!other.isEmpty()) return other;
            }
        }
        return own;
    }

    /** The ids whose words fit best: exact, then the start, then whole words inside, then the resource id. */
    private static List<Integer> findWords(ScreenDump d, String label) {
        List<Integer> best = new ArrayList<>();
        String want = norm(label);
        if (d == null || want.isEmpty()) return best;
        int bestRank = 5;
        for (int id = 1; id <= d.ids.size(); id++) {
            ScreenNode n = d.ids.get(id - 1);
            if (!n.enabled) continue;
            String shown = n.shown.isEmpty() ? n.ownLabel() : n.shown;
            int dot = shown.indexOf(" · ");
            String first = norm(dot > 0 ? shown.substring(0, dot) : shown), all = norm(shown);
            // In a messaging app a row is a name and then a message: "tap Kim Hart" is the name, never a chat whose
            // last message mentions Kim Hart (review, 18 Dec 2026).
            if (SensitiveAction.messagingPackage(d.pkg)) all = first;
            int rank = first.equals(want) || all.equals(want) ? 0 : all.startsWith(want + " ") ? 1
                    : (" " + all + " ").contains(" " + want + " ") ? 2
                    : (" " + norm(SensitiveAction.idWords(n.viewId)) + " ").contains(" " + want + " ") ? 3 : 5;
            if (rank > bestRank || rank == 5) continue;
            if (rank < bestRank) best.clear();
            bestRank = rank;
            best.add(id);
        }
        // "search for Kim", then "tap Kim Hart": the search box holds the same words as the contact. One taps the
        // contact, never the box that was typed into (a tester's WhatsApp plan, 18 Dec 2026).
        if (best.size() > 1) {
            List<Integer> fixed = new ArrayList<>();
            for (int id : best) if (!d.ids.get(id - 1).editable) fixed.add(id);
            if (fixed.size() == 1) return fixed;
        }
        if (best.size() > 1) {
            List<Integer> outer = outermost(d, best);
            if (outer.size() == 1 && !d.ids.get(outer.get(0) - 1).checkable) return outer;
        }
        // A settings row and the switch on it carry the same name ("Dark theme"): the words are on the row.
        if (best.size() == 2) {
            ScreenNode x = d.ids.get(best.get(0) - 1), y = d.ids.get(best.get(1) - 1);
            if (!x.checkable && y.checkable && y.top >= x.top && y.bottom <= x.bottom && y.left >= x.left && y.right <= x.right) best.remove(1);
        }
        return best;
    }

    /**
     * The switch for Wi-Fi, Bluetooth, Dark mode or Power saving on its own Settings page, 0 when there is none: a
     * switch with one of its names, or one on a row with that name; else, with the name on the page, its only switch
     * (Samsung's Wi-Fi page heads its switch "On" or "Off"). Dark mode on Samsung is two choices, "Light" and "Dark".
     */
    static int toggle(ScreenDump d, String kind) {
        if (d == null) return 0;
        for (String label : QuickAction.switchLabels(kind)) {
            for (int id : find(d, label)) {
                if (state(d, id) != null) return id;
            }
        }
        String all = norm(d.allText);
        boolean named = false;
        for (String label : QuickAction.switchLabels(kind)) named |= (" " + all + " ").contains(" " + norm(label) + " ");
        int only = 0, count = 0;
        for (int k = 1; k <= d.ids.size(); k++) {
            ScreenNode c = d.ids.get(k - 1);
            if (c.checkable && c.enabled) {
                only = k;
                count++;
            }
        }
        return named && count == 1 && !kind.equals("dark") ? only : 0;
    }

    /** On or off for the switch at [id]: the node itself, the one switch inside its row, or null when it has none. */
    static Boolean state(ScreenDump d, int id) {
        ScreenNode n = d == null ? null : d.node(id);
        if (n == null) return null;
        ScreenNode in = switchIn(n);
        if (in != null) return in.checked;
        ScreenNode only = null;
        for (ScreenNode c : d.ids) {
            if (c != n && c.checkable && c.enabled && c.top >= n.top && c.bottom <= n.bottom && c.left >= n.left && c.right <= n.right) {
                if (only != null) return null;
                only = c;
            }
        }
        return only == null ? null : only.checked;
    }

    /** The node if it is a switch, else its one switch further in; null for none or several. */
    private static ScreenNode switchIn(ScreenNode n) {
        if (n.checkable) return n;
        ScreenNode found = null;
        for (ScreenNode c : n.children) {
            ScreenNode s = switchIn(c);
            if (s == null) continue;
            if (found != null) return null;
            found = s;
        }
        return found;
    }

    /**
     * Where "search for Kim" goes in an app that is no browser: a text field that says search (the one with the cursor
     * first), else the one search button. 0 for neither (a tester in WhatsApp, Fold8, 18 Dec 2026).
     */
    static int searchTarget(ScreenDump d) {
        if (d == null) return 0;
        int field = 0;
        for (int id = 1; id <= d.ids.size(); id++) {
            ScreenNode n = d.ids.get(id - 1);
            if (!n.editable || !n.enabled || n.password) continue;
            String words = norm(n.hint + " " + n.desc + " " + n.text + " " + SensitiveAction.idWords(n.viewId));
            if (!(" " + words + " ").contains(" search ")) continue;
            if (n.focused) return id;
            if (field == 0) field = id;
        }
        if (field > 0) return field;
        List<Integer> button = find(d, "search");
        return button.size() == 1 ? button.get(0) : 0;
    }

    /** The text field to type into: the one with the cursor, else the only one on the screen; 0 when there is neither. */
    static int field(ScreenDump d) {
        int only = 0, count = 0;
        for (int id = 1; d != null && id <= d.ids.size(); id++) {
            ScreenNode n = d.ids.get(id - 1);
            if (!n.editable || !n.enabled) continue;
            if (n.focused) return id;
            only = id;
            count++;
        }
        return count == 1 ? only : 0;
    }

    static String norm(String s) {
        // "Network & internet" on the screen, "network and internet" when spoken.
        return String.join(" ", SensitiveAction.words(s == null ? "" : s.replace('-', ' ').replace("&", " and ")));
    }
}
