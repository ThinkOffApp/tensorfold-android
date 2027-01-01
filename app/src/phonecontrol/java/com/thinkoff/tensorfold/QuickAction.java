package com.thinkoff.tensorfold;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everyday things Android does in one step, with no screen to read: "set a timer for 5 minutes", "wake me at 7:30",
 * "turn on the flashlight", "volume up", "show my notifications", "take a screenshot". Plain Java, tested off the phone;
 * PhoneControlService carries them out. Only for lines the user said or typed, like every DirectCommand.
 */
final class QuickAction {
    private QuickAction() {
    }

    private static final String[] SMALL = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
    private static final String[] TENS = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};

    /**
     * "timer:300" (seconds), "alarm:07:30", "torch:on", "torch:off", "volume:up", "volume:down", "volume:mute",
     * "volume:unmute", "show:notifications", "show:recents", "show:quick settings", "screenshot", "media:pause|play|next|previous",
     * "lock"; or null.
     */
    static String parse(String line) {
        String l = line.toLowerCase(Locale.ROOT).trim().replaceAll("[.!]+$", "").replaceFirst("[, ]+please$", "")
                .replaceAll("\\b(a|p)\\.? ?m\\b\\.?", "$1m").replaceAll("\\s+", " ").trim();
        // a reviewer's spoken test lines: "In Settings, tell me the battery percentage", "... dark mode only if it's off".
        String plain = l.replaceAll("[?]+$", "").replace('’', '\'').replaceFirst("^in (?:the )?settings,? ", "")
                .replaceFirst(",? (?:in|from) (?:the )?settings$", "").replaceFirst(",? only if (?:it's|it is) (?:off|on)$", "").trim();
        String read = read(plain);
        if (read != null) return read;
        String flip = flip(plain);
        if (flip != null) return flip;
        if (l.matches("(turn|switch) on (the |my )?(flashlight|flash light|torch)|(turn|switch) (the |my )?(flashlight|flash light|torch) on"
                + "|(flashlight|torch) on")) return "torch:on";
        if (l.matches("(turn|switch) off (the |my )?(flashlight|flash light|torch)|(turn|switch) (the |my )?(flashlight|flash light|torch) off"
                + "|(flashlight|torch) off")) return "torch:off";
        if (l.matches("(turn |put )?(the )?volume up|turn up (the )?volume|turn it up|louder")) return "volume:up";
        if (l.matches("(turn |put )?(the )?volume down|turn down (the )?volume|turn it down|quieter")) return "volume:down";
        if (l.matches("mute|mute (the )?(phone|sound|music|volume|media|audio)|sound off|turn off (the )?sound|silence (the )?phone")) return "volume:mute";
        Matcher vol = Pattern.compile("^(?:set|turn|put) (?:the )?volume (?:to|at|up to) (\\d{1,3}) ?(?:%|percent|per cent)$|^(?:set |turn |put )?(?:the )?volume (?:to |at )?(\\d{1,3}) ?(?:%|percent|per cent)$").matcher(l);
        if (vol.matches()) {
            int pct = Integer.parseInt(vol.group(1) != null ? vol.group(1) : vol.group(2));
            if (pct <= 100) return "volume:" + pct;
        }
        // "Set volume to fifty percent" is heard as "Set volume to 50", on two phones (28 Dec 2026). Without a verb or "to" it is no command: "volume 3".
        vol = Pattern.compile("^(?:set|turn|put) (?:the )?volume (?:to |at |up to |down to )?(\\d{1,3}|[a-z]+(?:[- ][a-z]+)?)(?: ?(?:%|percent|per cent))?$|^(?:the )?volume (?:to|at) (\\d{1,3}|[a-z]+(?:[- ][a-z]+)?)(?: ?(?:%|percent|per cent))?$").matcher(l);
        if (vol.matches()) {
            String said = vol.group(1) != null ? vol.group(1) : vol.group(2);
            double pct = said.matches("an?|half an") ? -1 : said.matches("(?:a|one) hundred") ? 100 : number(said.replaceFirst(" per(?:cent)?$", ""));
            if (pct >= 0 && pct <= 100) return "volume:" + Math.round(pct);
        }
        if (l.matches("(set |turn |put )?(the )?volume (to |at )?(max|maximum|full|the max)|max(imum)? volume|full volume")) return "volume:100";
        if (l.matches("record (a )?video|take (a )?video|film (this|a video)|start (a )?video( recording)?|open the video camera")) return "video";
        if (l.matches("unmute|unmute (the )?(phone|sound|music|volume|media|audio)|sound on|turn on (the )?sound")) return "volume:unmute";
        if (l.matches("(?:(?:show|open|pull down|check) (?:me )?)?(?:the |my )?notifications?(?: (?:panel|shade|drawer|bar))?")) return "show:notifications";
        if (l.matches("(?:(?:show|open) (?:me )?)?(?:the |my )?(?:(?:recent|open|running) apps|recents|app switcher)|switch apps?")) return "show:recents";
        // The app before this one, as a double press of the recents key does (Chuteless, 19 Dec 2026).
        if (l.matches("(go |switch |take me )?back to (the |my )?(previous|last|other) app|(the )?(previous|last) app|switch back|open the (previous|last) app")) return "show:last app";
        // A timer that is ringing; a running one is the clock app's to cancel (AlarmClock has no intent for that).
        if (l.matches("(stop|dismiss|silence|turn off|shut off|end|cancel) (the |my |that )?timer|timer off")) return "timer:stop";
        if (l.matches("(?:show|open)(?: me)? (?:my |the )?timers?")) return "timer:show";
        if (l.matches("(stop|dismiss|silence|turn off|shut off|cancel) (the |my |that )?alarm|alarm off")) return "alarm:stop";
        if (l.matches("snooze(?: (?:the |my )?alarm)?")) return "alarm:snooze";
        if (l.matches("(?:(?:show|open|pull down) (?:me )?)?(?:the |my )?(?:quick settings|control center|quick panel)")) return "show:quick settings";
        // "Close notifications" went to the model on the RedMagic (27 Dec 2026).
        if (l.matches("(?:close|hide|dismiss) (?:the |my )?(?:notifications?(?: (?:panel|shade|drawer|bar))?|quick settings|control center|quick panel|panel)")) return "show:nothing";
        if (l.matches("select all(?: (?:text|the text))?")) return "edit:select_all";
        if (l.matches("deselect|unselect|clear selection")) return "edit:deselect";
        if (l.matches("copy(?: (?:this|that|text|the text|it))?")) return "edit:copy";
        if (l.matches("cut(?: (?:this|that|text|the text|it))?")) return "edit:cut";
        if (l.matches("paste(?: (?:text|the text|it|here))?")) return "edit:paste";
        if (l.matches("undo(?: (?:that|it|typing))?")) return "edit:undo";
        if (l.matches("(?:clear|erase) (?:the |all )?(?:text|field)|delete all(?: text)?")) return "edit:clear";
        if (l.matches("backspace|(?:delete|erase) (?:the )?last word")) return "edit:delete_word";
        if (l.matches("(?:reload|refresh)(?: (?:the |this )?page)?")) return "browser:reload";
        if (l.matches("(?:open )?(?:a )?new tab")) return "browser:new_tab";
        if (l.matches("close (?:this |the )?tab")) return "browser:close_tab";
        if (l.matches("(?:(?:go to|switch to) (?:the )?)?next tab")) return "browser:next_tab";
        if (l.matches("(?:(?:go to|switch to) (?:the )?)?(?:previous|prev|last) tab")) return "browser:prev_tab";
        if (l.matches("take (a |another )?screen ?shot( of (this|it|that|the (page|screen|recipe)|this (page|screen|recipe)))?|screen ?shot")) return "screenshot";
        // Music and video in whatever app plays them, and the lock button: one key each, no screen (Chuteless, 19 Dec 2026).
        String media = media(plain);
        if (media != null) return media;
        if (l.matches("lock (the |my )?(screen|phone)|lock it|turn (off )?the screen off|turn off the screen")) return "lock";
        if (l.matches("(increase|raise|turn up|more) (the |my |screen )*brightness|(the |screen )?brightness up|brighter|make (it|the screen) brighter")) return "brightness:up";
        if (l.matches("(decrease|lower|reduce|turn down|less) (the |my |screen )*brightness|(the |screen )?brightness down|dimmer|dim the screen|make (it|the screen) (darker|dimmer)")) return "brightness:down";
        if (l.matches("(set )?(the )?brightness (to )?(max|maximum|full|100( percent|%)?)|max(imum)? brightness|full brightness")) return "brightness:max";
        if (l.matches("(set )?(the )?brightness (to )?(min|minimum|lowest)|min(imum)? brightness|lowest brightness")) return "brightness:min";
        String bp = brightnessPercent(l);
        if (bp != null) return bp;
        if (l.matches("(?:show|open)(?: me)? (?:my |the )?alarms?")) return "alarm:show";
        String t = timer(l);
        return t != null ? t : alarm(l);
    }

    // ── Settings switches, read-outs and sums: tier 1 of Chuteless, no model ──────────────────

    private static final String SWITCHES = "(wi-?fi|wlan|wireless|bluetooth|dark mode|dark theme|night mode|battery saver|battery saving(?: mode)?"
            + "|power saving(?: mode)?|power saver|low power mode|do not disturb|don't disturb|dnd|airplane mode|aeroplane mode|flight mode"
            + "|location|location services|gps)";

    /**
     * "media:pause", "media:play", "media:next", "media:previous"; or null. "stop" alone is phone control's own stop, and a
     * bare "next", "skip" or "previous" is more often a button on the screen (a setup page, an ad) than a song.
     */
    private static String media(String l) {
        if (l.matches("pause|pause (the |my )?(music|song|video|podcast|playback|audio|it)|stop (the |my )?(music|song|playback|video|podcast|audio)|stop playing")) return "media:pause";
        if (l.matches("play|resume|unpause|continue playing|resume (the |my )?(music|song|video|podcast|playback)|play (the |my |some )?music"
                + "|(start|keep) (the )?music( playing)?")) return "media:play";
        if (l.matches("skip (this song|this track|the song|the track|song|track)|next (song|track|video|episode)"
                + "|play the next (song|track|video|episode|one)")) return "media:next";
        if (l.matches("previous (song|track|video|episode)|last (song|track)|play the previous (song|track|video|one)"
                + "|go back (a|one) (song|track)")) return "media:previous";
        return null;
    }

    /** "switch:wifi:on", "switch:bluetooth:off", "switch:dark:on", "switch:saver:on"; or null. */
    private static String flip(String l) {
        Matcher m = Pattern.compile("^(?:(?:turn|switch|put) (on|off) (?:the |my )?" + SWITCHES + "|(?:turn|switch|put) (?:the |my )?" + SWITCHES
                + " (on|off)|" + SWITCHES + " (on|off)|(enable|disable) (?:the |my )?" + SWITCHES + ")$").matcher(l);
        if (!m.matches()) return null;
        String state = m.group(1) != null ? m.group(1) : m.group(4) != null ? m.group(4) : m.group(6) != null ? m.group(6)
                : m.group(7).equals("enable") ? "on" : "off";
        String what = m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(5) != null ? m.group(5) : m.group(8);
        String kind = what.startsWith("blue") ? "bluetooth" : what.matches("dark.*|night.*") ? "dark"
                : what.matches("wi-?fi|wlan|wireless") ? "wifi" : what.matches("do not disturb|don't disturb|dnd") ? "dnd"
                : what.matches("airplane mode|aeroplane mode|flight mode") ? "airplane" : what.matches("location.*|gps") ? "location" : "saver";
        return "switch:" + kind + ":" + state;
    }

    /** The switch's name as the chat shows it. */
    static String switchName(String kind) {
        switch (kind) {
            case "wifi": return "Wi-Fi";
            case "bluetooth": return "Bluetooth";
            case "dark": return "Dark mode";
            case "dnd": return "Do not disturb";
            case "airplane": return "Airplane mode";
            case "location": return "Location";
            default: return "Power saving";
        }
    }

    /** What the switch is called on Settings pages, Samsung's words and stock Android's. */
    static String[] switchLabels(String kind) {
        switch (kind) {
            case "wifi": return new String[] {"Wi-Fi", "Use Wi-Fi", "WLAN"};
            case "bluetooth": return new String[] {"Bluetooth", "Use Bluetooth"};
            case "dark": return new String[] {"Dark mode", "Dark theme", "Use Dark theme", "Dark"};
            case "dnd": return new String[] {"Do not disturb", "Do Not Disturb", "Use Do Not Disturb"};
            case "airplane": return new String[] {"Airplane mode", "Aeroplane mode", "Flight mode"};
            case "location": return new String[] {"Location", "Use location", "Use Location"};
            default: return new String[] {"Power saving", "Battery Saver", "Use Battery Saver", "Use Power saving", "Power saving mode"};
        }
    }

    private static final String NUM = "(-?\\d+(?:[.,]\\d+)?)";

    /** "read:battery", "read:alarm", "read:time", "read:date", "calc:37*14"; or null. Questions too: these answer, they change nothing. */
    private static String read(String l) {
        if (l.matches("(?:what(?:'s| is) )?(?:my |the )?(?:phone'?s? )?battery(?: level| percentage| charge| status)?(?: now)?"
                + "|how much battery(?: do i have| is left| have i got)?(?: left)?|(?:check|show|tell me) (?:my |the )?battery(?: level| percentage)?"
                + "|how (?:full|charged) is (?:my |the )?(?:phone|battery)")) return "read:battery";
        if (l.matches("(?:when|what time) is (?:my )?(?:next )?alarm(?: set for| set)?|(?:what(?:'s| is) )?my next alarm|next alarm"
                + "|(?:when|what time) (?:does|will) my (?:next )?alarm (?:go off|ring)|do i have an alarm(?: set)?|is my alarm set")) return "read:alarm";
        if (l.matches("(?:(?:what(?:'s| is)|tell me|check|show me|read) )?(?:my |the )?(?:current )?screen (?:timeout|time out|off time)(?: value| setting)?(?: now)?"
                + "|(?:find|open) (?:the )?screen (?:timeout|time out),? (?:and )?(?:tell me|read) (?:the |its )?(?:current )?(?:value|setting)"
                + "|how long (?:until|before) (?:my |the )?screen (?:turns off|goes dark|sleeps)")) return "read:timeout";
        if (l.matches("what(?:'s| is) the time|what time is it|current time|tell me the time")) return "read:time";
        if (l.matches("what(?:'s| is) (?:the |today'?s )?date|what day is it(?: today)?|today'?s date")) return "read:date";
        Matcher m = Pattern.compile("^(?:what(?:'s| is) |calculate |compute |how much is )?" + NUM
                + " (plus|\\+|minus|-|times|x|\\*|×|multiplied by|divided by|/|÷|over) " + NUM + "(?: equals?)?$").matcher(l);
        if (m.matches()) return calc(m.group(1), m.group(2), m.group(3));
        // "15 percent of 80", "what's 20% of 45.50" (Chuteless pass, 19 Dec 2026).
        m = Pattern.compile("^(?:what(?:'s| is) |calculate |how much is )?" + NUM + " ?(?:%|percent|per cent) of " + NUM + "$").matcher(l);
        if (m.matches()) return maybeThousands(m.group(1)) || maybeThousands(m.group(2)) ? null
                : "calc:" + m.group(1).replace(',', '.') + "%" + m.group(2).replace(',', '.');
        m = Pattern.compile("^(?:(?:use|with|on) (?:the |my )?calculator(?: to)?,? )?(multiply|add|subtract|divide) " + NUM
                + " (by|and|to|from|with) " + NUM + "(?:,? (?:with|on|in) (?:the |my )?calculator)?(?:,? and read the (?:display|result|answer))?$").matcher(l);
        if (!m.matches()) return null;
        switch (m.group(1)) {
            case "multiply": return m.group(3).matches("by|and|with") ? calc(m.group(2), "*", m.group(4)) : null;
            case "add": return m.group(3).matches("and|to|with") ? calc(m.group(2), "+", m.group(4)) : null;
            case "subtract": return m.group(3).equals("from") ? calc(m.group(4), "-", m.group(2)) : null;
            default: return m.group(3).equals("by") ? calc(m.group(2), "/", m.group(4)) : null;
        }
    }

    /** "1,200" is 1200 in English and 1.2 in Finnish and German ("1.200" the other way round): the model answers those. */
    private static boolean maybeThousands(String n) { return n.matches("-?[1-9]\\d{0,2}[.,]\\d{3}"); }

    private static String calc(String a, String op, String b) {
        if (maybeThousands(a) || maybeThousands(b)) return null;
        char o = op.matches("plus|\\+") ? '+' : op.matches("minus|-") ? '-' : op.matches("times|x|\\*|×|multiplied by") ? '*' : '/';
        return "calc:" + a.replace(',', '.') + o + b.replace(',', '.');
    }

    /** "37 × 14 = 518": exact for + − ×, ten places for ÷. */
    static String sum(String calc) {
        Matcher m = Pattern.compile("^(-?[\\d.]+)([-+*/%])(-?[\\d.]+)$").matcher(calc);
        if (!m.matches()) return "I couldn't work that out";
        if (m.group(2).equals("%")) {
            java.math.BigDecimal p = new java.math.BigDecimal(m.group(1)), of = new java.math.BigDecimal(m.group(3));
            String r = p.multiply(of).divide(java.math.BigDecimal.valueOf(100), 10, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
            return p.stripTrailingZeros().toPlainString() + "% of " + of.stripTrailingZeros().toPlainString() + " = " + (r.equals("-0") ? "0" : r);
        }
        java.math.BigDecimal a = new java.math.BigDecimal(m.group(1)), b = new java.math.BigDecimal(m.group(3)), r;
        char o = m.group(2).charAt(0);
        if (o == '/' && b.signum() == 0) return "I can't divide by zero";
        r = o == '+' ? a.add(b) : o == '-' ? a.subtract(b) : o == '*' ? a.multiply(b) : a.divide(b, 10, java.math.RoundingMode.HALF_UP);
        String sign = o == '*' ? "×" : o == '/' ? "÷" : o == '-' ? "−" : "+";
        String out = r.stripTrailingZeros().toPlainString();
        return a.stripTrailingZeros().toPlainString() + " " + sign + " " + b.stripTrailingZeros().toPlainString() + " = " + (out.equals("-0") ? "0" : out);
    }

    private static final String NUMBER = "(\\d{1,4}(?:[.,]5)?|half an|an?|[a-z]+(?:[- ][a-z]+)?)";
    private static final Pattern PART = Pattern.compile("^" + NUMBER + "[- ]?(hours?|hrs?|h|minutes?|mins?|min|seconds?|secs?|sec)\\b(?:,? and |,? )?");

    private static String timer(String l) {
        String rest = null;
        // "set a timer for 5 minutes", "timer 10 minutes", "set a timer 5 minutes", "a 10 minute timer" (Chuteless, 19 Dec 2026).
        Matcher m = Pattern.compile("^(?:(?:set|start)(?: me)?(?: a| the| my)? )?timer (?:(?:for|of|to) )?(.+)$").matcher(l);
        if (m.matches()) rest = m.group(1);
        else {
            m = Pattern.compile("^(?:(?:set|start)(?: me)? )?(?:an?|the) (.+?)[- ]timer$|^(?:set|start)(?: me)? (.+?)[- ]timer$").matcher(l);
            if (m.matches()) rest = m.group(1) != null ? m.group(1) : m.group(2);
        }
        if (rest == null) return null;
        double seconds = 0;
        while (!rest.isEmpty()) {
            m = PART.matcher(rest);
            if (!m.find()) return null;
            double n = number(m.group(1));
            if (n < 0) return null;
            char u = m.group(2).charAt(0);
            seconds += n * (u == 'h' ? 3600 : u == 'm' ? 60 : 1);
            rest = rest.substring(m.end()).trim();
        }
        return seconds < 1 || seconds > 86400 ? null : "timer:" + Math.round(seconds);
    }

    /** A clock time only: "tomorrow", "on Monday" and the like are left to the model. */
    private static String alarm(String l) {
        l = l.replaceFirst("(?<=\\b(?:for|at|to) )(\\d{1,2}) (\\d{2})(?!\\d)", "$1:$2");   // "seven thirty" is written "7 30" at times
        Matcher m = Pattern.compile("^(?:set(?: me)?(?: an| the| my)? alarm (?:for|at|to)|wake me(?: up)? at) "
                + "(noon|midnight|\\d{1,2}|[a-z]+)(?:[:.](\\d{2}))?(?: o'?clock)?(?: ?(am|pm|in the morning|in the evening))?$").matcher(l);
        if (!m.matches()) return null;
        if (m.group(1).equals("noon") || m.group(1).equals("midnight")) {
            return m.group(2) == null && m.group(3) == null ? "alarm:" + (m.group(1).equals("noon") ? "12:00" : "00:00") : null;
        }
        int h = (int) number(m.group(1)), min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
        if (m.group(1).matches("an?") || h < 0 || h > 23 || min > 59) return null;
        String half = m.group(3);
        if (half != null) {
            if (h < 1 || h > 12) return null;
            boolean pm = half.equals("pm") || half.endsWith("evening");
            h = h % 12 + (pm ? 12 : 0);
        }
        return String.format(Locale.ROOT, "alarm:%02d:%02d", h, min);
    }

    private static String brightnessPercent(String l) {
        String s = l.replaceFirst(" ?(?:%|percent|per cent)$", "").trim();
        Matcher m = Pattern.compile("^(?:(?:set|sat|said|sit|turn|put|change) )?(?:the |my |screen )*brightness (?:(?:to|two|at) )?(\\d{1,3}|[a-z]+(?:[- ][a-z]+)?)$").matcher(s);
        if (!m.matches()) return null;
        String raw = m.group(1).trim();
        int pct;
        if (raw.equals("hundred") || raw.equals("one hundred")) pct = 100;
        else {
            double v = number(raw);
            if (v < 0 || v > 100 || v != Math.floor(v)) return null;
            pct = (int) Math.round(v);
        }
        return pct == 100 ? "brightness:max" : "brightness:" + pct;
    }

    /** "5", "2.5", "five", "twenty five", "a", "half an"; -1 when it is no number. */
    static double number(String s) {
        if (s.matches("\\d+([.,]\\d)?")) return Double.parseDouble(s.replace(',', '.'));
        if (s.equals("a") || s.equals("an")) return 1;
        if (s.equals("half an")) return 0.5;
        String[] w = s.split("[- ]");
        int n = 0;
        for (int k = 0; k < w.length; k++) {
            int v = -1;
            for (int i = 0; i < SMALL.length; i++) if (SMALL[i].equals(w[k])) v = i;
            if (k == 0) for (int i = 0; i < TENS.length; i++) if (TENS[i].equals(w[k])) v = 20 + 10 * i;
            if (v < 0 || k == 1 && (n < 20 || v < 1 || v > 9) || k > 1) return -1;
            n += v;
        }
        return n;
    }

    /** What the chat shows for it. */
    static String shown(String quick) {
        String[] p = quick.split(":", 2);
        switch (p[0]) {
            case "timer": {
                if (p[1].equals("stop")) return "Timer stopped";
                if (p[1].equals("show")) return "Showing timers";
                long s = Long.parseLong(p[1]), h = s / 3600, m = s % 3600 / 60, r = s % 60;
                String t = (h > 0 ? h + " h " : "") + (m > 0 ? m + " min " : "") + (r > 0 ? r + " s" : "");
                return "Timer set for " + t.trim();
            }
            case "alarm": return p[1].equals("show") ? "Showing alarms"
                    : p[1].equals("stop") ? "Alarm dismissed"
                    : p[1].equals("snooze") ? "Alarm snoozed" : "Alarm set for " + p[1];
            case "calc": return sum(p[1]);
            case "switch": {
                String[] k = p[1].split(":");
                return switchName(k[0]) + " " + k[1];
            }
            case "torch": return "Flashlight " + p[1];
            case "volume": return p[1].equals("mute") ? "Sound muted" : p[1].equals("unmute") ? "Sound back on"
                    : p[1].matches("\\d+") ? "Volume at " + p[1] + "%" : "Volume " + p[1];
            case "video": return "Video camera open";
            case "show": return p[1].equals("last app") ? "Back to the previous app"
                    : p[1].equals("nothing") ? "Closed the panel" : "Showing " + (p[1].equals("recents") ? "recent apps" : p[1]);
            case "media": return p[1].equals("pause") ? "Paused" : p[1].equals("play") ? "Playing" : p[1].equals("next") ? "Next track" : "Previous track";
            case "lock": return "Screen locked";
            case "brightness": return p[1].equals("max") ? "Brightness at full" : p[1].equals("min") ? "Brightness at lowest"
                    : p[1].matches("\\d+") ? "Brightness at " + p[1] + "%" : "Brightness " + p[1];
            case "edit": return p[1].equals("select_all") ? "Selected all"
                    : p[1].equals("deselect") ? "Cleared selection"
                    : p[1].equals("copy") ? "Copied"
                    : p[1].equals("cut") ? "Cut"
                    : p[1].equals("paste") ? "Pasted"
                    : p[1].equals("clear") ? "Cleared text"
                    : p[1].equals("delete_word") ? "Deleted last word" : "Undid";
            case "browser": return p[1].equals("reload") ? "Reloaded page"
                    : p[1].equals("new_tab") ? "New tab"
                    : p[1].equals("close_tab") ? "Closed tab"
                    : p[1].equals("next_tab") ? "Next tab" : "Previous tab";
            default: return "Screenshot taken";
        }
    }
}
