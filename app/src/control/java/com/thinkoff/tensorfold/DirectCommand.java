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

    DirectCommand(String action, String value) {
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

    // A word of what is in the photo. Not one that makes it another request: a second step, another app, a later time, a
    // screenshot, a picture that already exists.
    private static final String SEEN = "(?!(?:and(?! (?:my|his|her|our|their|mom|mum|dad)(?= |$))|with(?! (?:my|his|her|our|their) (?!phone|mobile|camera|front|selfie))"
            + "|then|to|from|using|without|but|not|later|tomorrow|tonight|every|each|after|before|when|once|while|if|soon|moment"
            + "|next (?:week|month|year|time)|at (?:\\d\\S*|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)|[ap]m"
            + "|(?:mon|tues|wednes|thurs|fri|satur|sun)day|website|chat|conversation"
            + "|minutes?|seconds?|hours?|morning|evening|afternoon|noon|midnight|screen|screenshot|display|story"
            + "|instagram\\S*|snapchat\\S*|whatsapp\\S*|tiktok\\S*|telegram\\S*|facebook\\S*|messenger\\S*|slack\\S*"
            + "|und(?! (?:mein\\S*|sein\\S*|ihr\\S*|unser\\S*|der|dem|den)(?= |$))|dann|mit|ohne|aber|nicht|morgen|später|heute|abend|gleich|wenn"
            + "|minuten?|stunden?|sekunden?|bildschirm|webseite|galerie)(?= |$))[^ ,;.?!]+";
    private static final String SCENE = SEEN + "(?: " + SEEN + "){0,9}";
    private static final String ASK = "(?:(?:(?:can|could|would|will) you |i (?:want|need) you to |i(?:'d| would) like you to |let's |go ahead and )?(?:please |just )?)";
    // Finnish says it in the word's ending: koirasta, meistä, sohvalla, pihassa.
    private static final String FI_SEEN = "(?!(?:näytö\\S*|ruudu\\S*|galleria\\S*|albumi\\S*|kansio\\S*|arkisto\\S*|sivusta|nettisivu\\S*|videosta|chatista"
            + "|keskustelusta|instagram\\S*|snapchat\\S*|whatsapp\\S*|huomisesta|illalla|aamulla|yöllä|päivällä|viikolla|hetkellä)(?= |$))"
            + "[^ ,;.?!]+(?:st[aä]|ll[aä]|ss[aä])(?:ni|si|mme|nne)?";
    private static final String FI_OWN = "(?:mun|minun|sun|sinun|meidän|teidän|hänen|sen|tän|tämän|ton|tuon|siitä)";
    private static final String FI_SCENE = "(?: (?:nyt|" + FI_OWN + "|" + FI_SEEN + ")){0,6}";
    private static final String FI_WHOM = "(?:(?:nyt|yksi|uusi|toinen|yhden|uuden|toisen|" + FI_OWN + "|" + FI_SEEN + ") ){0,4}";

    private static final java.util.regex.Pattern PHOTO = java.util.regex.Pattern.compile("(?:"
            // English: "take a photo", "can you please take a picture of this now", "snap a quick pic".
            + ASK + "(?:take|snap|shoot|capture) (?:me |us )?(?:(?:a|an|another|one|one more|the|my) )?(?:(?:new|quick|nice) )?"
            + "(?:photo|photograph|picture|pic|snapshot)(?: of " + SCENE + ")?"
            + "(?: with (?:the |my )?(?:phone(?:'s)? )?camera| for me| right now| now| here| again| quickly| please){0,3}"
            // Finnish: "ota kuva koirasta", "voitko ottaa kuvan", "otatko siitä kuvan".
            + "|(?:ota|ottakaa|otapa|nappaa) " + FI_WHOM + "(?:valo)?kuva" + FI_SCENE
            + "|(?:(?:voitko|voisitko|voitteko) (?:sinä |sä )?(?:ottaa|napata)|ottaisitko|otatko) " + FI_WHOM + "(?:valo)?kuvan" + FI_SCENE
            // German: "mach ein Foto von meinem Hund", "kannst du bitte ein Foto machen". "Bild" can also be a drawing.
            + "|(?:mache?|machst du|machen sie|schie(?:ß|ss)e?) (?:bitte |mal |doch |schnell |mir |uns ){0,3}(?:noch )?ein foto(?: vo[nm] " + SCENE + "| davon)?(?: bitte| jetzt| hier){0,2}"
            + "|nimm (?:bitte |mal |schnell |mir |uns ){0,3}(?:noch )?ein foto (?:vo[nm] " + SCENE + " |davon )?auf"
            + "|(?:(?:kannst|könntest|würdest) du|(?:können|könnten|würden) sie) (?:bitte |mal |schnell |mir |uns ){0,3}(?:noch )?ein foto (?:vo[nm] " + SCENE + " |davon )?"
            + "(?:machen|aufnehmen|schie(?:ß|ss)en)(?: bitte| jetzt){0,2}"
            + ")");

    // The camera opens and the person takes it: a selfie needs the front camera, which the app cannot choose.
    private static final java.util.regex.Pattern CAMERA_ONLY = java.util.regex.Pattern.compile("(?:"
            + ASK + "(?:take|snap) (?:(?:a|an|another|one|the|my) )?(?:quick )?selfie(?: of (?:me|us))?(?: for me| now| please){0,2}"
            + "|" + ASK + "take (?:a |another )?(?:photo|picture)(?: of (?:me|us))? with the (?:front|selfie) camera"
            + "|i want to take (?:a |another )?(?:photo|picture|selfie)"
            + "|(?:ota|otapa) (?:uusi )?selfie|(?:voitko|voisitko) ottaa selfien"
            + "|mache? (?:bitte |mal ){0,2}ein selfie|kannst du (?:bitte |mal ){0,2}ein selfie machen)");

    private static String photoWords(String line) {
        String s = line.trim().replace('\u2019', '\'').toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (s.length() > 120) return "";
        return s.replaceFirst("[.!?]+$", "").replaceFirst("[, ]+(?:please|kiitos|bitte)$", "")
                .replaceFirst("^(?:(?:hey|ok|okay|please|now|hei|hallo|bitte)[, ]+){1,3}", "").replace(" next to ", " beside ").replace(" close to ", " near ");
    }

    /** One photo with the phone's camera, however it is asked: the camera opens and its shutter is pressed. */
    static boolean photo(String line) {
        return PHOTO.matcher(photoWords(line)).matches();
    }

    static boolean cameraOnly(String line) {
        return CAMERA_ONLY.matcher(photoWords(line)).matches();
    }

    private static final String BROWSERS = "(?:google )?chrome|firefox|samsung internet|edge|opera|brave|(?:web )?browser";
    private static final java.util.regex.Pattern BROWSER_WITH = java.util.regex.Pattern.compile("(?i)^(?:open|launch|start) (?:the |my )?(" + BROWSERS
            + ")(?: (?:with|at|on|to|showing|and show(?: me)?)(?: (?:the )?(?:page|site|website|address))?(?: (.+))?)$");
    private static final String TYPES = "(?i).*\\b(?:type|write|enter) .*";
    private static final java.util.regex.Pattern SITE_IN = java.util.regex.Pattern.compile("(?i)^(?:open|go to|visit|show(?: me)?) (.+?) (?:in|on|with|using) (?:the |my )?(" + BROWSERS + ")((?:[,;]| and| then) .+)?$");

    /**
     * "open Chrome with localfrontier.app" and "open localfrontier.app in Chrome" become "open Chrome and go to localfrontier.app"
     * (27 Dec 2026). Empty while the address is still to come ("open Chrome with"). Everything else stays as it is.
     */
    private static String inBrowser(String t) {
        String s = t.replaceAll("(?i)\\blocal frontier ?(?:\\.| dot ) ?app\\b", "localfrontier.app").replaceAll("(?i)\\blocalfrontier dot app\\b", "localfrontier.app");
        String bare = s.replaceFirst("[.!, ]+$", ""), end = s.substring(bare.length());   // the end belongs to what is typed
        java.util.regex.Matcher m = BROWSER_WITH.matcher(bare);
        if (m.matches()) {
            if (m.group(2) == null) return bare.matches("(?i).* (?:on|and show|and show me)") ? s : "";
            String[] cut = m.group(2).split(JOIN, 2);
            String site = site(cut[0]);
            return site == null ? s : "open " + m.group(1) + " and go to " + site + (cut.length > 1 ? " and " + cut[1] + (cut[1].matches(TYPES) ? end : "") : "");
        }
        m = SITE_IN.matcher(bare);
        if (m.matches()) {
            String site = site(m.group(1));
            if (site != null) return "open " + m.group(2) + " and go to " + site + (m.group(3) == null ? "" : m.group(3) + (m.group(3).matches(TYPES) ? end : ""));
        }
        return s;
    }

    /** A web address as it is said or heard ("localfrontier dot app", "local frontier app" when a browser is named), or null. */
    private static String site(String said) {
        String w = said.trim().replaceAll("(?i) dot ", ".").replaceFirst("(?i)^(?:https?://)", "");
        if (w.matches("(?i)local ?frontier(?:[. ]app)?(?: (?:page|site|website))?")) return "localfrontier.app";
        // "show index.html in the browser", "show me README.md in Chrome": a file, and a question for the model.
        if (w.matches("(?i)[^/]+\\.(?:html?|md|js|ts|py|java|json|css|txt|log|pdf|png|jpe?g|svg|csv|xml|sh)")) return null;
        return w.matches("(?i)(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,24}(?:/[\\w./%+~-]*)?") ? w : null;
    }

    /** "post a story of the screenshot", "add the screenshot to my Instagram story and type ...": group 1 or 2 the verb, 3 what follows. */
    private static final java.util.regex.Pattern STORY = java.util.regex.Pattern.compile("(?i)(?:"
            + "(make|create|post|share|publish|add|start|open) (?:(?:a|an|my|the) )?(?:new )?(?:instagram )?story (?:of|with|from|using) (?:(?:the|this|that|my|a) )?(?:last )?screen ?shot"
            + "|(post|share|publish|put|add|upload) (?:(?:the|this|that|my) )?(?:last )?screen ?shot (?:to|in|into|on|onto|as) (?:(?:a|an|my|the) )?(?:new )?(?:instagram )?(?:story|instagram)"
            + ")(?: on instagram)?[.!]*(?:(?:,? and then|,? and|,? then|,) (.+))?");

    /** The steps, in order, or an empty list when any part is not a plain command. */
    static List<DirectCommand> parse(String line) {
        String t = line == null ? "" : line.replaceAll("\\s+", " ").trim();
        if (t.isEmpty() || t.length() > 200) return Collections.emptyList();
        // "Can you take a photo?" asks for one: checked before a question goes to the model (a tester, S26, 24 Dec 2026).
        if (photo(t)) return java.util.Arrays.asList(new DirectCommand("open_app", "camera"), new DirectCommand("tap", "shutter"));
        if (cameraOnly(t)) return Collections.singletonList(new DirectCommand("open_app", "camera"));
        // What is typed may itself be a question: "type is it good?".
        if (t.endsWith("?") && !t.matches("(?i)(?:(?:hey|ok|okay|please|now)[, ]+)*type .*")) {
            // A question goes to the model, unless Android itself has the answer: battery, next alarm, a sum.
            String q = QuickAction.parse(t.replaceFirst("(?i)^(?:(?:hey|ok|okay|please)[, ]+)+", ""));
            if (q != null && q.matches("(?:read|calc):.*")) return Collections.singletonList(new DirectCommand("quick", q));
            String w = weather(t.replaceFirst("(?i)^(?:(?:hey|ok|okay|please)[, ]+)+", "").replaceFirst("[?]+$", ""));
            return w != null ? Collections.singletonList(new DirectCommand("web_search", w)) : Collections.<DirectCommand>emptyList();
        }
        t = t.replaceFirst("(?i)^(?:(?:hey|ok|okay|please|now|(?:can|could) you)[, ]+)+", "");
        // "search Chrome for a pizza dough recipe" went to the model (28 Dec 2026).
        t = t.replaceFirst("(?i)^search (?:in |on |with |using )?(?:the )?(google chrome|chrome|firefox|samsung internet|browser) for (.+?)[.!]*$", "open $1 and search for $2");
        // A "please" at the end belongs to no command, except in what is typed (a reviewer: "send it please" did nothing).
        if (!t.matches("(?i)(.* )?(type|write) .*")) t = t.replaceFirst("(?i)[, ]+please[.!]*$", "");
        t = inBrowser(t);
        if (t.isEmpty()) return Collections.emptyList();
        // "swipe up" is heard as "swag up", "wipe up" or "swipe Bob" (RedMagic and Fold8, 27 Dec 2026). None of them means anything else.
        if (t.matches("(?i)(?:swipe|swag|swab|swiped|wipe|swype|swagg?ob) ?(?:up|bob|of|op)[.!]*|swagg?[oa]b[.!]*|sweet up[.!]*")) t = "swipe up";
        else if (t.matches("(?i)(?:swag|swab|swiped|swype) down[.!]*")) t = "swipe down";
        // "tap the first result" on a page of search results (a tester in Google, Fold8, 18 Dec 2026).
        java.util.regex.Matcher nth = java.util.regex.Pattern.compile("(?i)(?:tap|tab|top|click|press|open|select)(?: on)?(?: the)? "
                + "(first|second|third|fourth|fifth|1st|2nd|3rd|4th|5th|top) (?:search )?(?:result|link|one|recipe|page|site|website|article|(" + PICTURES + "))[.!]*").matcher(t);
        if (nth.matches()) {
            String w = nth.group(1).toLowerCase(Locale.ROOT);
            int k = w.startsWith("f") && w.equals("first") || w.equals("1st") || w.equals("top") ? 1 : w.equals("second") || w.equals("2nd") ? 2
                    : w.equals("third") || w.equals("3rd") ? 3 : w.equals("fourth") || w.equals("4th") ? 4 : 5;
            return Collections.singletonList(new DirectCommand("tap", (nth.group(2) == null ? RESULT : PICTURE) + k));
        }
        // "open a link", "open a pic", "tap on a picture" (a tester, hands in the dough, 28 Dec 2026): the first one. "tap the
        // photo" may be a button with that name, so find() looks for the word first.
        nth = java.util.regex.Pattern.compile("(?i)(?:(?:open|show|show me|select)(?: the| a| an| that| this)?|(?:tap|tab|top|click|press)(?: on)? (?:a|an|that|this)) "
                + "(?:(?:pizza |recipe )?(" + PICTURES + ")|(?:search )?(?:link|result|recipe))[.!]*").matcher(t);
        if (nth.matches()) return Collections.singletonList(new DirectCommand("tap", (nth.group(1) == null ? RESULT : PICTURE) + 1));
        // "show more" on Google's answer, "read more" on a page (a tester with his hands in the dough, 28 Dec 2026).
        java.util.regex.Matcher expand = java.util.regex.Pattern.compile("(?i)(show|see|read|load|view) (more|all|less)[.!]*").matcher(t);
        if (expand.matches()) return Collections.singletonList(new DirectCommand("tap", (expand.group(1) + " " + expand.group(2)).toLowerCase(Locale.ROOT)));
        // "send it", "send": the Send button, its confirm card as always (a review).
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
            java.util.regex.Matcher story = STORY.matcher(rest);
            if (story.matches()) {
                String verb = (story.group(1) == null ? story.group(2) : story.group(1)).toLowerCase(Locale.ROOT);
                List<DirectCommand> after = story.group(3) == null ? Collections.<DirectCommand>emptyList() : parse(story.group(3));
                if (story.group(3) != null && after.isEmpty()) return Collections.emptyList();
                // With words still to be written on it, it is only opened.
                out.add(new DirectCommand("story", verb.matches("post|share|publish") && after.isEmpty() ? "post screenshot" : "screenshot"));
                out.addAll(after);
                return out.size() > 5 ? Collections.<DirectCommand>emptyList() : out;
            }
            if (out.isEmpty() && rest.matches("(?i)(?:post|share|publish) (?:it|this|that|(?:the |my |this )?story)(?: (?:to|on|in|as) (?:my |the )?(?:instagram )?story)?(?: now)?[.!]*")) {
                out.add(new DirectCommand("story", "post"));
                return out;
            }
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
            // "open camera and take a photo": the camera once, then its shutter (a reviewer: it opened the camera twice).
            if (photo(two[0])) {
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
            // "Open the camera and take a selfie": the camera once.
            if (!(c.toString().equals("open_app:camera") && !out.isEmpty() && out.get(out.size() - 1).toString().equals("open_app:camera"))) out.add(c);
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
     * in three steps (a tester, Fold8, 18 Dec 2026). Empty when the screen has neither: then it is the model's.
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
        // (a reviewer, 18 Dec 2026). Elsewhere the line is the model's.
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
    static final String[] PHRASES = {"swipe up", "swipe down", "swipe left", "swipe right", "scroll to the top", "scroll to the bottom", "show notifications", "show recent apps", "quick settings",
            "mute", "unmute", "next song", "previous song", "pause the music", "take a screenshot", "post a story of the screenshot", "add the screenshot to my story", "post it", "show more", "tap on show more", "open the first link", "tap the first picture", "tap the first result", "brightness up", "turn off the flashlight", "stop the timer",
            "type", "press", "open the camera", "open Instagram", "open Settings and tap Battery", "tap", "tap on", "and tap", "long press", "scroll down",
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
        if (!best.matches("(?i)(?:(?:hey|ok|okay|please|now)[, ]+)*(?:open|launch|tap|tab|top|press|click|long press|hold|scroll|go|search|google|look up) .*")) {
            // A short line that is nothing as heard, with a phone setting or a tab among the other guesses: "previous tub", "previous tab".
            if (parse(best).isEmpty() && !best.endsWith("?") && best.split("\\s+").length <= 5)
                for (String g : guesses) {
                    List<DirectCommand> d = g == null ? Collections.<DirectCommand>emptyList() : parse(g);
                    if (d.size() == 1 && d.get(0).action.equals("quick") && g.trim().split("\\s+").length > 1) return g.trim();
                }
            return best;
        }
        for (String g : guesses) {
            if (g != null && !parse(g).isEmpty() && misheard(g).isEmpty()) return g.trim();
        }
        return best;
    }

    /** A spoken answer to a card: 1 yes, -1 no, 0 neither. Only the whole line counts, and a yes only when no other guess is a no. */
    static int answer(String line, List<String> also) {
        int a = answer(line);
        if (a > 0 && also != null) for (String g : also) if (answer(g) < 0) return 0;
        return a;
    }

    private static int answer(String line) {
        String t = line == null ? "" : line.replace('\u2019', '\'').toLowerCase(Locale.ROOT).replaceAll("[.,!?]", " ").replaceAll("\\s+", " ").trim();
        if (t.matches("(?:no )?(?:do not|don't|dont)(?: (?:do|post) it)?|no(?: thanks| thank you)?|cancel(?: it)?|not now")) return -1;
        return t.matches("(?:(?:yes|yeah|ok|okay) )?(?:please )?(?:do it|to it|post it|share it)(?: now| please)?|yes(?: please)?") ? 1 : 0;
    }

    private static DirectCommand typing(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:type|write|enter)(?: in)? (.+)$").matcher(s);
        if (!m.matches()) return null;
        String text = m.group(1).trim().replaceAll("^[\"“]|[\"”]$", "").replaceFirst("(?i)(?<=\\S),? question mark[.?]*$", "?");
        if (s.matches("(?i)enter (?:the|a|an|your|my|this|that|into) .*")) return null;   // "enter the room" is talk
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
        if (plain.isEmpty() || plain.equalsIgnoreCase("for") || plain.matches("(?i)(?:for )?(?:it|this|that|them|these|those|something)|(?:in|my|this|the page|here)\\b.*")) return null;
        return new DirectCommand(web ? "web_search" : "search", plain);
    }

    /** Apps by what they are for: the phone's own choice opens when no app has that name (PhoneControlService.kind). */
    static final String KINDS = "(?:e-?mails?|mail|calendar|camera|photos|pictures|gallery|browser|web browser|messages|texts|contacts|music|calculator|maps?|clock)";

    private static DirectCommand one(String part) {
        String s = part.trim().replaceAll("[.!]+$", "").replaceFirst("(?i)[, ]+please$", "").trim();
        String quick = QuickAction.parse(s);
        if (quick != null) return new DirectCommand("quick", quick);
        if (photo(s) || cameraOnly(s)) return new DirectCommand("open_app", "camera");
        String l = s.toLowerCase(Locale.ROOT);
        switch (l) {
            case "back": case "go back": case "navigate back": case "previous page":
            case "close recent apps": case "close recents": case "close app switcher": case "exit recent apps": case "hide recent apps": case "hide recents":
            case "hide keyboard": case "close keyboard": case "dismiss keyboard": case "hide the keyboard": case "close the keyboard": case "dismiss the keyboard":
            case "close menu": case "close the menu": case "close popup": case "close the popup": case "dismiss popup": case "dismiss the popup": case "close dialog": case "dismiss dialog":
                return new DirectCommand("back", "");
            case "close this app": case "close the app": case "close app": case "leave this app": case "leave the app":
            case "exit this app": case "exit the app": case "exit app":
            case "quit this app": case "quit the app": case "quit app":
            case "minimize this app": case "minimize the app": case "minimize app":
            case "home": case "go home": case "go to home": case "return home":
            case "home screen": case "go to the home screen": case "go to home screen":
            case "back to home screen": case "back to the home screen":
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
        if (l.matches("(?:scroll|go|jump|take me) (?:all the way )?(?:back )?(?:up )?to (?:the )?(?:very )?top(?: of the page)?|back to (?:the )?top")) return new DirectCommand("scroll", "top");
        if (l.matches("(?:scroll|go|jump|take me) (?:all the way )?(?:down )?to (?:the )?(?:very )?(?:bottom|end)(?: of the page)?")) return new DirectCommand("scroll", "bottom");
        // "show my photos", "open my last photo": the phone's own gallery.
        if (l.matches("(?:show|open)(?: me)? (?:my |the )?(?:photos|pictures|gallery)")) return new DirectCommand("open_app", "photos");
        if (l.matches("page down|move (?:the )?page down|scroll more|scroll down (?:a bit|a little|more)")) return new DirectCommand("scroll", "down");
        if (l.matches("page up|move (?:the )?page up|scroll up (?:a bit|a little|more)")) return new DirectCommand("scroll", "up");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(?:scroll|swipe)(?: (?:to the )?(up|down|left|right))?$").matcher(l);
        if (m.matches()) {
            // The finger goes up, so the page goes down: "swipe up" is "scroll down" (27 Dec 2026: "it should swipe in the window").
            if (l.startsWith("swipe")) {
                if (m.group(1) == null) return null;
                return new DirectCommand("scroll", m.group(1).equals("up") ? "down" : m.group(1).equals("down") ? "up" : m.group(1).equals("left") ? "right" : "left");
            }
            return new DirectCommand("scroll", m.group(1) == null ? "down" : m.group(1));
        }
        m = java.util.regex.Pattern.compile("(?i)^(open|launch|start|switch to|go to|tap on|tap|press|click on|click|long press|hold) (.+)$").matcher(s);
        if (!m.matches()) return null;
        String verb = m.group(1).toLowerCase(Locale.ROOT);
        String what = m.group(2).trim().replaceAll("^[\"“]|[\"”]$", "").replaceFirst("(?i)^the ", "").trim();
        if (what.isEmpty() || what.length() > 60) return null;
        // "go to Chrome", but not "go to the shop" or an address with more in it than the web form above takes.
        if ((verb.equals("go to") || verb.equals("start") || verb.equals("switch to"))
                && (!m.group(2).matches("[\\p{L}\\p{N}]+(?: [\\p{L}\\p{N}]+){0,2}")
                || m.group(2).matches("(?i)(?:the|my|a|an|next|previous|last|top|bottom|sleep|bed|new|chat|voice|listening|recording|video)\\b.*"))) return null;
        if (verb.equals("open") || verb.equals("launch") || verb.equals("start") || verb.equals("switch to") || verb.equals("go to")) {
            what = what.replaceFirst("(?i) app$", "").replaceFirst("(?i)^(?:my|a) (?=" + KINDS + "$)", "").trim();
            // Ordinary English idioms ("open source", "open minded", "open door", "open question") are not apps.
            if (verb.equals("open") && what.matches("(?i)(?:source|minded|door|window|question|mind|eyes|book|fire|air|ended|secret|house|market|space|loop|access)(?: (?:is|are|was|were|has|have|and|or|for|to|that|about)\\b.*)?")) return null;   // "Open source is useful", but "open Fire TV" is an app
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
            case "quick": return l.matches(".*\\b(timer|alarm|wake)\\b.*|.*\\bvolume\\b.*(\\d|\\b(to|at) [a-z]+([- ][a-z]+)?)") ? 0 : 600;   // "7" may go on with "30 pm", "volume to 5" with "0"
            // A tap waits for the end of the line: "tap Kim" may go on with "Lane" (a review, 18 Dec 2026).
            // A place or a song name may go on ("Alexander" ... "platz"): those wait for the end of the line.
            // An address that may go on ("news dot ycombinator" ... "dot com", "bbc dot co" ... "dot uk") waits as well.
            case "open_url":
                String u = steps.get(steps.size() - 1).value;
                if (u.matches("https://(www\\.google\\.com/maps/|www\\.youtube\\.com/results|open\\.spotify\\.com/search/).*")) return 0;
                return u.matches("https://[^/]+\\.(?:com|org|net|app|io|dev|ai|edu|gov|info|fi|de|uk|eu|fr|se|ee)(?:/.*)?") ? 600 : 0;
            case "open_app": return 600;
            default: return 0;
        }
    }

    // ── Stop ─────────────────────────────────────────────────────────────

    /** How long a line may still go on: "open", "type" and "search for" are never whole, a command is, talk may be either. */
    static long moreMs(String words) {
        String l = words == null ? "" : words.trim().toLowerCase(Locale.ROOT).replaceAll("[,.!?]+$", "");
        if (l.matches("(.*[ ,])?(and|then|the|to|with|at|for|my|a|an|open|launch|start|tap|press|click|type|write|enter|search|google|scroll|swipe|go|please|can you|could you)")) return 2000;
        java.util.regex.Matcher b = BROWSER_WITH.matcher(l.replaceFirst("^(?:(?:hey|ok|okay|please|now|(?:can|could) you)[, ]+)+", ""));
        if (b.matches() && b.group(2) == null) return 2000;   // "open Chrome on" ... the address
        return parse(l).isEmpty() ? 700 : 0;
    }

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
     * tap on the mic (a tester, Fold8, 19 Dec 2026: it said "not a phone command"). Other talk ("he said it's late")
     * still waits for the tap: anybody in the room may be talking.
     */
    static boolean looksLikeRequest(String heard) {
        return heard != null && heard.length() <= 200 && heard.trim().split("\\s+").length >= 2 && REQUEST.matcher(heard).matches();
    }

    /** "Stop listening" and its like name the microphone: it closes even when they also stop a command. */
    static boolean namesListening(String heard) {
        String t = String.join(" ", SensitiveAction.words(heard == null ? "" : heard));
        return t.matches("(ok |okay |hey |please |can you |could you )*(stop|cancel|pause|end|quit) (listening|the remote|the mic|the microphone)( please| now)?|(turn|switch) off (the |your )?(mic|microphone|remote|listening)|(turn|switch) (the |your )?(mic|microphone|remote|listening) off");
    }

    static boolean endsListening(String heard) {
        if (namesListening(heard)) return true;
        String t = String.join(" ", SensitiveAction.words(heard == null ? "" : heard));
        return t.matches("(ok |okay |hey |please )*(stop|stop listening|cancel|never mind|nevermind|that s all|thats all|thank you|thanks)( please)?");
    }

    // ── Finding the target ───────────────────────────────────────────────

    /**
     * Names apps give the same button: WhatsApp's "New chat" when the user says "new message" (a tester, Fold8, 18 Dec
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
    /** "tap the second picture" is tapped as "#picture:2". */
    static final String PICTURE = "#picture:";
    private static final String PICTURES = "pic|picture|photo|image";

    /**
     * The k-th picture that can be tapped, top to bottom: a link or button of some size with no words drawn in it, as the
     * recipe pictures on Google's results page (Chrome, Fold8, 28 Dec 2026). Google's own logo is 210 high. 0 when none.
     */
    static int nthPicture(ScreenDump d, int k) {
        if (d == null) return 0;
        List<Integer> items = new ArrayList<>();
        for (int id = 1; id <= d.ids.size(); id++) {
            ScreenNode n = d.ids.get(id - 1);
            if (n.enabled && n.clickable && !n.editable && !n.checkable && !n.scrollable
                    && n.right - n.left >= 250 && n.bottom - n.top >= 250 && !wordsIn(n)) items.add(id);
        }
        return nth(d, outermost(d, items), k);
    }

    /**
     * Where a finger opens a picture or a result: Google's page answers "done" to an accessibility click and stays put
     * (Fold8, 28 Dec 2026). A picture's middle; for a result its title, near the start of the words. Null for other taps.
     */
    static int[] spot(String label, ScreenNode n) {
        if (label == null || n == null || !label.matches("(?i)#.*|link|result|recipe|" + PICTURES)) return null;
        if (label.startsWith(PICTURE) || label.matches("(?i)" + PICTURES)) return new int[] {(n.left + n.right) / 2, (n.top + n.bottom) / 2};
        ScreenNode title = null;
        for (ScreenNode c : all(n, new ArrayList<>())) if (c != n && c.clickable && c.bottom - c.top >= 20 && !c.ownLabel().contains("http")) { title = c; break; }
        ScreenNode at = title == null ? n : title;
        return new int[] {at.left + Math.min((at.right - at.left) / 2, 160), (at.top + at.bottom) / 2};
    }

    private static List<ScreenNode> all(ScreenNode n, List<ScreenNode> out) {
        if (!n.visible) return out;
        out.add(n);
        for (ScreenNode c : n.children) all(c, out);
        return out;
    }

    private static boolean wordsIn(ScreenNode n) {
        for (ScreenNode c : n.children) if (c.visible && (!ScreenNode.clean(c.text).isEmpty() || wordsIn(c))) return true;
        return false;
    }

    private static int nth(ScreenDump d, List<Integer> items, int k) {
        java.util.Collections.sort(items, (a, b) -> d.ids.get(a - 1).top != d.ids.get(b - 1).top
                ? Integer.compare(d.ids.get(a - 1).top, d.ids.get(b - 1).top) : Integer.compare(d.ids.get(a - 1).left, d.ids.get(b - 1).left));
        return k >= 1 && k <= items.size() ? items.get(k - 1) : 0;
    }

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
            // Chrome also gives what is scrolled out of the page, as items with no height.
            if (n.bottom - n.top < 20 && n.bottom + n.top > 0) continue;
            if (shown.contains("https://") || shown.contains("http://")) items.add(id);
        }
        return nth(d, outermost(d, items), k);
    }

    /**
     * The shutter of a camera app that gives it no words (REDMAGIC's com.android.camera, 25 Dec 2026), for "take a photo"
     * only: enabled, clickable, with no words on it or in it, its centre within 12% of the screen's width from the middle
     * and in the lowest quarter; the largest of several. Its id, a new one when the dump left it out; 0 when there is none.
     */
    static int bareShutter(ScreenDump d, int width, int height) {
        if (d == null || !d.pkg.toLowerCase(Locale.ROOT).contains("camera")) return 0;
        ScreenNode best = bareShutter(d.root, width, height, null);
        if (best == null) return 0;
        best.shown = "the shutter";
        int at = d.ids.indexOf(best);
        if (at < 0) {
            at = d.ids.size();
            d.ids.add(best);
        }
        return at + 1;
    }

    private static ScreenNode bareShutter(ScreenNode n, int width, int height, ScreenNode best) {
        if (n == null || !n.visible) return best;
        long x = n.left + (long) n.right, y = n.top + (long) n.bottom;   // twice the centre
        if (n.clickable && n.enabled && area(n) > (best == null ? 0 : area(best)) && Math.abs(x - width) <= 0.24 * width
                && y >= 1.5 * height && y <= 2L * height && wordless(n)) best = n;
        for (ScreenNode c : n.children) best = bareShutter(c, width, height, best);
        return best;
    }

    private static long area(ScreenNode n) {
        return Math.max(0L, n.right - n.left) * Math.max(0L, n.bottom - n.top);
    }

    /** No words on it or on anything visible in it. A password field counts as having some. */
    private static boolean wordless(ScreenNode n) {
        if (n.password || !n.ownLabel().isEmpty()) return false;
        for (ScreenNode c : n.children) if (c.visible && !wordless(c)) return false;
        return true;
    }

    static List<Integer> find(ScreenDump d, String label) {
        if (label != null && label.startsWith(RESULT)) {
            String k = label.substring(RESULT.length());   // typed by hand it can be anything
            int id = k.matches("[1-9]") ? nthResult(d, Integer.parseInt(k)) : 0;
            return id == 0 ? new ArrayList<Integer>() : new ArrayList<>(Collections.singletonList(id));
        }
        if (label != null && label.startsWith(PICTURE)) {
            String k = label.substring(PICTURE.length());
            int id = k.matches("[1-9]") ? nthPicture(d, Integer.parseInt(k)) : 0;
            return id == 0 ? new ArrayList<Integer>() : new ArrayList<>(Collections.singletonList(id));
        }
        List<Integer> own = findWords(d, label);
        // "tap the picture", "tap the link" with no button of that one name.
        if (own.size() != 1 && label != null && label.matches("(?i)" + PICTURES + "|link|result|recipe")) {
            int id = label.matches("(?i)" + PICTURES) ? nthPicture(d, 1) : nthResult(d, 1);
            if (id != 0) return new ArrayList<>(Collections.singletonList(id));
        }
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
     * A name as speech spells it: "kim laine" for "Kim Lane" (a tester's WhatsApp test, 18 Dec 2026). The one item on
     * the screen whose first words are within a letter or two of what was said; none when two are that close.
     */
    static List<Integer> near(ScreenDump d, String label) {
        List<Integer> out = new ArrayList<>();
        // "K I M L A N E" spelled out and "kim laine" are both compared without spaces.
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
        // "kim laine" with Kim Lane (1 off) and Kim Land (2 off) on screen picks neither (a reviewer's W6, over
        // a reviewer's 1-beats-2); an exact name still beats one 2 letters off.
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
     * matches that no other match encloses; two separate rows of the same name stay two ("ki laine" in WhatsApp found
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
            // In a messaging app a row is a name and then a message: "tap Kim Lane" is the name, never a chat whose
            // last message mentions Kim Lane (a review, 18 Dec 2026).
            if (SensitiveAction.messagingPackage(d.pkg)) all = first;
            int rank = first.equals(want) || all.equals(want) ? 0 : all.startsWith(want + " ") ? 1
                    : (" " + all + " ").contains(" " + want + " ") ? 2
                    : (" " + norm(SensitiveAction.idWords(n.viewId)) + " ").contains(" " + want + " ") ? 3 : 5;
            if (rank > bestRank || rank == 5) continue;
            if (rank < bestRank) best.clear();
            bestRank = rank;
            best.add(id);
        }
        // "search for Kim", then "tap Kim Lane": the search box holds the same words as the contact. One taps the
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

    /** The button that turns the mode on ("Turn on now") or off on a mode's own page, 0 when there is none (Android 15 and later). */
    static int modeButton(ScreenDump d, boolean on) {
        return d != null && (" " + norm(d.allText) + " ").contains(" do not disturb ") ? exact(d, on ? "turn on(?: now)?" : "turn off(?: now)?") : 0;
    }

    /** The row "Do Not Disturb" in the list on the "Modes" page, 0 elsewhere. */
    static int modeRow(ScreenDump d) {
        return d != null && (" " + norm(d.allText) + " ").contains(" modes ") ? exact(d, "do not disturb(?: .*)?") : 0;   // "Do Not Disturb ON" while it is on
    }

    /** "Turn on" in the box that asks for how long Do not disturb stays on (Samsung, and Android 15 and later); 0 with no such box. */
    static int dndBox(ScreenDump d) {
        return d != null && norm(d.allText).matches(".*\\b(for how long|until (i|you) turn (it )?off)\\b.*") ? exact(d, "turn on|on|ok|done") : 0;
    }

    /** The button that ends the running timer on the clock app's timer page; 0 when there is none, or more than one. */
    static int timerButton(ScreenDump d) {
        int id = exact(d, "(?:cancel|stop|reset|delete)(?: (?:the )?timer)?");
        return id > 0 && d.ids.get(id - 1).enabled ? id : 0;
    }

    /** The one button of a clock app's first-use tip, which covers the timers (RedMagic, 28 Dec 2026); 0 when there is none. */
    static int clockTip(ScreenDump d) {
        return d == null || !d.pkg.contains("clock") || timerButton(d) > 0 ? 0 : exact(d, "got it");
    }

    private static int exact(ScreenDump d, String words) {
        if (d == null) return 0;
        // Word for word: find() is forgiving, and takes "Turn on now" for "Turn off now".
        int found = 0;
        for (int k = 1; k <= d.ids.size(); k++) {
            if (!norm(d.ids.get(k - 1).shown).matches(words)) continue;
            if (found != 0) return 0;
            found = k;
        }
        return found;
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
