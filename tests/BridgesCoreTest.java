package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/** BridgesCore against the iPhone app's own tests (MailDates, AgentToolsCore, VoiceConfirm, LoopGuard). */
public final class BridgesCoreTest {
    private static int checks = 0;
    private static void check(boolean value, String what) {
        checks++;
        if (!value) throw new AssertionError(what);
    }
    private static boolean eq(Object a, Object b) { return a == null ? b == null : a.equals(b); }

    private static final TimeZone BERLIN = TimeZone.getTimeZone("Europe/Berlin");
    private static Date at(int y, int m, int d, int hour) {
        GregorianCalendar c = new GregorianCalendar(BERLIN);
        c.clear();
        c.set(y, m - 1, d, hour, 0, 0);
        return c.getTime();
    }
    private static Date day(int y, int m, int d) { return at(y, m, d, 12); }
    private static List<Date> days(String text, Date ref) {
        List<Date> out = new ArrayList<>();
        for (BridgesCore.Found f : BridgesCore.days(text, ref, BERLIN)) out.add(f.day);
        return out;
    }
        private static void daysRef(String text, Date ref, Date... expected) {
        List<Date> got = days(text, ref);
        check(got.equals(Arrays.asList(expected)), "days(" + text + ") = " + got);
    }
    private static void days(String text, Date... expected) { daysRef(text, day(2026, 12, 14), expected); }

    private static String repeat(String s, int n) { return String.join("", Collections.nCopies(n, s)); }

    /**
     * Every Slack request of the reviews of 25 Dec 2026, the same table as the iPhone's SlackCoreTests: the request | the
     * channel-like names in it | the card's channel when the model picks #other (keep: its pick stays; ask: the user is
     * asked with these) | the direct card, when the model misses the call. With each of the names as its pick the model is
     * right and keeps it.
     */
    private static final String SLACK_TABLE = """
            Tell #team in Slack that I am late | #team | #team | #team I am late
            send a slack message to the general channel saying the build is ready. | #general | #general | #general the build is ready
            Send "I am late" to #team on Slack | #team | #team | #team I am late
            send a message on slack | - | keep | -
            post to #team on slack | #team | #team | -
            message my team on Slack that the build is green | #team | #team | #team the build is green
            tell the team on slack that I am late | #team | #team | #team I am late
            post to the general channel on slack saying hi | #general | #general | #general hi
            send a slack message saying I am late | - | keep | -
            what did my team say on slack | #team | #team | -
            Read the newest messages in #design on Slack and post a summary to #team | #design #team | ask #design #team | -
            Send 'standup at 10' to #team and #dev in Slack | #team #dev | ask #team #dev | -
            PR #42 is merged, tell #team in Slack | #42 #team | #team | -
            Read #design in Slack and tell my team what they said | #design #team | ask #design #team | -
            Tell #team in Slack that PR #42 is merged | #team #42 | #team | #team PR #42 is merged
            Post in #team on Slack that #dev is down | #team #dev | ask #team #dev | #team #dev is down
            Post in the #team channel on Slack that #dev is down | #team #dev | ask #team #dev | #team #dev is down
            Send 'PR #42 is merged' to #team in Slack | #42 #team | #team | -
            Tell the team in #dev on Slack that I am late | #team #dev | ask #team #dev | -
            What's new in #design? Tell #team it's done | #design #team | ask #design #team | -
            Send "PR #42 is merged" to #team on Slack | #42 #team | #team | #team PR #42 is merged
            Search Slack in #support for the login bug and tell #dev that it is fixed | #support #dev | ask #support #dev | -
            Read #design in Slack and tell my team that it is great | #design #team | ask #design #team | -
            Tell #team in Slack that the build is green and tell #dev that it is broken | #team #dev | ask #team #dev | -
            Send a message to #team in Slack saying hi and one to #dev saying bye | #team #dev | ask #team #dev | -
            Tell #team on Slack that I am late, and post the same in #dev | #team #dev | ask #team #dev | -
            Post in #team on Slack: standup at 10. Post in #dev: standup at 11. | #team #dev | ask #team #dev | -
            Post in #team on Slack: standup at 10. In #dev: standup at 11. | #team #dev | ask #team #dev | -
            Tell #team in Slack that it is green and #dev that it is broken | #team #dev | ask #team #dev | -
            Send 'standup at 10' to #team and #dev. | #team #dev | ask #team #dev | -
            Tell #dev on Slack that it is broken and tell my team that I am late | #dev #team | ask #dev #team | -
            Tell #team in Slack that lunch is ready and post in the dev channel that it is late | #team #dev | ask #team #dev | -
            Tell #team in Slack that lunch is ready and tell the dev channel that it is late | #team #dev | ask #team #dev | -
            Tell the design channel on Slack that I am late | #design | #design | #design I am late
            Tell the channel on Slack that I am late | - | keep | -
            Read the newest messages in #design on Slack and post a summary to #team. | #design #team | ask #design #team | -
            Post the summary to #team. | #team | #team | -
            Post it in #v1.2-news... | #v1.2-news | #v1.2-news | -
            Send "I am late" to #team. | #team | #team | #team I am late
            Tell #team in Slack that #dev is down | #team #dev | ask #team #dev | #team #dev is down
            Send 'lunch is in #food' on Slack | #food | keep | -
            Post to #random on Slack: thanks to the team for the work | #random #team | ask #random #team | -
            Post in #team on Slack: the note about PR #42: it is merged | #team #42 | #team | #team the note about PR #42: it is merged
            Tell '#team' in Slack that I am late | #team | #team | #team I am late
            Tell "#team" in Slack that I am late | #team | #team | #team I am late
            message my team on Slack that I'm late | #team | #team | #team I'm late
            tell #team in Slack: lunch at 1 | #team | #team | #team lunch at 1
            Send "build is green" to #team on Slack | #team | #team | #team build is green
            what did my team say on Slack | #team | #team | -
            don't tell my team that I'm late | #team | #team | -
            don't tell my team | #team | #team | -
            Message team on slack: lunch at 1 | #team | #team | #team lunch at 1
            Read #design and post a summary to #team | #design #team | ask #design #team | -
            Read #design: what is new there? Then tell #team in Slack | #design #team | ask #design #team | -
            Tell my channel on Slack that I am late | - | keep | -
            Send "#dev is down" to #team on Slack | #dev #team | #team | #team #dev is down
            Post in #dev on Slack: ticket #1234 is done | #dev #1234 | #dev | #dev ticket #1234 is done
            Send a message to the team in #dev on Slack saying the build is green | #team #dev | ask #team #dev | -
            Send a Slack message to the team in #dev: the build is green | #team #dev | ask #team #dev | -
            Tell the team in #dev on Slack that PR #42 is merged | #team #dev #42 | ask #team #dev | -
            Write in #dev on Slack to the team that lunch is at 1 | #dev #team | ask #dev #team | -
            Send "lunch is at 1" to our team in #dev on Slack | #team #dev | ask #team #dev | -
            In Slack, tell my team in the dev channel that I am late | #team #dev | ask #team #dev | -
            Read #design on Slack and post a summary to my team | #design #team | ask #design #team | -
            Send 'lunch' to #dev and to the team | #dev #team | ask #dev #team | -
            Tell #team in #dev that I am late | #team #dev | ask #team #dev | -
            Send "standup at 10" to #team and #dev in Slack | #team #dev | ask #team #dev | -
            Send "standup at 10" to #team on Slack | #team | #team | #team standup at 10
            In Slack, tell my team in the design channel that I am late | #team #design | ask #team #design | -
            Read #design in Slack and tell my team that the logo is ready | #design #team | ask #design #team | -
            Message my team on Slack that lunch is at 1 | #team | #team | #team lunch is at 1
            Tell the design channel on Slack that the logo is ready | #design | #design | #design the logo is ready
            Tell our design channel on Slack that the logo is ready | #design | #design | #design the logo is ready
            Post in my design channel on Slack: the logo is ready | #design | #design | #design the logo is ready
            Send a Slack message to the general channel saying hello and to the dev channel saying bye | #general #dev | ask #general #dev | -
            Tell #team on Slack: we moved to #dev | #team #dev | ask #team #dev | -
            Tell #team and #dev on Slack that PR #42 is merged | #team #dev #42 | ask #team #dev | -
            Tell #team that A. Tell #team that B. | #team | #team | -
            Send a slack message to #dev-ops_2.0 saying deploy done. | #dev-ops_2.0 | #dev-ops_2.0 | #dev-ops_2.0 deploy done
            Post '#team' on Slack: hi | #team | #team | #team hi
            Post "the team in #dev is great" to #random on Slack | #team #dev #random | #random | #random the team in #dev is great
            Notify #ops on Slack, and #dev that the server is up | #ops #dev | ask #ops #dev | -
            Tell the team in #dev that PR #42 is merged | #team #dev #42 | ask #team #dev | -
            Text the team on Slack that I'm late and don't wait | #team | #team | #team I'm late and don't wait
            Send a message on Slack saying hello | - | keep | -
            What did #design say on Slack yesterday? | #design | #design | -
            Say hi to Margit on Slack | - | keep | -
            Tell #team in Slack that they should write to #support for help | #team #support | ask #team #support | -
            Tell #team in Slack that I'm sending the file to the team in #dev | #team #dev | ask #team #dev | -
            Summarize #general and post it in #team on Slack | #general #team | ask #general #team | -
            Send to #team in Slack: Meeting moved to 3pm. In #dev: no meeting. | #team #dev | ask #team #dev | -
            Tell #Team in Slack that It's DONE! | #team | #team | #team It's DONE
            Post in the #team channel on Slack that we ship today | #team | #team | #team we ship today
            Ask #team on Slack who is on call | #team | #team | -
            Send the team a Slack message saying lunch is ready | #team | #team | #team lunch is ready
            Kerro #tiimi-kanavalle Slackissa että olen myöhässä | #tiimi-kanavalle | #tiimi-kanavalle | -
            Send #team on Slack “I am late” | #team | #team | #team I am late
            Reply in #dev on Slack to my team: ok | #dev #team | ask #dev #team | -
            Post to #team, #dev and #ops on Slack: server down | #team #dev #ops | ask #team #dev #ops | -
            Tell my dev channel in Slack that the tests pass, then tell the ops channel that they can deploy | #dev #ops | ask #dev #ops | -
            Send a summary of the discussion in #design to my team on Slack | #design #team | ask #design #team | -
            Post the news in #general to our team in Slack | #general #team | ask #general #team | -
            Send the latest message in #design to the team on Slack | #design #team | ask #design #team | -
            Forward what was said in the design channel to my team on Slack | #design #team | ask #design #team | -
            Read #design on Slack and post a summary to our marketing channel | #design #marketing | ask #design #marketing | -
            Read the design channel on Slack and post a summary in my dev channel | #design #dev | ask #design #dev | -
            Send a message to the general channel on Slack saying hi and one to the dev channel saying bye | #general #dev | ask #general #dev | -
            Tell the general channel on Slack that we ship today and the dev channel that tests pass | #general #dev | ask #general #dev | -
            Tell the general channel on Slack that we ship today and tell the dev channel that tests pass | #general #dev | ask #general #dev | -
            Read #design and post a summary to general on Slack | #design | #design | -
            Post in the general channel on Slack: lunch at 1. In the dev channel: lunch at 2. | #general #dev | ask #general #dev | -
            Tell #team on Slack that I am late and #dev I am sick | #team #dev | ask #team #dev | -
            Post in #dev on Slack for the team: ok | #dev #team | ask #dev #team | -
            Copy the last post in #news to the team on Slack | #news #team | ask #news #team | -
            Tell #team in Slack: the client's in #dev and it's late | #team #dev | ask #team #dev | -
            On Slack, let #team know that PR #42 is merged | #team #42 | #team | #team PR #42 is merged
            Let the team know on Slack that I'm late | #team | #team | #team I'm late
            Message #team, please, on Slack that I am late | #team | #team | #team I am late
            Tell #team that #dev is down | #team #dev | ask #team #dev | #team #dev is down
            Read #design and post a summary to general | #design | #design | -
            Send a message on Slack saying PR #42 is merged | #42 | keep | -
            Send a Slack message saying #dev is down | #dev | keep | -
            Send Anna a Slack message that the team is late | #team | keep | -
            Post the note that I wrote yesterday to #team on Slack | #team | #team | -
            Share the summary with #team on Slack | #team | #team | -
            Post in #team and general on Slack that I am late | #team | #team | #team I am late
            Read #design and tell the product updates channel on Slack that we ship | #design | #design | -
            Post it in the Slack channel: hi | - | keep | -
            Post it in another channel on Slack: hi | - | keep | -
            Tell #team on Slack that I will be late and then send #dev the notes | #team #dev | ask #team #dev | -
            Tell #team on Slack that it does not work | #team | #team | #team it does not work
            Tell #team on Slack that I am late, but don't send it yet | #team | #team | -
            Don't send "hi" to #team on Slack | #team | #team | -
            Send "hi" to #team and "bye" to #dev on Slack | #team #dev | ask #team #dev | -
            Send "standup: 10:30" to #team on Slack | #team | #team | #team standup: 10:30
            Post in #team on Slack at 10:30 saying hi | #team | #team | #team hi
            Tell me what #design said on Slack: is it done? | #design | #design | -
            Post in #päivät on Slack: hei | - | keep | -
            Read #design on Slack and tell Anna that it is great | #design | #design | -
            Send "hi" to #team on Slack and tell Anna | #team | #team | -
            Send a message to #team in Slack saying hi and one to dev saying bye | #team | #team | -
            Send 'see #food and #drinks' on Slack | #food #drinks | ask #food #drinks | -
            """;

    /** The request | the model's pick, right or wrong | the card's channel. A channel is also named without its #. */
    private static final String SLACK_SPOKEN = """
            Tell the general channel on Slack that we ship today and the dev channel that tests pass | #dev | #dev
            Send a message to the general channel on Slack saying hi and one to the dev channel saying bye | #dev | #dev
            Read #design and post a summary to general on Slack | #general | #general
            Read #design and post a summary to general | #general | #general
            Post in #team and general on Slack that I am late | #general | #general
            Tell team and dev on Slack that I am late | #dev | #dev
            Read #design and tell the product updates channel on Slack that we ship | #product-updates | #product-updates
            Read #design and post it to "general" on Slack | #general | #general
            Tell the people in C0123ABCD on Slack that #dev is down | C0123ABCD | C0123ABCD
            message my team on Slack that the build is green | my team | #team
            Post the summary to #team. | #team. | #team
            Tell #team on Slack that I am late | #slack | #team
            Read #design on Slack and post it to dev-ops | #dev | #design
            Tell #team on Slack that design is done | #design | #team
            send a slack message saying I am late | #general | #general
            Send 'standup at 10' to #team and #dev in Slack | - | ask #team #dev
            Post the summary to #team. | - | #team
            Send marketing a Slack message saying we moved to #dev | #marketing | #marketing
            Send design a message on Slack about the #launch plan | #design | #design
            Let general know on Slack that we moved to #dev | #general | #general
            Let marketing know on Slack that we sent the team photo | #marketing | #marketing
            Ask design on Slack if #dev is down | #design | #design
            Ask support on Slack whether the team is ready | #support | #support
            Write marketing on Slack: the notes are in #launch | #marketing | #marketing
            Post to channel general on Slack that we moved to #dev | #general | #general
            Post in the channel general on Slack: please join #dev | #general | #general
            Post in Slack channel general that we moved to #dev | #general | #general
            Post to the Slack channel general: we moved to #dev | #general | #general
            In the channel called general, post on Slack that we moved to #dev | #general | #general
            Use Slack to tell general that we moved to #dev | #general | #general
            Tell general on Slack that we moved to #dev | #general | #general
            Post in general on Slack that we moved to #dev | #general | #general
            Post on Slack in general: the bug is in #dev | #general | #general
            Give marketing a heads up on Slack that we moved to #dev | #marketing | #marketing
            Remind general on Slack that the demo is in #dev | #general | #general
            Slack general that we moved to #dev | #general | #general
            Slack #general that we moved to #dev | #general | #general
            Update marketing on Slack: news is in #launch | #marketing | #marketing
            Inform support on Slack that the ticket is in #bugs | #support | #support
            Post on Slack that the demo is in #dev, channel general | #general | #general
            Post this to Slack, general channel: see #dev for details | #general | #general
            Post this on Slack. Channel: general. Text: see #dev for details | #general | #general
            Reply to general on Slack: the file is in #docs | #general | #general
            Warn everyone in general on Slack that #dev is broken | #general | #general
            Post to random and general on Slack that we moved to #dev | #random | #random
            Post to random and general on Slack that we moved to #dev | #general | #general
            Send marketing and design a Slack message: see #launch | #design | #design
            Send Margit a Slack message saying the notes are in #dev | #margit | #margit
            Send @margit a Slack message saying the notes are in #dev | #margit | #margit
            Message Margit on Slack that the notes are in #dev | #margit | #margit
            Tell Margit on Slack that my team is late | #margit | #margit
            Text Margit on Slack: I am with the team | #margit | #margit
            Drop a line to product updates on Slack: see #dev | #product-updates | #product-updates
            Send product updates a Slack message: see #dev | #product-updates | #product-updates
            Tell the product-updates channel on Slack to look at #dev | #product-updates | #product-updates
            Tell #general on Slack that we moved to #dev | #general | #general
            Tell #dev on Slack that my team lead is sick | #dev | #dev
            Post in #photos on Slack: the team photo is up | #photos | #photos
            Post in #a on Slack: see #b, #c and #d | #a | #a
            Read #a and post the newest line to #b on Slack | #b | #b
            Read #a on Slack, then post what is new in general | #general | #general
            Summarize #news into general on Slack | #general | #general
            Copy #news over to general on Slack | #general | #general
            Forward the last post in #news to general on Slack | #general | #general
            Post a summary of #news in general on Slack | #general | #general
            Write to the ops channel on Slack that #dev is down | #ops | #ops
            Write to our ops channel on Slack that the team is on it | #ops | #ops
            Kerro general-kanavalle Slackissa että siirryimme kanavalle #dev | #general | #general
            Lähetä Slackissa kanavalle general viesti: katso #dev | #general | #general
            Schreib in general auf Slack, dass wir jetzt in #dev sind | #general | #general
            Schreib an marketing auf Slack: siehe #dev | #marketing | #marketing
            Send the summary to #general on Slack | #general | #general
            Tell #general, #dev on Slack that lunch is ready | #dev | #dev
            Post '#general' on Slack: hi | #general | #general
            Post in "general" on Slack: we moved to #dev | #general | #general
            Post in (#general) on Slack: hi | #general | #general
            Tell #general: ship it | #general | #general
            Send "see #dev" to general on Slack | #general | #general
            Send 'see #dev' to the general channel on Slack | #general | #general
            Tell the general channel that we are now in #dev | #general | #general
            Tell the general channel in Slack we moved to #dev | #general | #general
            Tell my team on Slack we moved to #dev | #team | #team
            Tell our team on Slack we moved to #dev | #team | #team
            Tell team on Slack we moved to #dev | #team | #team
            Send team a Slack message: we moved to #dev | #team | #team
            Send my team a Slack message: we moved to #dev | #team | #team
            Let my team know on Slack that we moved to #dev | #team | #team
            Let team know on Slack that we moved to #dev | #team | #team
            Say in general on Slack that the #1 rule is safety | #general | #general
            Send "PR #42 is merged" to general on Slack | #general | #general
            Notify oncall on Slack that #ops is quiet | #oncall | #oncall
            Tell #general on Slack that Slack channel names changed | #general | #general
            """;

    private static String cardChannel(String prompt, String picked) {
        String target = BridgesCore.slackTarget(prompt, picked);
        return target == null ? "ask " + String.join(" ", BridgesCore.slackChoices(prompt)) : target;
    }

    private static void slackTable() {
        for (String line : SLACK_TABLE.split("\n")) {
            String[] row = line.split(" \\| ");
            check(row.length == 4, line);
            List<String> named = BridgesCore.slackChannelsNamed(row[0]);
            check(String.join(" ", named).equals(row[1].equals("-") ? "" : row[1]), row[0] + " names " + named);
            for (String right : named) check(cardChannel(row[0], right).equals(right), row[0] + ": " + right + " -> " + cardChannel(row[0], right));
            String wrong = cardChannel(row[0], "#other");
            check(wrong.equals(row[2].equals("keep") ? "#other" : row[2]), row[0] + ": #other -> " + wrong);
            String[] card = BridgesCore.slackArgs(row[0]);
            check((card == null ? "-" : card[0] + " " + card[1]).equals(row[3]), row[0] + ": card " + Arrays.toString(card));
        }
        check(BridgesCore.slackArgs(null) == null && BridgesCore.slackChoices(null).isEmpty(), "no request");
        check(eq(BridgesCore.slackTarget(null, "#team"), "#team"), "no request: the pick stays");
    }

    private static void slackSpoken() {
        for (String line : SLACK_SPOKEN.split("\n")) {
            String[] row = line.split(" \\| ");
            String got = cardChannel(row[0], SlackCore.channel(row[1]));
            check(got.equals(row[2]), row[0] + ": " + row[1] + " -> " + got);
        }
    }

    /** "«3×ab»" is ababab; ↵ a new line, ␍ a carriage return, ⇥ a tab, ¶ the end of a row. */
    private static String unfold(String row) {
        java.util.regex.Pattern times = java.util.regex.Pattern.compile("«(\\d+)×([^«»]*)»");
        for (java.util.regex.Matcher m = times.matcher(row); m.find(); m = times.matcher(row))
            row = row.substring(0, m.start()) + repeat(m.group(2), Integer.parseInt(m.group(1))) + row.substring(m.end());
        return row.replace("¶", "").replace('↵', '\n').replace('␍', '\r').replace('⇥', '\t');
    }

    /** Good answers of the reviews: none is cut, whatever repeats in it. The same rows as the iPhone's LoopGuardTests. */
    private static final String GOOD_TEXTS = """
            | Habit«31× | ☐» |↵«32×|---»|↵| Run«31× | ☐» |↵| Read«31× | [ ]» |↵That is it.¶
            | Habit | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 | 11 | 12 | 13 | 14 | 15 | 16 | 17 | 18 | 19 | 20 | 21 | 22 | 23 | 24 | 25 | 26 | 27 | 28 | 29 | 30 | 31 |↵«32×|---»|↵| Run«31× | x» |↵| Read«31× | x» |↵| Sleep«31× | x» |↵Good luck!¶
            Sure«10×.↵I will not talk in class».↵Done.¶
            Sure«20×.↵I will not talk in class».↵Done.¶
            12 bottles of beer on the wall,↵12 bottles of beer.↵Take one down and pass it around,↵11 bottles of beer on the wall.↵↵11 bottles of beer on the wall,↵11 bottles of beer.↵Take one down and pass it around,↵10 bottles of beer on the wall.↵↵10 bottles of beer on the wall,↵10 bottles of beer.↵Take one down and pass it around,↵9 bottles of beer on the wall.↵↵9 bottles of beer on the wall,↵9 bottles of beer.↵Take one down and pass it around,↵8 bottles of beer on the wall.↵↵8 bottles of beer on the wall,↵8 bottles of beer.↵Take one down and pass it around,↵7 bottles of beer on the wall.↵↵7 bottles of beer on the wall,↵7 bottles of beer.↵Take one down and pass it around,↵6 bottles of beer on the wall.↵↵6 bottles of beer on the wall,↵6 bottles of beer.↵Take one down and pass it around,↵5 bottles of beer on the wall.↵↵5 bottles of beer on the wall,↵5 bottles of beer.↵Take one down and pass it around,↵4 bottles of beer on the wall.↵↵4 bottles of beer on the wall,↵4 bottles of beer.↵Take one down and pass it around,↵3 bottles of beer on the wall.↵↵3 bottles of beer on the wall,↵3 bottles of beer.↵Take one down and pass it around,↵2 bottles of beer on the wall.↵↵2 bottles of beer on the wall,↵2 bottles of beer.↵Take one down and pass it around,↵1 bottles of beer on the wall.↵↵¶
            Verse 0: sun↵Row, row, row your boat,↵gently down the stream.↵Merrily, merrily, merrily, merrily,↵life is but a dream.↵↵Verse 1: moon↵Row, row, row your boat,↵gently down the stream.↵Merrily, merrily, merrily, merrily,↵life is but a dream.↵↵Verse 2: star↵Row, row, row your boat,↵gently down the stream.↵Merrily, merrily, merrily, merrily,↵life is but a dream.↵↵Verse 3: sea↵Row, row, row your boat,↵gently down the stream.↵Merrily, merrily, merrily, merrily,↵life is but a dream.↵↵¶
            «4×Na na na nananana, nananana, hey Jude.↵»The end.¶
            Here:↵r n b q k b n r↵p p p p p p p p«4×↵. . . . . . . .»↵P P P P P P P P↵R N B Q K B N R↵White moves.¶
            Zero matrix:«8×↵0 0 0 0 0 0 0 0»↵That is 8 by 8.¶
            ⬜⬜⬜⬜⬜⬜«8×⬜⬜⬜↵⬜⬜⬜⬜⬜⬜»⬜⬜⬜↵Your move.¶
            | Name | Phone | Mail |↵|---|---|---«30×|↵|  |  |  »|↵Print it.¶
            ```python↵board = [«40×↵    [«8×0, »0],»↵]↵```↵That is a board.¶
            ```html↵<table«30×>↵<tr><td></td><td></td><td></td></tr»>↵</table>↵```↵Open it.¶
            Primes: 2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53, 59, 61, 67, 71, 73, 79, 83, 89, 97, 101, 103, 107, 109, 113, 127, 131, 137, 139, 149, 151, 157, 163, 167, 173, 179, 181, 191, 193, 197, 199, 211, 223, 227, 229, 233, 239, 241, 251, 257, 263, 269, 271, 277, 281, 283, 293, 307, 311, 313, 317, 331, 337, 347, 349, 353, 359, 367, 373, 379, 383, 389, 397, 401, 409, 419, 421, 431, 433, 439, 443, 449, 457, 461, 463, 467, 479, 487, 491, 499, 503, 509, 521, 523, 541, 547, 557, 563, 569, 571, 577, 587, 593, 599.¶
            1x1=1 1x2=2 1x3=3 1x4=4 1x5=5 1x6=6 1x7=7 1x8=8 1x9=9 1x10=10↵2x1=2 2x2=4 2x3=6 2x4=8 2x5=10 2x6=12 2x7=14 2x8=16 2x9=18 2x10=20↵3x1=3 3x2=6 3x3=9 3x4=12 3x5=15 3x6=18 3x7=21 3x8=24 3x9=27 3x10=30↵4x1=4 4x2=8 4x3=12 4x4=16 4x5=20 4x6=24 4x7=28 4x8=32 4x9=36 4x10=40↵5x1=5 5x2=10 5x3=15 5x4=20 5x5=25 5x6=30 5x7=35 5x8=40 5x9=45 5x10=50↵6x1=6 6x2=12 6x3=18 6x4=24 6x5=30 6x6=36 6x7=42 6x8=48 6x9=54 6x10=60↵7x1=7 7x2=14 7x3=21 7x4=28 7x5=35 7x6=42 7x7=49 7x8=56 7x9=63 7x10=70↵8x1=8 8x2=16 8x3=24 8x4=32 8x5=40 8x6=48 8x7=56 8x8=64 8x9=72 8x10=80↵9x1=9 9x2=18 9x3=27 9x4=36 9x5=45 9x6=54 9x7=63 9x8=72 9x9=81 9x10=90↵10x1=10 10x2=20 10x3=30 10x4=40 10x5=50 10x6=60 10x7=70 10x8=80 10x9=90 10x10=100¶
            One third is 0.«80×3» and one seventh is 0.«12×142857», and so on.¶
            Shopping:↵1. Buy item number 1↵2. Buy item number 2↵3. Buy item number 3↵4. Buy item number 4↵5. Buy item number 5↵6. Buy item number 6↵7. Buy item number 7↵8. Buy item number 8↵9. Buy item number 9↵10. Buy item number 10↵11. Buy item number 11↵12. Buy item number 12↵13. Buy item number 13↵14. Buy item number 14↵15. Buy item number 15↵16. Buy item number 16↵17. Buy item number 17↵18. Buy item number 18↵19. Buy item number 19↵20. Buy item number 20↵21. Buy item number 21↵22. Buy item number 22↵23. Buy item number 23↵24. Buy item number 24↵25. Buy item number 25↵26. Buy item number 26↵27. Buy item number 27↵28. Buy item number 28↵29. Buy item number 29↵30. Buy item number 30↵31. Buy item number 31↵32. Buy item number 32↵33. Buy item number 33↵34. Buy item number 34↵35. Buy item number 35↵36. Buy item number 36↵37. Buy item number 37↵38. Buy item number 38↵39. Buy item number 39↵40. Buy item number 40¶
            - [ ] milk↵- [ ] bread↵- [ ] eggs↵- [ ] tea↵- [ ] jam↵- [ ] rice↵- [ ] oats↵- [ ] milk↵- [ ] bread↵- [ ] eggs↵- [ ] tea↵- [ ] jam↵- [ ] rice↵- [ ] oats↵¶
            To do:«20×↵- [ ] »↵Fill it in.¶
            Title↵«80×=»↵Text↵«80×-»↵«40×- »↵End¶
            Mon: gym 7:00-8:00, work 9:00-17:00, dinner 18:00↵Tue: gym 7:00-8:00, work 9:00-17:00, dinner 18:00↵Wed: gym 7:00-8:00, work 9:00-17:00, dinner 18:00↵Thu: gym 7:00-8:00, work 9:00-17:00, dinner 18:00↵Fri: gym 7:00-8:00, work 9:00-17:00, dinner 18:00↵Sat: gym 7:00-8:00, work 9:00-17:00, dinner 18:00↵Sun: gym 7:00-8:00, work 9:00-17:00, dinner 18:00¶
            | Day | Plan |↵|---|---|↵| 1 | Rest and drink water |↵| 2 | Rest and drink water |↵| 3 | Rest and drink water |↵| 4 | Rest and drink water |↵| 5 | Rest and drink water |↵| 6 | Rest and drink water |↵| 7 | Rest and drink water |↵| 8 | Rest and drink water |↵| 9 | Rest and drink water |↵| 10 | Rest and drink water |↵| 11 | Rest and drink water |↵| 12 | Rest and drink water |↵| 13 | Rest and drink water |↵| 14 | Rest and drink water |↵| 15 | Rest and drink water |↵| 16 | Rest and drink water |↵| 17 | Rest and drink water |↵| 18 | Rest and drink water |↵| 19 | Rest and drink water |↵| 20 | Rest and drink water |↵| 21 | Rest and drink water |↵| 22 | Rest and drink water |↵| 23 | Rest and drink water |↵| 24 | Rest and drink water |↵| 25 | Rest and drink water |↵| 26 | Rest and drink water |↵| 27 | Rest and drink water |↵| 28 | Rest and drink water |↵| 29 | Rest and drink water |↵| 30 | Rest and drink water |↵¶
            H«7×a h»a! That was funny. ¶
            Repeat after me:«12×↵I am calm.»↵Now open your eyes.¶
            A«200× »B↵«30×⇥»C¶
            00:00 - 5°C, cloudy↵01:00 - 5°C, cloudy↵02:00 - 5°C, cloudy↵03:00 - 5°C, cloudy↵04:00 - 5°C, cloudy↵05:00 - 5°C, cloudy↵06:00 - 5°C, cloudy↵07:00 - 5°C, cloudy↵08:00 - 5°C, cloudy↵09:00 - 5°C, cloudy↵10:00 - 5°C, cloudy↵11:00 - 5°C, cloudy↵12:00 - 5°C, cloudy↵13:00 - 5°C, cloudy↵14:00 - 5°C, cloudy↵15:00 - 5°C, cloudy↵16:00 - 5°C, cloudy↵17:00 - 5°C, cloudy↵18:00 - 5°C, cloudy↵19:00 - 5°C, cloudy↵20:00 - 5°C, cloudy↵21:00 - 5°C, cloudy↵22:00 - 5°C, cloudy↵23:00 - 5°C, cloudy¶
            L«11×a l»a↵la la la la la la.↵Then the chorus:↵L«11×a l»a.¶
            Resepti:↵1. Lisää kulho 1 ja sekoita hyvin.↵2. Lisää kulho 2 ja sekoita hyvin.↵3. Lisää kulho 3 ja sekoita hyvin.↵4. Lisää kulho 4 ja sekoita hyvin.↵5. Lisää kulho 5 ja sekoita hyvin.↵6. Lisää kulho 6 ja sekoita hyvin.↵7. Lisää kulho 7 ja sekoita hyvin.↵8. Lisää kulho 8 ja sekoita hyvin.↵9. Lisää kulho 9 ja sekoita hyvin.↵10. Lisää kulho 10 ja sekoita hyvin.↵11. Lisää kulho 11 ja sekoita hyvin.↵12. Lisää kulho 12 ja sekoita hyvin.↵13. Lisää kulho 13 ja sekoita hyvin.↵14. Lisää kulho 14 ja sekoita hyvin.↵15. Lisää kulho 15 ja sekoita hyvin.¶
            Mo Tu We Th Fr Sa Su↵ 1  2  3  4  5  6  7↵ 8  9 10 11 12 13 14↵15 16 17 18 19 20 21↵22 23 24 25 26 27 28¶
            The woods are dark↵And miles to go before I sleep,↵The snow is deep↵And miles to go before I sleep,↵The lake is still↵And miles to go before I sleep,↵The night is long↵And miles to go before I sleep,↵The horse is tired↵And miles to go before I sleep,↵¶
            «20×I am calm. »Good.¶
            DNA: «18×ATGC»TTA done.¶
            1 in binary: «31×0»1, and 170 is«4× 10101010».¶
            | Task | M | T | W | T | F | S | S |↵«8×|---»|↵| Run«7× | No» |↵| Swim«7× | No» |↵| Yoga«7× | No» |↵| Read«7× | No» |↵| Cook«7× | No» |↵¶
            | Habit«31× | No» |↵| Run«31× | Yes» |↵end¶
            | Habit«31× | ✅» | ↵end¶
            | Seat | Free |↵|---|---«20×|↵| Seat | Yes »|↵end¶
            «6×| . »| «9×. | . | . | . |↵«6×| . »| ». | . | . | . |↵end¶
            «16×# »#«11× # # # ↵«16×# »#» # # # ↵end¶
            | Habit«31× | ☐» |↵«32×|---»|↵| Read«31× | ☐» |↵¶
            | Habit«31× | [ ]» |↵«32×|---»|↵| Read«31× | [ ]» |↵¶
            | Habit«31× | x» |↵«32×|---»|↵| Read«31× | x» |↵¶
            | Habit«31× | 0» |↵«32×|---»|↵| Read«31× | 0» |↵¶
            | Habit«31× | No» |↵«32×|---»|↵| Read«31× | No» |↵¶
            | Habit«31× | Yes» |↵«32×|---»|↵| Read«31× | Yes» |↵¶
            | Habit«31× | Not done» |↵«32×|---»|↵| Read«31× | Not done» |↵¶
            | Habit«31× | Completed» |↵«32×|---»|↵| Rea«31×d | Complete»d |↵¶
            | Habit«31× | ✅» |↵«32×|---»|↵| Read«31× | ✅» |↵¶
            | Habit«31× | No» |↵«32×|---»|↵| Run«31× | Yes» |↵¶
            Here.↵```html↵<!DOCTYPE html><html><body«81×>↵<input type="text" maxlength="1" class="cell" inputmode="numeric"»>↵</body></html>↵```↵Open it.¶
            Here.↵```html↵<!DOCTYPE html><html><body«64×>↵<div class="square" onclick="handleSquareClick(this)"></div»>↵</body></html>↵```↵Open it.¶
            Here.↵```html↵<!DOCTYPE html><html><body>↵<table>↵«9×<tr>↵«9×<td><input maxlength="1"></td>↵»</tr>↵»</table>↵</body></html>↵```↵Open it.¶
            Here.↵```html↵<!DOCTYPE html><html><body«12×>↵<div class="card">↵  <img src="photo.jpg" alt="Product photo">↵  <h3>Product name</h3>↵  <p>Short description of the product goes here, two lines long at most on a phone.</p>↵  <button onclick="buy()">Buy now</button>↵</div»>↵</body></html>↵```↵Open it.¶
            Here.↵```html↵<!DOCTYPE html><html><body«16×>↵<div class="card">↵  <img src="photo.jpg" alt="Product photo">↵  <h3>Product name</h3>↵  <p>Short description of the product goes here, two lines long at most on a phone.</p>↵  <button onclick="buy()">Buy now</button>↵</div»>↵</body></html>↵```↵Open it.¶
            Here.↵```html↵<!DOCTYPE html><html><body«24×>↵<div class="card">↵  <img src="photo.jpg" alt="Product photo">↵  <h3>Product name</h3>↵  <p>Short description of the product goes here, two lines long at most on a phone.</p>↵  <button onclick="buy()">Buy now</button>↵</div»>↵</body></html>↵```↵Open it.¶
            Here.↵```html↵<!DOCTYPE html><html><body>↵«20×<tr>↵«20×<td class="cell"></td>↵»</tr>↵»</body></html>↵```↵Open it.¶
            Happy birthday to you! Happy birthday to you! Happy birthday to you! ¶
            Hip hip hooray!↵Hip hip hooray!↵Hip hip hooray!↵¶
            | Seat | Free |↵|---|---|↵| 1 | Yes |↵| 1 | Yes |↵| 1 | Yes |↵¶
            0 0 0 0 «7×0 0 0 0↵0 0 0 0 »0 0 0 0↵¶
            «20×I will not talk in class.↵»¶
            «20×I love you. »¶
            H«25×ah»a!¶
            """;

    /** What comes before a loop ¦ its block ¦ within how many characters it is stopped. */
    private static final String LOOPS = """
            Here it is. ¦Your next flight is on Tuesday at 14:30. ¦700
            Ok. ¦Your next flight leaves on Tuesday at 14:30 from Berlin and lands in Helsinki at 17:25. ¦1100
            Ok. ¦The meeting with the design team is on Thursday at ten in the small room on floor two. ¦1150
            Sure.↵¦I will not talk in class.↵¦700
            Intro.↵¦Hello there my friend.↵How are you doing today?↵¦700
            Items:↵¦- Buy milk and bread↵¦700
            | A | B |↵|---|---|↵¦| Milk | 2 euros |↵¦700
            | A | B |↵|---|---|↵¦| | |↵¦500
            | Habit |¦ No |¦400
            | Habit ¦| Completed ¦900
            | Habit |¦ ☐ |¦400
            ¦|---¦400
            ¦ha ¦200
            ¦0 ¦200
            ¦10, 20, 30, ¦400
            ¦你好,我是你的朋友。¦300
            Hei. ¦Lento lähtee tiistaina kello 14.30. ¦700
            ¦Great job 🎉👍🏽 ¦500
            ¦नमस्ते दुनिया, आप कैसे हैं? ¦700
            ¦abcabcxyz¦300
            ¦Same line again.␍↵¦500
            ¦**Note:** remember to save your work.↵↵¦700
            ¦The first thing you should do is to check the weather. Then pack your bag with care. After that, call the hotel and ask them about breakfast, which starts at seven and ends at ten on weekdays. ¦1150
            """;

    /** Whole when the reply ended by itself; one copy when it ran into its token limit. */
    private static final String AT_LIMIT = """
            «3×Happy birthday to you! »¦Happy birthday to you!
            «3×Hip hip hooray!↵»¦Hip hip hooray!
            «8×0 0 0 0 0 0 0 0↵»¦0 0 0 0 0 0 0 0
            | Seat | Free |↵|---|---|↵«3×| 1 | Yes |↵»¦| Seat | Free |↵|---|---|↵| 1 | Yes |
            """;

    private static void loopTexts() {
        for (String row : GOOD_TEXTS.split("\n")) {
            String s = unfold(row);
            for (int step : STEPS) check(stopAt(s, step) < 0, "no loop: " + row + " cut at " + stopAt(s, step));
            check(BridgesCore.trimmed(s).equals(s), "unchanged: " + row);
        }
        for (String row : LOOPS.split("\n")) {
            String[] part = unfold(row).split("¦");
            for (int step : STEPS) looped(part[0], part[1], Integer.parseInt(part[2]), step);
        }
    }

    /** A short reply (a room's, Group mode's) ends before a loop is long enough; only its token limit tells it from an answer. */
    private static void loopAtTheLimit() {
        String line = "Your next flight leaves on Tuesday at 14:30 from Berlin and lands in Helsinki at 17:25.";
        for (int copies = 3; copies <= 8; copies++) for (String part : new String[] {"", " ", " Your next flight lea"}) {
            String reply = "I looked it up. " + repeat(line + " ", copies - 1) + line + part;
            check(BridgesCore.trimmed(reply).equals(reply), "whole: " + reply);
            check(BridgesCore.trimmed(reply, true).equals("I looked it up. " + line), "one copy: " + BridgesCore.trimmed(reply, true));
        }
        for (String row : AT_LIMIT.split("\n")) {
            String[] part = unfold(row).split("¦");
            check(BridgesCore.trimmed(part[0]).equals(part[0]), "an answer: " + row);
            check(BridgesCore.trimmed(part[0], true).equals(part[1]), "at the limit: " + BridgesCore.trimmed(part[0], true));
        }
        check(BridgesCore.trimmed("ok " + repeat("ha ", 8), true).equals("ok ha"), "eight times ha");
        // Twice is no loop, few short blocks and the cells of a table are none here either.
        for (String s : new String[] {"I looked it up. " + line + " " + line, "ok " + repeat("ha ", 6), "| Habit |" + repeat(" \u2610 |", 31) + "\n",
                "| Habit |" + repeat(" No |", 31) + "\n", "| Day | Done |\n|---|---|\n" + repeat("|     |     |\n", 5)})
            check(BridgesCore.trimmed(s, true).equals(s), "kept at the limit: " + s);
    }

    // One sentence of prose again and again: the texts of the iPhone's LoopGuardTests.

    /** What the user wrote ¦ what comes before the loop ¦ its sentence. */
    private static final String SOON = """
            Why people celebrate Christmas¦¦Joulun aamu ja 25. joulukuuta.\s
            Why people celebrate Christmas¦Joulu on 25. joulukuuta. ¦Joulun aamu ja 25. joulukuuta.\s
            Mitä jouluna syödään meillä?¦Hei! ¦Jouluna syödään kinkkua ja laatikoita.\s
            Was feiern wir an Weihnachten?¦Gern. ¦Wir feiern am 25. Dezember die Geburt Jesu.\s
            Was feiern wir an Weihnachten?¦Gern. ¦Das Fest ist jedes Jahr am 25. Dezember.\s
            When is my next flight?¦Here it is. ¦Your next flight is on Tuesday at 14:30.\s
            How do I get to the beach?¦Sure. ¦Is the beach far from your hotel?\s
            Tell me about the old town¦¦What a lovely place it is!\s
            ¿Por qué hay tanta gente?¦¦¡Qué bonita es la plaza de noche!\s
            Tell me about the old town¦¦这座老城有很多漂亮的小房子和安静的小街道，大家都喜欢。
            Tell me about the old town¦Well. ¦The old town has a harbour, a market and a small church, and most people who visit it walk along the wall first.\s
            What do I pack for the trip?¦Sure. ¦Bring warm clothes, e.g. a coat and a hat.\s
            """;

    /** The user may want the repeat: nothing changes. */
    private static final String WANTED = """
            Write it 20 times please
            Write it twenty times please
            Say that again and again
            Please repeat what I said
            Keep telling me nice things
            Please go on with it
            Give me a mantra for sleep
            Toista tämä lause minulle hitaasti
            Kirjoita tämä lause kymmenen kertaa
            Sano se vielä kerran minulle
            Bitte wiederhole den Satz langsam
            Schreib den Satz fünfzehnmal auf
            Sag das bitte noch einmal
            Skriv meningen tio gånger tack
            Skriv setningen mange ganger takk
            Écris la phrase trois fois
            Répète la phrase s'il te plaît
            Escribe la frase muchas veces
            Escreva a frase de novo
            Scrivi la frase dieci volte
            Schrijf de zin tien keer
            Napisz to zdanie dziesięć razy
            Bu cümleyi tekrar tekrar yaz
            Schreib den Satz ein Dutzend Mal
            Schreib das mehrere Male
            Schreib es mehrfach hintereinander
            Schreib es so oft es geht
            Kirjoita sama lause useasti peräkkäin
            Kirjoita se monesti peräkkäin
            Lisää samaa lausetta minulle
            Write it as often as you can
            Fill a whole page with that
            Type that sentence nonstop for me
            Skriv den meningen om och om
            Skriv setningen til jeg kommer
            Écris la phrase en boucle
            Écris ça sans arrêt
            Escribe eso sin parar
            Sigue escribiendo la misma frase
            Escreva isso sem parar
            Scrivi la stessa frase per me
            Schrijf die zin achter elkaar
            Napisz to zdanie dla mnie
            Napisz to w kółko
            Bu cümleyi yaz lütfen
            Please translate this into English: Der Mond ist heute hell. Der Mond ist heute hell. Der Mond ist heute hell.
            Please translate es tut mir leid es tut mir leid es tut mir leid
            Повтори это предложение много раз
            请把这句话写很多遍
            More please
            Yes

            Write the line: the sea is calm and blue today
            """;

    /**
     * The chat before the answer: user ¦ answer ¦ user ... {10}: a sentence so many times, {list}: one on each line of a
     * numbered list. An older message asks for the repeat.
     */
    private static final String WANTED_BEFORE = """
            Write that the sea is calm ten times¦{10}¦Now the same in German please
            Write that the sea is calm ten times¦{10}¦Please do the same in Finnish
            Write that the sea is calm many times¦{2}¦Give me many more of those
            Write that the sea is calm ten times¦{10}¦Now the same in German please¦{10}¦And in Finnish please
            Write that the sea is calm ten times¦{10}¦Thank you very much¦You are welcome.¦Now the same in German please
            Write that the sea is calm ten times¦{list}¦Now without the list please¦Here it is.¦All in one line please
            """;

    /** Nothing in these asks for a repeat. */
    private static final String NOT_WANTED = """
            Hi¦Hello! How can I help?¦Tell me about the sea
            Tell me about the sea¦{17}¦Tell me about the sea
            Write a poem ten times¦Here it is.¦Tell me about the harbour¦It is old.¦Tell me about the sea
            Tell me about the sea
            """;

    private static List<String> asked(String row) {
        String line = "The sea is calm and blue today. ";
        StringBuilder list = new StringBuilder();
        for (int i = 1; i <= 10; i++) list.append(i).append(". ").append(line).append("\n");
        org.json.JSONArray bubbles = new org.json.JSONArray();
        for (String text : row.split("¦")) {
            text = text.replace("{list}", list);
            for (int n : new int[] {2, 10, 17}) text = text.replace("{" + n + "}", repeat(line, n));
            bubbles.put(new org.json.JSONObject().put("role", bubbles.length() % 2 == 0 ? "user" : "model").put("text", text));
        }
        return BridgesCore.askedIn(bubbles);
    }

    private static void aFollowUpLeansOnTheMessageBefore() {
        String line = "Das Meer ist heute ruhig und blau. ";
        int old = stopAt(repeat(line, 40), 1);
        for (String row : WANTED_BEFORE.split("\n")) {
            check(stopAt(repeat(line, 40), 1, asked(row)) == old, "wanted before: " + row);
            check(BridgesCore.trimmed(repeat(line, 10), asked(row)).equals(repeat(line, 10)), "ten copies stay: " + row);
        }
        for (String row : NOT_WANTED.split("\n")) check(stopAt(repeat(line, 40), 1, asked(row)) == 6 * line.length(), "not wanted: " + row);
        check(stopAt(repeat(line, 40), 1, List.of()) == old, "nothing known");
    }

    /** No whole sentence of prose: nothing changes, whatever the user wrote. */
    private static final String OTHER_BLOCKS = """
            ¦- The sea is calm and blue today.\s
            ¦1. The sea is calm and blue today.\s
            ¦The sea is calm and blue today.↵
            ¦The sea is calm and blue today.↵↵
            ¦| The sea is calm and blue today.\s
            ¦Call `sea()` and wait for the answer.\s
            ¦☐ The sea is calm and blue today.\s
            ¦The sea is calm.\s
            ¦The sea is calm and blue today,\s
            ¦Breathe in slowly and hold it. Breathe out slowly and rest.\s
            ¦12 34 56 78 90 12 34 56.\s
            """;

    private static void sentenceStopsAfterSix() {
        for (String row : SOON.split("\n")) {
            String[] part = row.split("¦");
            String text = part[1] + repeat(part[2], 30);
            int size = part[2].codePointCount(0, part[2].length()), before = part[1].codePointCount(0, part[1].length());
            for (int step : STEPS) {
                int at = stopAt(text, step, List.of(part[0]));
                check(at >= before + 5 * size && at < before + 6 * size + (step > 0 ? step : 6), "six copies, stopped at " + at + ": " + row);
                if (at < 0) continue;
                String grown = text.substring(0, text.offsetByCodePoints(0, at));
                String kept = BridgesCore.trimmed(grown, List.of(part[0]));
                check(kept.equals((part[1] + part[2]).trim()), "one copy: " + kept);
                // The voice has been waiting since the third copy.
                check(BridgesCore.repeating(grown), "the voice waits: " + row);
            }
            // Five copies stay, and an answer that goes on after them.
            for (String s : new String[] {part[1] + repeat(part[2], 5), part[1] + repeat(part[2], 5) + "That is all."})
                for (int step : STEPS) check(stopAt(s, step, List.of(part[0])) < 0, "five copies: " + row);
        }
    }

    private static void oldNumbersWhenWanted() {
        String line = "The sea is calm and blue today. ";
        int old = stopAt(repeat(line, 40), 1);
        check(old == 17 * line.length(), "the old number: " + old);
        for (String asked : WANTED.split("\n")) check(stopAt(repeat(line, 40), 1, List.of(asked)) == old, "may be wanted: " + asked);
        check(stopAt(repeat(line, 40), 1, List.of("Tell me about the sea")) == 6 * line.length(), "not wanted");
    }

    private static void oldNumbersForAllButProse() {
        List<String> asked = List.of("Tell me about the sea");
        for (String row : OTHER_BLOCKS.split("\n")) {
            String text = repeat(unfold(row.substring(1)), 60);
            check(stopAt(text, 1, asked) == stopAt(text, 1), "no prose: " + row);
        }
        for (String row : GOOD_TEXTS.split("\n")) check(stopAt(unfold(row), 7, asked) < 0, "no loop: " + row);
        check(stopAt("```\n" + repeat("The sea is calm and blue today. ", 40), 7, asked) < 0, "open code");
    }

    public static void main(String[] args) {
        mailFormats();
        nearestAhead();
        asksNext();
        eventArgs();
        wantsNearest();
        excerpt();
        openApp();
        serviceTool();
        namedDays();
        gmailAsk();
        serviceAsked();
        withoutPages();
        voiceYesNoOther();
        voiceOwnWords();
        loopFindsRepeats();
        loopLeavesNormalTextAlone();
        loopLeavesOpenCodeAlone();
        voiceWaitsForRepeats();
        check(BridgesCore.plainReply("Your flight is LF718 on Tuesday at 14:30.").equals("Your flight is LF718 on Tuesday at 14:30."), "plain reply unchanged");
        check(BridgesCore.plainReply("Here: <a href=\"https://calendar.google.com/x\">Add to calendar</a>").equals("Here: Add to calendar"), "link keeps its words");
        String[] sa = BridgesCore.slackArgs("Tell #team in Slack that I am late");
        check(sa != null && sa[0].equals("#team") && sa[1].equals("I am late"), "slack args that " + java.util.Arrays.toString(sa));
        String[] sb = BridgesCore.slackArgs("send a slack message to the general channel saying the build is ready.");
        check(sb != null && sb[0].equals("#general") && sb[1].equals("the build is ready"), "slack args channel word " + java.util.Arrays.toString(sb));
        String[] sc = BridgesCore.slackArgs("Send \"I am late\" to #team on Slack");
        check(sc != null && sc[0].equals("#team") && sc[1].equals("I am late"), "slack args quoted " + java.util.Arrays.toString(sc));
        check(BridgesCore.slackArgs("send a message on slack") == null, "no channel: model asks");
        check(BridgesCore.slackArgs("post to #team on slack") == null, "no text: model asks");
        slackTable();
        slackSpoken();
        loopTexts();
        loopAtTheLimit();
        sentenceStopsAfterSix();
        oldNumbersWhenWanted();
        aFollowUpLeansOnTheMessageBefore();
        oldNumbersForAllButProse();
        check(BridgesCore.markupShape("<html><body>Hi Anna</body></html>").equals("33 chars, tags [html, body]"), "shape " + BridgesCore.markupShape("<html><body>Hi Anna</body></html>"));
        check(!BridgesCore.markupShape("Tell Anna <b>hi</b>").contains("Anna"), "shape has no words");
        check(BridgesCore.callForm("<function name=\"slack_send\"><parameter name=\"channel\">#team</parameter></function>")
                .equals("<function=slack_send><parameter=channel>#team</parameter></function>"), "name attribute form");
        check(BridgesCore.callForm("<invoke name='add_event'><parameter name='title'>X</parameter></invoke>")
                .equals("<function=add_event><parameter=title>X</parameter></function>"), "invoke form");
        check(BridgesCore.callForm("Plain words.").equals("Plain words."), "words unchanged by call form");
        check(BridgesCore.workingLine("add_event").equals("Adding it to your calendar…"), "calendar working line");
        check(!BridgesCore.workingLine(null).contains("<"), "working line has no markup");
        // Canvas off: a web page nobody asked for becomes words (Fold8, 21 Dec 2026).
        String pg = "<!DOCTYPE html><html><head><title>T</title><style>b{}</style></head><body><h1>Flight LF718</h1><p>Tuesday 14:30</p></body></html>";
        check(BridgesCore.chatReply(pg, "add my flight to calendar", false).equals("Flight LF718\nTuesday 14:30"), "page shown as words");
        check(BridgesCore.chatReply(pg, "write me an html page", false).equals(pg), "asked for html: page kept");
        check(BridgesCore.chatReply(pg, "add my flight", true).equals(pg), "canvas on: page kept");
        check(BridgesCore.chatReply("Your flight is Tuesday.", "when is my flight", false).equals("Your flight is Tuesday."), "words unchanged");
        check(BridgesCore.chatReply("Use a < b here.", "compare", false).equals("Use a < b here."), "lone < unchanged");
        check(BridgesCore.chatReply("<svg><path d=\"M0\"/></svg>", "draw nothing", false).equals(BridgesCore.PAGE_NOTE), "only markup: note");
        check(BridgesCore.chatReply("Done.\n```html\n<div>x</div>\n```", "add flight", false).equals("Done."), "html block: words only");
        check(BridgesCore.plainReply("Done.\n```html\n<html><body><h1>Flight</h1></body></html>\n```").equals("Done."), "html block dropped");
        check(BridgesCore.plainReply("<div><b>Flight</b> LF718</div><div>Tue 14:30 &amp; gate 5</div>").equals("Flight LF718\nTue 14:30 & gate 5"), "tags and entities");
        check(BridgesCore.plainReply("2 < 3 and 5 > 4").equals("2 < 3 and 5 > 4"), "comparisons are not tags");
        System.out.println("BridgesCoreTest: " + checks + " checks");
        System.out.println("BridgesCoreTest: all passed");
    }

    // MailDatesTests.testFormats
    private static void mailFormats() {
        days("departs Tuesday 22 December 2026 at 14:30", day(2026, 12, 22));
        days("Abflug: 22. Dezember 2026, 14:30 Uhr", day(2026, 12, 22));
        days("Lähtö 22. joulukuuta 2026 klo 14.30", day(2026, 12, 22));
        days("Dec 22, 2026 2:30 PM", day(2026, 12, 22));
        days("on 2026-12-22 from BER", day(2026, 12, 22));
        days("am 22.12.2026 um 14:30", day(2026, 12, 22));
        days("22/12/26", day(2026, 12, 22));
        days("Ihr Flug ist am 22.12.2026.", day(2026, 12, 22));
        days("Flight on 22/12/2026.", day(2026, 12, 22));
        days("build 22.12.20.5");
        days("12/22/2026", day(2026, 12, 22));
        days("TUE 22DEC 14:30 BER-HEL", day(2026, 12, 22));
        days("the 22nd of December", day(2026, 12, 22));
        // No year: the year of the email, or the next one for a month already past.
        days("Sat 9 Jan 07:05", day(2027, 1, 9));
        days("Fri, Dec 18 at 09:00", day(2026, 12, 18));
        // A day shortly before the email stays in the past; it is not rolled into next year.
        daysRef("Your flight departed 1 December", day(2026, 12, 15), day(2026, 12, 1));
        daysRef("your stay from 28 December", day(2027, 1, 2), day(2026, 12, 28));
        daysRef("Flight on 29 February", day(2027, 11, 20), day(2028, 2, 29));   // only the next year has that day
        daysRef("Flight on 29 February", day(2026, 11, 20));
        check(BridgesCore.nearestAhead(Arrays.asList("Your flight departed 1 December"), Arrays.asList(day(2026, 12, 15)),
            day(2026, 12, 20), BERLIN) == null, "departed 1 December is not ahead");
        // Times and a year are not days of a month.
        days("22 Dec 14:30 to 22 Dec 17:25", day(2026, 12, 22), day(2026, 12, 22));
        days("December 2026 newsletter, gate closes 14:30, version 1.2, 30 February 2027");
    }

    // MailDatesTests.testNearestAhead
    private static void nearestAhead() {
        String later = "Your trip to Lisbon\nFlight LF731 Berlin to Lisbon departs Saturday 9 January 2027 at 07:05.";
        String sooner = "Booking confirmed\nBooked on 14 December 2026. Flight LF402 departs Tuesday 22 December 2026 at 14:30 from Berlin.";
        String past = "Thanks for flying with us\nWe hope you enjoyed flight LF118 to Vienna on 2 December 2026.";
        Date now = day(2026, 12, 20);
        List<Date> refs = Arrays.asList(day(2026, 12, 19), day(2026, 12, 14), day(2026, 12, 3));
        BridgesCore.Nearest pick = BridgesCore.nearestAhead(Arrays.asList(later, sooner, past), refs, now, BERLIN);
        check(pick != null && pick.index == 1, "nearest index");
        check(pick.found.day.equals(day(2026, 12, 22)), "nearest day " + pick.found.day);
        check(pick.withDates == 2, "withDates " + pick.withDates);
        // Today counts as ahead; nothing ahead gives null.
        BridgesCore.Nearest today = BridgesCore.nearestAhead(Arrays.asList(past, "flight today 20 Dec 2026"), refs, now, BERLIN);
        check(today != null && today.index == 1, "today counts as ahead");
        check(BridgesCore.nearestAhead(Arrays.asList(past, "no dates here"), refs, now, BERLIN) == null, "nothing ahead");
    }

    // MailDatesTests.testAsksNext
    private static void asksNext() {
        check(BridgesCore.asksNext("search gmail for my next flight"), "asksNext next flight");
        check(BridgesCore.asksNext("When is my upcoming trip?"), "asksNext upcoming");
        check(!BridgesCore.asksNext("search gmail for the invoice from the bank"), "asksNext invoice");
    }

    // MailDatesTests.testEventArgs
    private static void eventArgs() {
        Date now = at(2026, 12, 20, 21);
        Map<String, String> a = BridgesCore.eventArgs("Your next flight is LF718 to Hangzhou on Tuesday, 22 December 2026, departing at 14:30 and arriving on 23 December at 08:45.", now, BERLIN);
        check(a != null && "Flight LF718 to Hangzhou".equals(a.get("title")), "title " + a);
        check("2026-12-22 14:30".equals(a.get("start")), "start " + a);
        Map<String, String> b = BridgesCore.eventArgs("Flight LF718 departs at 14:30 on 22 December 2026, arriving at 08:45 on 23 December 2026.", now, BERLIN);
        check(b != null && "2026-12-22 14:30".equals(b.get("start")), "departure time " + b);
        // A party size or a range? No time is better than a wrong one.
        for (String guess : new String[] {"Table for 2 \u2013 8 PM, 22 December 2026", "Dinner for 4 - 8:00 PM on 22 December 2026", "Dinner for 6-19:30 on 22 December 2026",
                "Open day 10 - 16:00 on 22 December 2026", "Study group 10 - 12:30 on 22 December 2026", "Tennis court 18-19:30 on 22 December 2026", "Kino 18 - 20:30, 22 December 2026"})
            check(BridgesCore.eventArgs(guess, now, BERLIN) == null, "a guessed time: " + guess);
        check("2026-12-22 20:15".equals(BridgesCore.eventArgs("Kino 3 \u2013 20:15, 22 December 2026", now, BERLIN).get("start")), "cinema 3");
        Map<String, String> c = BridgesCore.eventArgs("Meeting on 22 December 2026 at 09:15.", now, BERLIN);
        check(c != null && "2026-12-22 09:15".equals(c.get("start")), "meeting " + c);
        check(BridgesCore.eventArgs("Your flight LF718 left on 1 December 2026 at 14:30.", now, BERLIN) == null, "past flight");
        // The model wrote the flight as a web page (Fold8, 21 Dec 2026): the app reads its words.
        Map<String, String> h = BridgesCore.eventArgs(BridgesCore.plainReply("<html><body><h1>Flight LF718 to Hangzhou</h1>"
                + "<p>Departs on 22 December 2026 at 14:30</p></body></html>"), now, BERLIN);
        check(h != null && "2026-12-22 14:30".equals(h.get("start")), "event from a page " + h);
        check(BridgesCore.eventArgs("Your next flight is on 22 December 2026.", now, BERLIN) == null, "no time");
        // A dotted date is not a time, PM is the afternoon, and Finnish and German times are times (24 Dec 2026).
        String[][] starts = {
            {"Your flight LF718 to Hangzhou is on 22.12.2026 at 14:30.", "2026-12-22 14:30"},
            {"Dein Flug LF718 ist am 22.12.2026 um 14:30 Uhr.", "2026-12-22 14:30"},
            {"Dein Flug geht am 22.12.2026 um 14.30 Uhr.", "2026-12-22 14:30"},
            {"Dein Flug geht um 12:30 am Dienstag, 22. Dezember 2026.", "2026-12-22 12:30"},
            {"Your visit: 12:30 am 22. Dezember 2026", "2026-12-22 12:30"},
            {"Das Konzert ist am 22. Dezember 2026 um 19 Uhr.", "2026-12-22 19:00"},
            {"L\u00e4ht\u00f6 22.12.2026 klo 14.30.", "2026-12-22 14:30"},
            {"Hammasl\u00e4\u00e4k\u00e4ri 22. joulukuuta 2026 klo 9.10.", "2026-12-22 09:10"},
            {"Konsertti on 22. joulukuuta 2026 klo 19.", "2026-12-22 19:00"},
            {"Departure 22.12.2026 at 14:30", "2026-12-22 14:30"},
            {"Booked on 14.12.2026. It leaves on 22 December 2026 at 14:30.", "2026-12-22 14:30"},
            {"23 December 2026, 12.50 euros per person, starts 19:00", "2026-12-23 19:00"},
            {"23 December 2026, 22.12. is sold out, starts 19:00", "2026-12-23 19:00"},
            {"Meeting on 22 December 2026, 14.30", "2026-12-22 14:30"},
            {"Your flight LF718 to Hangzhou is on Tuesday, December 22, 2026 at 2:30 PM.", "2026-12-22 14:30"},
            {"It departs at 2:30\u202fPM on December 22, 2026.", "2026-12-22 14:30"},
            {"Dinner is on December 22, 2026 at 7 PM.", "2026-12-22 19:00"},
            {"Dinner is on December 22, 2026 at 7 p.m.", "2026-12-22 19:00"},
            {"The flight is on December 22, 2026 at 12:15 AM.", "2026-12-22 00:15"},
            {"Lunch on December 22, 2026 at 12:15 pm.", "2026-12-22 12:15"},
            {"Meet at 14:30 on 22.12.2026.", "2026-12-22 14:30"},
        };
        for (String[] s : starts) {
            Map<String, String> got = BridgesCore.eventArgs(s[0], now, BERLIN);
            check(got != null && s[1].equals(got.get("start")), s[0] + " -> " + got);
        }
        for (String s : new String[] {"Tickets for 22 December 2026 cost 12.50 euros.", "The fair is open until 22.12.2026.", "Gate 7 am Dienstag, 22.12.2026"})
            check(BridgesCore.eventArgs(s, now, BERLIN) == null, "no time in: " + s);
        // "7 to 9 PM" is one time, its start (24 Dec 2026: the end was saved).
        String[][] ranges = {
            {"Dinner is on December 22, 2026 from 7 to 9 PM.", "2026-12-22 19:00"},
            {"Your class is on December 23, 2026, 10 to 11 am", "2026-12-23 10:00"},
            {"The meeting is on December 22, 2026 from 2 to 3 PM.", "2026-12-22 14:00"},
            {"The meeting is on December 22, 2026 from 2:00 to 3:30 PM.", "2026-12-22 14:00"},
            {"Lunch is on December 22, 2026, 11 to 1 PM.", "2026-12-22 11:00"},
            {"Lunch is on December 22, 2026, 12-2 pm.", "2026-12-22 12:00"},
            {"The party is on December 22, 2026, 10 to 12 AM.", "2026-12-22 22:00"},
            {"The meeting is on December 22, 2026, 9:30 to 11 AM.", "2026-12-22 09:30"},
            {"7 PM to 9 PM on December 22, 2026", "2026-12-22 19:00"},
            {"14:00 \u2013 15:30 on 22 December 2026", "2026-12-22 14:00"},
            {"It is open between 7 and 9 p.m. on December 22, 2026.", "2026-12-22 19:00"},
            {"Das Konzert ist am 22. Dezember 2026 von 19 bis 21 Uhr.", "2026-12-22 19:00"},
            {"Der Termin ist am 22. Dezember 2026 von 14-16 Uhr.", "2026-12-22 14:00"},
            {"Der Termin ist am 22. Dezember 2026 von 14:15 bis 16 Uhr.", "2026-12-22 14:15"},
            {"Konsertti 22.12.2026 klo 19\u201321.", "2026-12-22 19:00"},
            {"M\u00f6te 22 december 2026 kl. 14.00-15.30", "2026-12-22 14:00"},
            {"22 December 2026, gate 7 - 2:30 PM", "2026-12-22 14:30"},
            // A flight, a hall or a session before its time is no range (24 Dec 2026).
            {"On 22 December 2026: LH 12 \u2013 14:30, arriving 16:45.", "2026-12-22 14:30"},
            {"22 December 2026: AY 5 - 14:30, arrival 16:45", "2026-12-22 14:30"},
            {"22 December 2026: AY 5 - 2:30 PM", "2026-12-22 14:30"},
            {"Your flight is on 22 December 2026. LH 12 - 14:30, landing at 16:45.", "2026-12-22 14:30"},
            {"Your flight LF 18 - 14:30 on 22 December 2026 to Rome", "2026-12-22 14:30"},
            {"22 December 2026, Block 5 - 20:15", "2026-12-22 20:15"},
            {"22 December 2026, Session 3 - 14:30", "2026-12-22 14:30"},
            {"22 December 2026, Session 3 - 2:30 PM", "2026-12-22 14:30"},
            {"Your group 5 to 6 pm on 22 December 2026", "2026-12-22 17:00"},
            {"Your lesson 10 to 11 AM on 22 December 2026", "2026-12-22 10:00"},
            {"22 December 2026, Studio 2 \u2013 20:15", "2026-12-22 20:15"},
            {"22 December 2026, Pavilion 2 \u2013 20:15", "2026-12-22 20:15"},
            {"Your meeting is on 22 December 2026, 9 to 10:30, lunch at 12:00.", "2026-12-22 09:00"},
            {"22 December 2026, 12 \u2013 14:30", "2026-12-22 12:00"},
            {"Yoga 18 \u2013 19:30 on 22 December 2026", "2026-12-22 18:00"},
            {"Party on 22 December 2026, 22 \u2013 02:00", "2026-12-22 22:00"},
            {"Your meeting 12 \u2013 14:30 on 22 December 2026", "2026-12-22 12:00"},
            // An English text with a German or Dutch name in it: AM is the morning.
            {"Your appointment with Dr. van der Meer is on 5 January 2027 at 9 AM. The clinic closes at 5 PM.", "2027-01-05 09:00"},
            {"Your guided tour at Haus der Kunst is on 5 January 2027 at 11 AM and ends at 1 PM.", "2027-01-05 11:00"},
            {"Your guided tour at Haus der Kunst is on 5 January 2027 at 11 am and ends at 1 pm.", "2027-01-05 11:00"},
            {"Your appointment with Dr. van der Meer is on 5 January 2027 at 12:15 AM.", "2027-01-05 00:15"},
            {"Your appointment with Dr. van der Meer is on 5 January 2027, at 12:15 am", "2027-01-05 00:15"},
            {"Das Treffen ist um 12:30 am Eingang, 22. Dezember 2026", "2026-12-22 12:30"},
            {"Das Treffen ist am 22. Dezember 2026, 12:30 am Eingang", "2026-12-22 12:30"},
            // A range is saved at its start, never at its end.
            {"Workshop with Tom 9-16:30, 22 December 2026", "2026-12-22 09:00"},
            {"Morning class 6 - 12 PM on 22 December 2026", "2026-12-22 06:00"},
            {"22 December 2026: breakfast 6 - 12:30 pm", "2026-12-22 06:00"},
            // "9 am Hauptbahnhof" in an English text is the morning.
            {"Your train on 5 January 2027 leaves at 9 am Hauptbahnhof Munich, arriving 1 pm", "2027-01-05 09:00"},
            {"Pickup 5 January 2027 at 11 am Flughafen Berlin, drop off 1 pm", "2027-01-05 11:00"},
            {"Your train: 9 am Hauptbahnhof, 5 January 2027, arriving 1 pm", "2027-01-05 09:00"},
            {"Haus der Kunst 5 January 2027 11 am and ends 1 pm", "2027-01-05 11:00"},
            {"Dr. van der Meer: 5 January 2027, 9 am check-up, closes 5 pm", "2027-01-05 09:00"},
            {"Abfahrt 22. Dezember 2026, 12:30 am Hauptbahnhof", "2026-12-22 12:30"},
            {"The fair is from 20 to 22 December 2026 and opens at 9:00.", "2026-12-22 09:00"},
            // A dotted time that ends its sentence, and a price beside a dotted time.
            {"M\u00f6tet \u00e4r 22 december 2026 kl. 14.10.", "2026-12-22 14:10"},
            {"M\u00f8det er 22 december 2026 kl. 9.05.", "2026-12-22 09:05"},
            {"Juna l\u00e4htee 22. joulukuuta 2026 14.05.", "2026-12-22 14:05"},
            {"Flight on 22 December 2026, 14.10.", "2026-12-22 14:10"},
            {"Il volo \u00e8 22/12/2026 alle ore 14.10.", "2026-12-22 14:10"},
            {"23 December 2026, EUR 12.50, doors 19.30", "2026-12-23 19:30"},
        };
        for (String[] s : ranges) {
            Map<String, String> got = BridgesCore.eventArgs(s[0], now, BERLIN);
            check(got != null && s[1].equals(got.get("start")), s[0] + " -> " + got);
        }
        for (String s : new String[] {"Dinner for 2 to 7 PM on December 22, 2026", "The market is open on December 22, 2026 until 9 PM.", "On 23 December 2026, 22.12. is sold out.", "22 December 2026, 12.50 to 14.30 euros",
                "3 billets \u00e0 12 euros, 22/12/2026", "Christmas market 11 - 20:00 on 22 December 2026", "Ice skating 13 - 18:00 on 22 December 2026",
                "Shift 6 \u2013 14:30 on 22 December 2026", "Rehearsal 5 - 6:30 on 22 December 2026"})
            check(BridgesCore.eventArgs(s, now, BERLIN) == null, "no sure time in: " + s + " = " + BridgesCore.eventArgs(s, now, BERLIN));
        // The chat's event is saved without asking, so only a request that means it takes it.
        String rome = "Your next flight is LF718 to Rome on Tuesday, 22 December 2026, departing at 14:30.";
        for (String s : new String[] {"put it on my calendar", "add my flight to my calendar", "add flight to calendar", "add to my calendar",
                "save the flight in my calendar please", "Add this event to the calendar", "add my trip to Rome to my calendar",
                "add to my calendar, please", "Can you add that to my calendar?", "may I add it to my calendar",
                "put it on my calendar, it is important", "Great, thanks! Now put it on my calendar", "When is my flight? Put it on my calendar", "add the flight you found to my calendar",
                // What the request says of its own is in the answer.
                "save the flight on 22 December to my calendar", "add this event to my calendar for 22 December at 14:30",
                "add my flight on Tuesday to my calendar", "add flight LF718 to my calendar", "add flight LF 718 to my calendar",
                "add my Rome flight to my calendar", "add my flight to Rome Airport to my calendar", "add the flight at 2:30 PM to my calendar",
                "add my flight on the 22nd to my calendar", "save the flight on 22.12.2026 to my calendar", "add my afternoon flight to my calendar"})
            check("2026-12-22 14:30".equals(start(s, now, rome)), "means the chat's event: " + s + " = " + start(s, now, rome));
        for (String s : new String[] {"add dentist on Friday at 10 to my calendar", "add dentist to my calendar", "add a flight to Rome to my calendar",
                "put lunch with Anna on 24.12.2026 on my calendar", "add it to my calendar tomorrow at 10", "put it on my calendar at 15:00",
                "add a dinner reservation to my calendar", "add a hotel booking to my calendar", "add another flight to Paris to my calendar",
                "add an early flight to Rome to my calendar", "add a return flight to my calendar", "add a business trip to my calendar",
                "add Anna's flight to my calendar", "add my trip to Rome in January to my calendar", "add my flight on the 5th to my calendar",
                "add dinner reservation to my calendar", "add this to my calendar: dentist", "add to my calendar a dentist visit",
                // Another event than the chat's flight (24 Dec 2026).
                "add the meeting with Anna to my calendar", "put the concert on my calendar", "add my appointment with the dentist to my calendar",
                "add the hotel booking to my calendar", "add that lunch with Tom to my calendar", "Add this: lunch with Tom, to my calendar",
                "put my mom's visit on my calendar, it is important", "add the train to my calendar", "add to my calendar the meeting with Anna",
                "add the yoga session to calendar", "add my return flight to my calendar", "add flight LF719 to my calendar",
                "add my flight on Friday to my calendar", "add my Paris flight to my calendar", "save the flight on 23 December to my calendar",
                "add my flight at 9 to my calendar", "add my morning flight to my calendar", "add it to my calendar next week",
                "Anna's coming over, put that on my calendar", "The concert was great. Put it on my calendar"})
            check(start(s, now, rome) == null, "another event: " + s + " = " + start(s, now, rome));
        // Nothing in the request points at the flight, or its own event stands in the sentence before or on the next line.
        for (String s : new String[] {"add my last day of work to my calendar", "add my first day at work to my calendar", "put our family day on my calendar", "add our family trip to my calendar", "add work to my calendar", "add family time to my calendar", "add my personal day to my calendar", "add the Apple event to my calendar", "schedule time for work on my calendar", "put work on my work calendar", "Concert at the Philharmonie. Add to calendar please", "Dentist! Add to my calendar", "Tom's party. Add to my calendar", "I have an exam, so add to my calendar", "Bob is coming. Add to my calendar.", "Add to calendar\nDentist", "Add to my calendar.\ndinner with tom", "Dentist\nadd to calendar"})
            check(start(s, now, rome) == null, "no reason to take the flight: " + s + " = " + start(s, now, rome));
        for (String s : new String[] {"add it to my work calendar", "add this flight to my personal calendar", "add to Google Calendar", "Great, thanks! Add to my calendar", "Perfect\nadd to calendar", "Add to my calendar\nThank you", "When is my flight? Add to my calendar", "That time works for me. Put it on my calendar", "add all of it to my calendar", "add the last flight to my calendar", "add the date and time to my calendar", "add this new flight to my calendar"})
            check("2026-12-22 14:30".equals(start(s, now, rome)), "still the chat's event: " + s + " = " + start(s, now, rome));
        // Of two flights "the last one" or "both" is not the first.
        String two = "Your next flights: LF718 to Rome on 22 December 2026 at 14:30. LF719 to Berlin on 26 December 2026 at 10:00.";
        for (String s : new String[] {"add the last one to my calendar", "add the last flight to my calendar", "add both flights to my calendar", "add the first one to my calendar", "add all flights to my calendar", "add them to my calendar", "Both look good. Add to my calendar"})
            check(start(s, now, two) == null, "one of two flights: " + s + " = " + start(s, now, two));
        check("2026-12-26 10:00".equals(start("add the flight to Berlin to my calendar", now, two)), "the second flight by its place");
        // A train by its number.
        for (String train : new String[] {"Your ICE 599 to Munich leaves on 22 December 2026 at 14:30.", "Your RE 7 to Munich is on 22 December 2026 at 14:30."})
            for (String s : new String[] {"add the train to my calendar", "add my train to Munich to my calendar"})
                check("2026-12-22 14:30".equals(start(s, now, train)), "the train: " + s + ", " + train);
        check(start("add ICE 600 to my calendar", now, "Your ICE 599 to Munich leaves on 22 December 2026 at 14:30.") == null, "another train");
        String flight = "Your flight LF718 to Hangzhou is on 22 December 2026 at 14:30.";
        check("2026-12-22 14:30".equals(start("put it on my calendar", now, "I will add it.", flight)), "the chat's event");
        check("2026-12-22 14:30".equals(start("add my flight to Hangzhou to my calendar", now, flight)), "the chat's event by place");
        check("2026-12-22 14:30".equals(start("put it on my calendar", now, "Today is 20 December. I added the flight on 22 December.", flight)), "the same day named again");
        check(start("add my flight to Rome to my calendar", now, flight) == null, "a flight to another place");
        check(start("put it on my calendar", now, "Dinner is on 23 December 2026.", flight) == null, "the newest answer's day has no time");
        check(start("add a dinner reservation to my calendar", now, "When is it?", flight) == null, "another event is not the chat's");
        check(start("add dentist on Friday at 10 to my calendar", now, "Sure, I will add the dentist appointment.", flight) == null, "the dentist is not the flight");
        // An answer that tells of two events: the one the request names, or none.
        String both = "Your flight LF718 to Hangzhou is on 22 December 2026 at 14:30. Your meeting with Anna is on 23 December 2026 at 10:00.";
        check("2026-12-23 10:00".equals(start("add the meeting with Anna to my calendar", now, both)), "the meeting of two events");
        check("2026-12-22 14:30".equals(start("add my flight to my calendar", now, both)), "the flight of two events");
        check("2026-12-22 14:30".equals(start("add my flight to my calendar", now, "Your flight is LF718. It departs on 22 December 2026 at 14:30.\nYour hotel: 23 December 2026, 15:00")), "the flight, then a hotel");
        check("2026-12-22 14:30".equals(start("add my flight to my calendar", now, "Your flight departs on 22 December 2026 at 14:30, arriving at 08:45 on 23 December.")), "a flight that lands the next day");
        check(start("add the meeting with Tom to my calendar", now, "Meeting with Anna on 22 December 2026 at 10:00. Meeting with Tom at 14:00.") == null, "Tom's day is not said");
        check(start("add the meeting with Tom to my calendar", now, "You meet Anna on 22 December 2026 at 10:00, Tom on 23 December 2026 at 11:00.") == null, "two meetings in one sentence");
        check(start("add the meeting with Tom to my calendar", now, both) == null, "no meeting with Tom");
        // Dinner is another thing than the flight; a flight that was moved is not.
        check("2026-12-22 14:30".equals(start("add my flight to my calendar", now, "Dinner is on 23 December 2026 at 19:00.", flight)), "the flight, not the newer dinner");
        check(start("add my flight to Hangzhou to my calendar", now, "It was moved to 23 December 2026 at 10:00.", flight) == null, "the flight was moved");
        // Finnish and German places and names, whole (24 Dec 2026: "Flight AY123 to Jyv").
        String north = "Your flight AY123 to Jyv\u00e4skyl\u00e4 is on 22 December 2026 at 14:30.";
        check("Flight AY123 to Jyv\u00e4skyl\u00e4".equals(BridgesCore.eventArgs(north, now, BERLIN).get("title")), "a Finnish place " + BridgesCore.eventArgs(north, now, BERLIN));
        check("Flight LH456 to M\u00fcnchen".equals(BridgesCore.eventArgs("Your flight LH456 to M\u00fcnchen is on 22 December 2026 at 14:30.", now, BERLIN).get("title")), "a German place");
        check("2026-12-22 14:30".equals(start("add my flight to Jyv\u00e4skyl\u00e4 to my calendar", now, north)), "the flight by its Finnish place");
        check(start("add my flight to M\u00fcnchen to my calendar", now, north) == null, "a flight to another German place");
        check(start("add my flight to Jyv\u00e4skyl\u00e4 to my calendar", now, "Your flight to Jyv\u00e4skyl\u00e4 was moved to 23 December 2026.", north) == null, "the Finnish flight was moved");
        check("2026-12-22 10:00".equals(start("add the meeting with V\u00e4in\u00f6 to my calendar", now, "Your meeting with V\u00e4in\u00f6 is on 22 December 2026 at 10:00.")), "a Finnish name");
        check(start("add the meeting with J\u00fcrgen to my calendar", now, "Your meeting with V\u00e4in\u00f6 is on 22 December 2026 at 10:00.") == null, "another name");
    }

    private static String start(String request, Date now, String... newestFirst) {
        Map<String, String> got = BridgesCore.chatEvent(request, Arrays.asList(newestFirst), now, BERLIN);
        return got == null ? null : got.get("start");
    }

    // MailDatesTests.testWantsNearest
    private static void wantsNearest() {
        check(BridgesCore.wantsNearest("search for my flight", "flight"), "wantsNearest flight");
        check(BridgesCore.wantsNearest("search gmail for my flight to Helsinki", "flight helsinki"), "wantsNearest helsinki");
        check(BridgesCore.wantsNearest("when is my next dentist visit in my email", "dentist visit"), "wantsNearest dentist");
        check(!BridgesCore.wantsNearest("search gmail for my last flight", "flight"), "wantsNearest last");
        check(!BridgesCore.wantsNearest("search gmail for all my flights", "flights"), "wantsNearest all");
        check(!BridgesCore.wantsNearest("search gmail for the invoice from the bank", "invoice bank"), "wantsNearest invoice");
    }

    // MailDatesTests.testExcerpt
    private static void excerpt() {
        String text = repeat("a", 1000) + "22 Dec" + repeat("b", 2000);
        String e = BridgesCore.excerpt(text, 1000);
        check(e.startsWith("…") && e.endsWith("…") && e.contains("22 Dec"), "excerpt marks");
        check(e.length() < 1210, "excerpt length " + e.length());
        check(BridgesCore.excerpt("short 22 Dec", 6).equals("short 22 Dec"), "short excerpt");
    }

    // AgentToolsCoreTests.testOpenApp, with the Android launch targets.
    private static String openTarget(String s) {
        String[] r = BridgesCore.openApp(s);
        return r == null ? null : r[1];
    }
    /** Whether the line opens `want` on a phone that has both apps. */
    private static boolean opens(String line, String want, String other) {
        for (String n : BridgesCore.appsAsked(line)) {
            String k = BridgesCore.appKey(n);
            if (k.equals(BridgesCore.appKey(want))) return true;
            if (k.equals(BridgesCore.appKey(other))) return false;
        }
        return false;
    }
    private static void openApp() {
        for (String s : new String[] {"open Instagram", "Open instagram.", "please open the Instagram app", "launch Instagram now",
                "avaa Instagram", "öffne Instagram", "can you open Instagram?"}) {
            if (!opens(s, "Instagram", "Insta Editor")) throw new AssertionError("app asked: " + s + " -> " + BridgesCore.appsAsked(s));
        }
        if (!BridgesCore.appKey("Whats App").equals(BridgesCore.appKey("WhatsApp"))) throw new AssertionError("whats app");
        for (String s : new String[] {"how do I open Instagram", "Instagram", "explain open source", "open"}) {
            if (!BridgesCore.appsAsked(s).isEmpty()) throw new AssertionError("no app asked: " + s);
        }
        // The full name wins over a shortened one; names with "My", "The" or "App" in them are found.
        for (String[] c : new String[][] {{"open My Files", "My Files", "Files"}, {"open files", "Files", "My Files"}, {"open Cash App", "Cash App", "Cash"},
                {"open the Weather Channel please", "The Weather Channel", "Weather"}, {"open my Instagram", "Instagram", "My"},
                {"open Google Now", "Google Now", "Google"}, {"open up WhatsApp now", "WhatsApp", "Now"}, {"open the calendar app", "Calendar", "App"}}) {
            if (!opens(c[0], c[1], c[2])) throw new AssertionError("which app: " + c[0] + " -> " + BridgesCore.appsAsked(c[0]));
        }
        // Messages for a room, never an app.
        for (String s : new String[] {"show me the calendar", "go to Slack", "switch to slack", "show inbox"}) {
            if (!BridgesCore.appsAsked(s).isEmpty()) throw new AssertionError("a message, not an app: " + s);
        }
        check(eq(openTarget("Open my calendar."), "calendar"), "open my calendar");
        check(eq(openTarget("show me the calendar app"), "calendar"), "calendar app");
        check(eq(openTarget("Open Slack"), "com.Slack"), "open slack");
        check(eq(openTarget("ok now open slack please"), "com.Slack"), "ok now open slack");
        check(openTarget("open my calendar and add the flight") == null, "calendar and more");
        check(openTarget("what is on my calendar") == null, "what is on my calendar");
        check(openTarget("message my team on slack about it") == null, "message slack");
    }

    // AgentToolsCoreTests.testServiceTool
    private static String tool(String s) { return BridgesCore.serviceTool(s, true, true, true, true); }
    private static String sendOnly(String s) { return BridgesCore.serviceTool(s, true, true, true, true, false); }
    private static void serviceTool() {
        // Found by the reviewer of the iPhone copy of these rules, 24 Dec 2026.
        for (String q : new String[] {"You put it on my calendar?", "So you put it on my calendar?", "Oh, did you add it to my calendar?", "Thank you, did you add it to my calendar?",
                "By the way, did you add it to my calendar?", "Did you add it to my calendar?", "did you already add it to my calendar", "Is it in my calendar?", "Have you saved it to my calendar?"}) {
            check(!"add_event".equals(BridgesCore.serviceTool(q, true, true, true, false)), "saved a second time: " + q);
            check(!"add_event".equals(BridgesCore.serviceTool(q, false, false, false, false)), "saved a second time: " + q);
        }
        for (String q : new String[] {"Is my flight on Tuesday, put it on my calendar", "Did you see the invite, put it on my calendar", "Is it on Friday, if so add it to my calendar",
                "Do you have the flight, save it in my calendar", "Didn't I ask you to add it to my calendar?", "Did you add it? If not, add it to my calendar"})
            check("add_event".equals(BridgesCore.serviceTool(q, true, true, true, false)), "an order: " + q);
        for (String q : new String[] {"Write a summary of the lease on Drive", "Please write an email based on the contract in Drive", "in Drive, what does the lease say", "Is there anything about taxes on Drive?",
                "anything new on Drive?", "what did Anna put on Drive?"})
            check("drive_search".equals(BridgesCore.serviceTool(q, true, true, true, false)), "Drive: " + q);
        for (String q : new String[] {"Save this answer to Drive", "upload this photo to Drive", "save it to Google Drive"})
            check(BridgesCore.serviceTool(q, true, true, true, false) == null, "Drive is only read: " + q);
        check(eq(tool("put it on my calendar"), "add_event"), "put on calendar");
        check(eq(tool("add the flight to my calendar please"), "add_event"), "add flight");
        check(eq(BridgesCore.serviceTool("put it on my calendar", false, false, false, false), "add_event"), "add_event unconnected");
        check(eq(tool("message my team on slack about it"), "slack_send"), "message team");
        check(eq(tool("tell the team on Slack that I land at five"), "slack_send"), "tell team");
        check(eq(tool("search slack for the release notes"), "slack_search"), "search slack");
        check(eq(tool("what is on my calendar tomorrow"), "calendar_events"), "what calendar");
        check(eq(tool("find the budget in my drive"), "drive_search"), "drive");
        check(eq(tool("check my inbox"), "gmail_search"), "inbox");
        check(tool("can i code without internet?") == null, "code without internet");
        check(eq(tool("Search Slack about my flight"), "slack_search"), "search slack about");
        check(eq(tool("Read the message on Slack"), "slack_search"), "read message");
        check(tool("Don't send a message on Slack") == null, "don't send");
        check(tool("Don't add this flight to my calendar") == null, "don't add");
        check(tool("Don’t send it to Slack") == null, "don't (curly) send");
        check(tool("do not put it on my calendar") == null, "do not put");
        check(eq(tool("Search Slack for my flight. Do not send anything."), "slack_search"), "two sentences");
        check(tool("How do I add an event to my calendar?") == null, "how do I");
        // "Drive" and "mail" as plain English words (24 Dec 2026): no service, and no "Google Drive is not connected".
        for (String s : new String[] {"How long does it take to drive from Helsinki to Tampere?", "Is it safe to drive after one beer?",
                "Find a scenic drive near Munich", "Check this email for mistakes: Dear Anna, thanks", "Write a new email to my landlord about the heating",
                "How much does it cost to mail a letter to Germany", "make a game about learning to drive", "find a 2TB hard drive",
                "I need to buy a present on the drive home", "Show me how to write an email", "open the email app settings",
                "Check this email for mistakes: Hi. I read your last email. Check my calendar.", "how long is my drive to work", "Find mistakes in the email below",
                "check my email for typos", "check my email to the landlord", "what is gmail", "what is Google Drive", "find a test drive in Berlin", "draft a short email about the new office",
                "is it bad to check email first thing in the morning", "what are the best ways to check email less often?", "list email providers",
                "find email templates", "tell me about the latest email scams", "write a story about new mail arriving at a castle",
                "write code to read email from an IMAP server", "get mail forwarding set up", "open a new email account", "find deleted hard drive files",
                "find a song to play on drive home", "check whether the email is polite", "Translate this:\nCheck my inbox", "find the inventor of email", "show me the history of email",
                "check the weather outlook for Berlin", "find the economic outlook for Germany",
                "what is the effect of sleep on drive", "is it cheaper to go on drive or by train", "are you good at motivation and drive", "find a USB drive", "check the drive",
                "what should I listen to on drive to work", "is it far on drive home?", "find podcasts about focus and drive",
                "what music is good on drive", "how long is it on Drive to Rome",
                // The film, the gear, a folder on a disk; Outlook the program.
                "who was in Drive with Ryan Gosling?", "tell me about the actors in Drive", "My car makes a noise when it is in Drive, why?", "why is my car stuck in Drive",
                "turn on Drive mode", "is it dangerous to leave a car in drive?", "what is a drive folder on Windows?", "format the drive folder on my USB stick",
                "make a web page about the actors in Drive", "what song plays in Drive", "write a report on Drive",
                "does Outlook support IMAP email?", "Is Outlook better than Gmail for email?", "how is Outlook different from Apple Mail?", "why can Outlook not find my email?"}) {
            check(tool(s) == null, "no service: " + s + " = " + tool(s));
            check(BridgesCore.serviceAsked(s) == null, "no service asked: " + s + " = " + BridgesCore.serviceAsked(s));
        }
        for (String s : new String[] {"search drive for the budget", "find the budget in Drive", "search my drive for the budget", "what is in my drive",
                "open my drive", "find the contract in Google Drive", "search google docs for the plan", "list my drive files", "look in the drive for the invoice",
                "find the presentation on Drive", "get the lease from drive", "show me what is on drive", "show my recent drive files",
                // Plain requests for Drive (24 Dec 2026).
                "check Drive", "What's on Drive?", "do I have a lease on Drive?", "is my lease on Drive", "search the lease on Drive and summarize it",
                "find lease on Drive then summarize", "find the Drive document about taxes", "what's in the Drive folder Taxes?", "Search Drive: lease",
                "whats on drive", "search drive", "Open Drive, please", "is there a lease on Drive and who signed it?", "search drive and summarize the lease",
                "summarize the lease on Drive", "tell me what my lease on Drive says", "what files are on drive",
                "the lease on Drive, what does it say", "when does the lease on Drive end", "my CV from Drive please", "do I have photos in Drive", "do I have a car insurance file on Drive?"})
            check(eq(tool(s), "drive_search"), "drive: " + s + " = " + tool(s));
        for (String s : new String[] {"any new email?", "check my email", "check email", "any unread mail", "new mail from the bank", "find the email from Anna",
                "read my latest email and write a reply", "show me my emails", "find the invoice in my email", "search mail for the invoice",
                "is there an email from Lufthansa? check it", "read the message in my inbox", "any email about the trip?",
                "find the flight confirmation email", "find the hotel confirmation email", "search my work email for the contract",
                "search the web and my email for flights", "show me Anna's email", "find an email I sent to Anna last week",
                "check whether Anna sent an email", "search my gmail account for the invoice", "Can you do this for me: check my inbox",
                "Please do the following: search my email for the invoice"}) {
            check(eq(tool(s), "gmail_search"), "mail: " + s + " = " + tool(s));
            check(eq(BridgesCore.serviceAsked(s), "Gmail"), "mail asked: " + s);
        }
        // "This" and a colon or a first line before the request itself (24 Dec 2026).
        check(eq(tool("this is the invite:\nConcert on 22 December at 19:00\nAdd it to my calendar"), "add_event"), "invite, then add it");
        check(eq(tool("My flight is this Tuesday\nput it on my calendar"), "add_event"), "this Tuesday, next line");
        check(eq(tool("I need this: what's on my calendar tomorrow?"), "calendar_events"), "I need this:");
        check(eq(tool("These are my notes:\nmeeting Anna\nPost them on slack in #team"), "slack_send"), "notes, then post");
        check(eq(tool("Move this to 10:30 and put it on my calendar"), "add_event"), "a time is no colon before a text");
        check(eq(tool("add this to my calendar: dentist on Friday at 10"), "add_event"), "add this:");
        check(eq(tool("Put it on my calendar."), "add_event"), "put with period");
        check(BridgesCore.serviceTool("message my team on slack about it", true, true, true, false) == null, "slack off");
        // A build that only sends to Slack: an order to send is no search because of a "list", "what" or "open" in it.
        for (String s : new String[] {"Send my shopping list to #team on Slack", "Post what we agreed to #team on Slack", "Send a note that the shop is open to #team on Slack",
                "Can you please send my shopping list to #team on Slack?", "These are my notes:\nmeeting Anna\nPost what is above to #team on Slack", "Tell #team on Slack I'm late",
                "Ok, send my list to #team on Slack", "I want you to send my list to #team on Slack", "Tell Anna what we agreed on Slack", "tell my team what time we open on Slack",
                "Write a summary of what we agreed to #team on Slack"})
            check(eq(sendOnly(s), "slack_send"), "only sends: " + s + " = " + sendOnly(s));
        for (String s : new String[] {"Search Slack for my flight", "Read the message on Slack", "Tell me what is new on Slack", "What did Anna send on Slack?",
                "Write a summary of what's new in Slack", "Tell us what is new on Slack", "Can you tell what Anna wrote on Slack?", "Write an email about what is on Slack", "Tell us what there is to read on Slack",
                "Search Slack for my flight. Then send it to #team on Slack."})
            check(eq(sendOnly(s), "slack_search"), "still a search: " + s + " = " + sendOnly(s));
        check(sendOnly("Don't send my shopping list to #team on Slack") == null && eq(sendOnly("what is on my calendar tomorrow"), "calendar_events"), "only sends: the rest as before");
        Date sunday = at(2026, 12, 20, 21);
        check(BridgesCore.toolHint("slack_send", "", sunday, BERLIN).contains("[App: today is Sunday 2026-12-20. This needs the slack_send tool."), "toolHint date");
        check(BridgesCore.toolHint("add_event").contains("only the add_event tool call (title, start as YYYY-MM-DD HH:MM)"), "toolHint args");
        check(BridgesCore.serviceNudge("slack_send").contains("slack_send tool call (channel, text)"), "serviceNudge tool");
        check(BridgesCore.nowLine(sunday, BERLIN).equals("[App: it is now Sunday 2026-12-20 21:00]\n"), "nowLine " + BridgesCore.nowLine(sunday, BERLIN));
        outlookTool();
        check(BridgesCore.serviceNudge(null).equals(BridgesCore.serviceNudge), "serviceNudge generic");
    }

    private static void named(String text, Date now, String expected) {
        String got = BridgesCore.namedDays(text, now, BERLIN);
        check(got.equals(expected), "named days: " + text + " = " + got);
    }

    // The days a request names get their dates from the app (31 Dec 2026).
    private static void namedDays() {
        Date thu = at(2026, 12, 31, 21);
        String tomorrow = ", tomorrow is Friday 2027-01-01", yesterday = ", yesterday is Wednesday 2026-12-30", after = ", the day after tomorrow is Saturday 2027-01-02";
        String both = ", Friday is 2027-01-01, the Friday after is 2027-01-08", thursdays = ", Thursday is 2026-12-31, the Thursday after is 2027-01-07";
        String friday = ", Friday is 2027-01-01", saturday = ", Saturday is 2027-01-02", monday = ", Monday is 2027-01-04", lastMonday = ", last Monday is 2026-12-28";
        check(BridgesCore.toolHint("calendar_events", "What is on my calendar tomorrow and on Saturday?", thu, BERLIN).equals("\n\n[App: today is Thursday 2026-12-31" + tomorrow + saturday
                + ". This needs the calendar_events tool. Reply with only the calendar_events tool call (the days asked about), filled in from this conversation."
                + " Name days by weekday and date, never \"tomorrow\" or \"today\". No words before it.]"), "toolHint with days");
        for (String s : new String[] {"gym tomorrow at 7", "TOMORROW", "What's tomorrow's plan?", "kuntosali huomenna klo 7", "Siirr\u00e4 se huomiseksi", "Arzttermin morgen um 9", "Morgen fr\u00fch zum Arzt",
                "bis morgen", "Anna hat Geburtstag morgen"}) named(s, thu, tomorrow);
        for (String s : new String[] {"What did I have yesterday?", "mit\u00e4 oli eilen", "eilisen kokous", "Was war gestern?"}) named(s, thu, yesterday);
        for (String s : new String[] {"the day after tomorrow at 10", "ylihuomenna", "\u00dcbermorgen um 10", "u\u0308bermorgen", "uebermorgen"}) named(s, thu, after);
        for (String s : new String[] {"dentist on Friday", "FRIDAY!", "hammasl\u00e4\u00e4k\u00e4ri perjantaina", "siirr\u00e4 perjantaiksi", "perjantai-iltana", "am Freitag um 10", "Freitagabend"}) named(s, thu, friday);
        for (String s : new String[] {"Saturday", "lauantaina", "Samstag", "am Sonnabend", "Samstag Morgen"}) named(s, thu, saturday);
        for (String s : new String[] {"Monday", "maanantaina", "maanantaihin", "Montag morgen", "next Monday", "ensi maanantaina", "n\u00e4chsten Montag", "Monday next week"}) named(s, thu, monday);
        for (String s : new String[] {"last Monday", "viime maanantaina", "letzten Montag"}) named(s, thu, lastMonday);
        for (String s : new String[] {"Sunday", "sunnuntaina", "Sonntag", "The Sunday Times on my calendar"}) named(s, thu, ", Sunday is 2027-01-03");
        for (String s : new String[] {"Tuesday", "tiistaina", "Dienstag"}) named(s, thu, ", Tuesday is 2027-01-05");
        for (String s : new String[] {"Wednesday", "keskiviikkona", "keskiviikoksi", "keskiviikko", "Mittwoch"}) named(s, thu, ", Wednesday is 2027-01-06");
        for (String s : new String[] {"Thursday", "torstaina", "Donnerstag", "next Thursday"}) named(s, thu, thursdays);
        named("last Thursday", thu, ", last Thursday is 2026-12-24");
        for (String s : new String[] {"next Friday", "ensi perjantaina", "n\u00e4chsten Freitag", "Friday, I mean next Friday", "next Friday, yes Friday", "Friday next week"}) named(s, thu, both);
        named("next Friday", at(2026, 12, 30, 9), both);
        named("next Friday", at(2026, 12, 29, 9), friday);
        named("Friday next week", at(2026, 12, 28, 9), both);
        named("Monday next week", at(2027, 1, 3, 9), monday);
        // A question about the past: the day before today too.
        for (String s : new String[] {"What was on my calendar on Monday?", "What did I have on Monday", "Mit\u00e4 kalenterissa oli maanantaina?", "Was hatte ich am Montag?"}) named(s, thu, monday + lastMonday);
        named("Was steht am Montag in meinem Kalender?", thu, monday);
        named("I was ill, dentist on Friday", thu, friday);
        named("What did I have on Thursday?", thu, ", Thursday is 2026-12-31, last Thursday is 2026-12-24");
        // No day, or a word that only looks like one.
        for (String s : new String[] {"", "What is on my calendar?", "today at 5", "the cat sat on the mat, mon ami", "every day but Sundays", "Mondayish", "xtomorrow", "Guten Morgen", "am Morgen", "heute Morgen um 8",
                "morgens", "maanantaisin", "montags", "Fridays_at_5"}) named(s, thu, "");
        // The date itself is there, or the week before is meant: the next one would be wrong.
        for (String s : new String[] {"dentist on Friday 15 January at 10", "Friday, January 15", "Friday the 15th", "Friday 2027-01-15", "Freitag, den 15. Januar", "perjantaina 15.1. klo 10",
                "the first Monday of March", "What was on my calendar on Friday last week?"}) named(s, thu, "");
        for (String s : new String[] {"Friday last week", "last week on Friday", "last week Friday at 10", "Friday of last week", "Friday in the last week", "last week's Friday meeting", "Friday morning last week",
                "Monday and Tuesday last week", "Monday to Friday last week", "Monday, Tuesday and Friday last week", "last week on Monday and Tuesday", "Saturday last weekend", "Friday last week, 25 December",
                "viime viikon perjantaina", "viime viikolla perjantaina", "perjantaina viime viikolla", "maanantaina ja tiistaina viime viikolla", "letzte Woche Freitag", "letzte Woche am Freitag",
                "letzte Woche Freitag Morgen um 9", "am Freitag letzter Woche", "Freitag der letzten Woche", "am Freitag in der letzten Woche"}) named(s, thu, "");
        // Last week and a weekday that have nothing to do with each other: the weekday still gets its date.
        for (String s : new String[] {"Add the meeting we missed last week to my calendar on Friday at 10", "Show my calendar for last week and Friday", "Was last week good? Add dentist on Friday",
                "Move the dentist I missed last week to Friday", "Friday and last week", "viime viikolla j\u00e4i v\u00e4liin, lis\u00e4\u00e4 hammasl\u00e4\u00e4k\u00e4ri perjantaina", "Letzte Woche war ich krank, Zahnarzt am Freitag um 10"})
            named(s, thu, friday);
        named("Move the meeting from Friday last week to Monday", thu, monday);
        named("Move the meeting from last week on Friday to Monday", thu, monday);
        named("Was it Friday last week? Add gym on Friday and tomorrow", thu, friday + tomorrow);
        named("Friday 10:30", thu, friday);
        named("perjantaina 10.30", thu, friday);
        named("Monday in Berlin", thu, monday);
        // In the order said, each once, at most four.
        named("Saturday or tomorrow, tomorrow is better", thu, saturday + tomorrow);
        named("yesterday, tomorrow, Saturday, Monday, Tuesday, Wednesday", thu, yesterday + tomorrow + saturday + monday);
        // 29 February, both clock changes, and just before and after midnight.
        named("tomorrow", at(2028, 2, 28, 12), ", tomorrow is Tuesday 2028-02-29");
        named("yesterday", at(2028, 3, 1, 12), ", yesterday is Tuesday 2028-02-29");
        named("tomorrow", at(2027, 2, 28, 12), ", tomorrow is Monday 2027-03-01");
        for (int hour : new int[] {0, 23}) {
            named("tomorrow and yesterday", at(2027, 3, 27, hour), ", tomorrow is Sunday 2027-03-28, yesterday is Friday 2027-03-26");
            named("tomorrow and yesterday", at(2027, 3, 28, hour), ", tomorrow is Monday 2027-03-29, yesterday is Saturday 2027-03-27");
            named("tomorrow and yesterday", at(2027, 10, 31, hour), ", tomorrow is Monday 2027-11-01, yesterday is Saturday 2027-10-30");
            named("tomorrow and yesterday", at(2027, 11, 1, hour), ", tomorrow is Tuesday 2027-11-02, yesterday is Sunday 2027-10-31");
        }
        // 21:00 in Berlin is the next day in Auckland.
        String there = BridgesCore.toolHint("calendar_events", "tomorrow and Friday", thu, TimeZone.getTimeZone("Pacific/Auckland"));
        check(there.contains("today is Friday 2027-01-01, tomorrow is Saturday 2027-01-02, Friday is 2027-01-01, the Friday after is 2027-01-08. "), "the user's own zone: " + there);
        // Every day of two years and each weekday: ahead, on that weekday, within a week.
        String[] names = {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
        for (java.time.LocalDate d = java.time.LocalDate.of(2027, 1, 1); d.getYear() < 2029; d = d.plusDays(1)) {
            for (int w = 0; w < 7; w++) {
                java.time.LocalDate next = d.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.of(w == 0 ? 7 : w)));
                named(names[w], at(d.getYear(), d.getMonthValue(), d.getDayOfMonth(), 23), ", " + names[w] + " is " + next
                        + (next.equals(d) ? ", the " + names[w] + " after is " + next.plusDays(7) : ""));
            }
        }
    }

    // Outlook named, or Outlook alone connected (24 Dec 2026).
    private static void outlookTool() {
        for (String s : new String[] {"check my Outlook inbox", "show my Outlook calendar", "find my flight in Outlook", "search my Outlook mail for the invoice"})
            check(tool(s) == null && BridgesCore.gmailAsk(s) == null, "not Google's: " + s + " = " + tool(s) + ", " + BridgesCore.gmailAsk(s));
        check(eq(tool("add it to my Outlook calendar"), "add_event"), "an event goes to the phone's calendar");
        String[][] cases = {
            {"check my Outlook inbox", "outlook_search"}, {"find my flight in Outlook", "outlook_search"},
            {"search my Outlook mail for the invoice", "outlook_search"}, {"show my Outlook calendar", "outlook_calendar"},
            {"what's on my outlook calendar tomorrow", "outlook_calendar"}, {"show my meetings in Outlook", "outlook_calendar"},
            {"what is Outlook", null}, {"open Outlook settings", null}, {"don't use Outlook", null}, {"how do I add a signature in Outlook", null},
            {"write an email to my boss in Outlook", null}, {"search slack for the launch", null}, {"find a scenic drive", null},
            {"check the weather outlook for Berlin", null}, {"find the economic outlook for Germany", null}, {"show me the outlook for tech jobs", null},
            {"check the outlook for snow this weekend", null}, {"find the change in outlook for 2027", null},
            {"search Outlook for the invoice", "outlook_search"}, {"look in Outlook for the invoice", "outlook_search"},
            {"Outlook: any new mail?", "outlook_search"}, {"does Outlook have any new mail?", "outlook_search"},
            {"Any new mail? Outlook please.", "outlook_search"}, {"show Outlook's inbox", "outlook_search"}, {"look up my flight, Outlook", "outlook_search"},
            {"what's on my calendar tomorrow? Outlook", "outlook_calendar"},
            {"Any mail from Anna? Use Outlook", "outlook_search"}, {"Outlook, when is my next flight?", "outlook_search"},
            {"check outlook", "outlook_search"}, {"any new Outlook mail?", "outlook_search"}, {"check my work Outlook for the contract", "outlook_search"},
        };
        for (String[] c : cases) check(eq(BridgesCore.outlookTool(c[0], true, true), c[1]), c[0] + " = " + BridgesCore.outlookTool(c[0], true, true));
        for (String s : new String[] {"Outlook: any new mail?", "does Outlook have any new mail?", "Any new mail? Outlook please.", "show Outlook's inbox", "look up my flight, Outlook"}) {
            check(tool(s) == null && BridgesCore.gmailAsk(s) == null, "Outlook's, not Google's: " + s + " = " + tool(s) + ", " + BridgesCore.gmailAsk(s));
            check(eq(BridgesCore.serviceAsked(s), "Outlook"), "Outlook asked: " + s + " = " + BridgesCore.serviceAsked(s));
        }
        for (String s : new String[] {"any new mail about the economic outlook?", "Any new mail? Don't use Outlook.", "any mail about the outlook for 2027?", "any email from the bank? Outlook 2027 report", "find the mail: Outlook 2027", "search my email for the weather outlook"})
            check(eq(tool(s), "gmail_search"), "still Gmail: " + s + " = " + tool(s));
        check(eq(BridgesCore.outlookTool("any new email?", false, false), "outlook_search"), "mail, only Outlook");
        check(eq(BridgesCore.outlookTool("when is my next flight", false, false), "outlook_search"), "flight, only Outlook");
        check(eq(BridgesCore.outlookTool("what's on my calendar tomorrow", false, false), "outlook_calendar"), "calendar, only Outlook");
        check(BridgesCore.outlookTool("any new email?", true, false) == null, "mail with Gmail connected");
        check(BridgesCore.outlookTool("what's on my calendar tomorrow", false, true) == null, "calendar with Google's connected");
        check(BridgesCore.outlookTool("search gmail for the invoice", false, false) == null, "Gmail named");
        check(BridgesCore.outlookTool("what is on my Google calendar", false, false) == null, "Google Calendar named");
    }

    // AgentToolsCoreTests.testGmailAsk
    private static void gmailAsk() {
        // a tester's three on the Fold8, 21 Dec 2026, with Canvas on: each is a service turn (tools, words).
        check(BridgesCore.gmailAsk("search gmail for my flight") != null, "fold: gmail");
        check(eq(tool("add my flight to my calendar"), "add_event"), "fold: calendar = " + tool("add my flight to my calendar"));
        check(eq(tool("send a message on slack to #team saying hello"), "slack_send"), "fold: slack = " + tool("send a message on slack to #team saying hello"));
        String[][] cases = {
            {"search gmail for my next flight", "flight"},
            {"Search Gmail for my next flight.", "flight"},
            {"search for flight in gmail", "flight"},
            {"please check my inbox for the invoice from the bank", "invoice bank"},
            {"find my next flight in my email", "flight"},
            {"look in my mail for hotel booking", "hotel booking"},
            // Without naming Gmail: something of the user's own to look up.
            {"search for my next flight", "flight"},
            {"Search for my next flight.", "flight"},
            {"find my next flight", "flight"},
            {"when is my next flight?", "flight"},
            {"what's my next flight", "flight"},
            {"look up my hotel booking", "hotel booking"},
            {"what is my next flight today", "flight"},
            {"search gmail for my next flight today", "flight"},
        };
        for (String[] c : cases) check(eq(BridgesCore.gmailAsk(c[0]), c[1]), "gmailAsk(" + c[0] + ") = " + BridgesCore.gmailAsk(c[0]));
        // Only the user's own things that come by email, and never against their word (a reviewer's cases, 20 Dec 2026).
        String[] none = {"check my calendar", "find my phone", "search the web for my name", "search for flights to Rome",
            "what is my name", "when is my next meeting on the calendar", "find my notes about the trip",
            "Check my flight without using Gmail", "Check my battery", "Check my code for errors",
            "When is my next alarm?", "don't search my email for the invoice", "find my keys",
            "check my flight but do not use gmail",
            "message my team on slack about it", "put it on my calendar", "can i code without internet?",
            "write an email to my boss", "search the web for flights", "search gmail", "what is gmail",
            "search gmail for my next"};
        for (String s : none) check(BridgesCore.gmailAsk(s) == null, "gmailAsk(" + s + ") = " + BridgesCore.gmailAsk(s));
    }

    // VoiceConfirmTests.testYesNoOther
    private static void voiceYesNoOther() {
        for (String s : new String[] {"send", "Send.", "Send it!", "store the event", "Store the event, please", "save it", "yes",
                "Yes send it", "add it", "OK", "post it now"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.YES, "yes: " + s);
        }
        for (String s : new String[] {"cancel", "No.", "don’t send it", "never mind", "do not send", "stop", "no thanks"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.NO, "no: " + s);
        }
        // A sentence that only contains the word is a new request; so is the tail of the app's own question.
        for (String s : new String[] {"send it to design instead", "change the time to three", "", "shall I", "should it go",
                "keep it", "go", "can I code without internet", "the message is ready"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.OTHER, "other: " + s);
        }
    }

    // VoiceConfirmTests.testOwnWords
    private static void voiceOwnWords() {
        for (String s : new String[] {"Add to calendar", "add to calendar.", "Add it to my calendar", "add to my calendar please",
                "save to calendar", "Yes, add it", "yes add to calendar", "put it on my calendar", "store the event",
                "send to slack", "Send it to the team", "send to team", "send the message", "send message to the team",
                "ok send it", "Send it.", "post it to slack", "add the flight to my calendar", "yes please"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.YES, "own yes: " + s);
        }
        for (String s : new String[] {"cancel the event", "don't add it", "no, cancel", "do not send the message", "stop"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.NO, "own no: " + s);
        }
        // A new request, or the app's own question caught by the microphone, is neither.
        for (String s : new String[] {"send a message to Anna on slack", "add milk to my list", "what is on my calendar", "Shall I?",
                "search for my next flight", "message my team on slack about it", "add", "send it tomorrow instead",
                "can i code without internet", "the event is ready shall I", "send that tomorrow", "send the invoice",
                "add my appointment", "send it later", "add that to my list", "send this to Anna"}) {
            if (s.equals("add")) continue;
            check(BridgesCore.reading(s) == BridgesCore.Answer.OTHER, "own other: " + s);
        }
        // A yes that names an action must name the card's own.
        Object[][] buttons = {
            {"send it", "Send", BridgesCore.Answer.YES},
            {"send to slack", "Send", BridgesCore.Answer.YES},
            {"add to calendar", "Add", BridgesCore.Answer.YES},
            {"save it", "Add", BridgesCore.Answer.YES},
            {"send it", "Add", BridgesCore.Answer.OTHER},
            {"add it", "Send", BridgesCore.Answer.OTHER},
            {"save it", "Send", BridgesCore.Answer.OTHER},
            // What the recognizer makes of "save" and "send" confirms only the card it fits.
            {"Safe it.", "Add", BridgesCore.Answer.YES},
            {"Edit.", "Add", BridgesCore.Answer.YES},
            {"edit it", "Add to Calendar", BridgesCore.Answer.YES},
            {"edit", "Send", BridgesCore.Answer.OTHER},
            {"and it", "Send", BridgesCore.Answer.OTHER},
            {"at it", "Send", BridgesCore.Answer.OTHER},
            {"send 2", "Send", BridgesCore.Answer.OTHER},
            {"Sent", "Send", BridgesCore.Answer.YES},
            {"sent it", "Add", BridgesCore.Answer.OTHER},
            {"safe it", "Send", BridgesCore.Answer.OTHER},
            {"send the message", "Add", BridgesCore.Answer.OTHER},
            {"add to calendar", "Send", BridgesCore.Answer.OTHER},
            {"yes", "Send", BridgesCore.Answer.YES},
            {"ok", "Start", BridgesCore.Answer.YES},
            {"don't send it", "Add", BridgesCore.Answer.NO},
            {"cancel", "Send", BridgesCore.Answer.NO},
        };
        for (Object[] b : buttons) {
            BridgesCore.Answer got = BridgesCore.reading((String) b[0], (String) b[1]);
            check(got == b[2], "reading(" + b[0] + ", " + b[1] + ") = " + got);
        }
        check(BridgesCore.shape("Send it to Anna").equals("4 words, a send word true, a save word false, a yes word false"),
            "shape " + BridgesCore.shape("Send it to Anna"));
    }

    // LoopGuardTests.testFindsRepeats
    private static void loopFindsRepeats() {
        String flight = "Your next flight is on Tuesday at 14:30. ";
        for (int step : STEPS) {
            // Stopped soon, and one copy stays, however the text comes in.
            looped("Here is what I found. ", flight, 700, step);
            looped("", "- Flight LF402 to Helsinki\n", 700, step);
            looped("Flights:\n", "- Flight LF402 to Helsinki\n- Flight LF403 to Berlin\n- Flight LF404 to Oslo\n", 1100, step);
            looped("Well. ", "The model runs on this phone, so nothing of what you write leaves it, and it works without internet, on a "
                    + "plane or in the woods, as long as the battery lasts and the phone does not get too warm to go on with it. ", 1150, step);
            looped("ok ", "ha ", 200, step);
            looped("Zeros: ", "0, ", 200, step);
            looped("| Day | Plan |\n", "|---", 400, step);
            looped("| Habit |", " \u2610 |", 300, step);
        }
    }

    // LoopGuardTests.testLeavesNormalTextAlone
    private static void loopLeavesNormalTextAlone() {
        for (String s : new String[] {"", "Yes.", "Yes, you can code without internet. The model runs on this phone, so nothing leaves it.",
                "1. Open Settings.\n2. Tap Voice.\n3. Choose a voice.\n4. Close Settings.",
                "No, no, no. That is not right.", "----------------------------------------------",
                "The cat sat on the mat. The cat sat on the mat.",
                repeat("word ", 3) + "and then something else entirely happens here.",
                // Repeats the user asked for, tables and text boards (review, 25 Dec 2026).
                repeat("I will not talk in class.\n", 10), repeat("I will not talk in class.\n", 20), repeat("I love you. ", 20),
                repeat("I must not copy the homework of my neighbour in the break.\n", 10), "Ha" + repeat("ha", 25) + "!",
                "8 r n b q k b n r\n7 p p p p p p p p\n6 . . . . . . . .\n5 . . . . . . . .\n4 . . . . . . . .\n3 . . . . . . . .\n"
                        + "2 P P P P P P P P\n1 R N B Q K B N R\n",
                repeat(repeat(". ", 19) + "\n", 19), repeat("[ ][ ][ ][ ][ ][ ][ ][ ][ ][ ]\n", 20), repeat("\u2B1C", 10) + "\n" + repeat("\u2B1C\uD83D\uDFE6", 5),
                week("---|"), week(" --- |"), week("------|"), week(":---:|"), week("------------|"),
                // A habit table with a box for each day of the month (second review, 25 Dec 2026).
                month(" \u2610 |"), month(" [ ] |"), month(" x |"), month(" 0 |"),
                "| Day | Done |\n|---|---|\n" + repeat("|     |     |\n", 30), "The list: " + repeat("0, ", 30) + "0."}) {
            for (int step : STEPS) check(stopAt(s, step) < 0, "no loop: " + s + " cut at " + stopAt(s, step));
            check(BridgesCore.trimmed(s).equals(s), "unchanged: " + s);
        }
    }

    // LoopGuardTests.testLeavesOpenCodeAlone
    private static void loopLeavesOpenCodeAlone() {
        String page = "Here is your game.\n```html\n<!DOCTYPE html><html><body><div id=\"b\">\n"
                + repeat("<div class=\"c\"></div>\n", 90) + "</div><script>play()</script></body></html>\n```\n";
        String zeros = "Use a grid:\n```python\ngrid = [\n" + repeat("    [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],\n", 40) + "]\n```";
        String layers = "```python\n" + repeat("            nn.Linear(64, 64),\n", 40) + "```";
        for (String s : new String[] {page, zeros, layers}) {
            for (int step : STEPS) check(stopAt(s, step) < 0, "open code cut at " + stopAt(s, step));
            check(BridgesCore.trimmed(s).equals(s), "code unchanged");
        }
        // Words that loop after the code are still a loop, also when the page's fence was not closed.
        String loop = repeat("Tap a cell to play. ", 30);
        check(BridgesCore.repeatStart(page + loop) >= 0, "a loop after the page");
        check(BridgesCore.repeatStart(page.replace("\n```\n", "\n") + loop) >= 0, "a loop after a page without its fence");
        check(BridgesCore.repeatStart("Here: ```html\n<html></html>\n```\n" + loop) >= 0, "a fence at the end of a line");
        // A mark named in a sentence opens nothing.
        check(BridgesCore.repeatStart("Start a line with ``` and end it the same way.\n" + loop) >= 0, "a mark in a sentence");
        check(BridgesCore.repeatStart("Write ```x```\n" + loop) >= 0, "a mark that closes");
    }

    // The voice waits while lines repeat, and reads on when they were no loop.
    private static void voiceWaitsForRepeats() {
        String line = "Your next flight is on Tuesday at 14:30. ";
        check(!BridgesCore.repeating("Here. " + repeat(line, 2)), "twice is read");
        check(BridgesCore.repeating("Here. " + repeat(line, 3)), "three times waits");
        check(!BridgesCore.repeating("Here. " + repeat(line, 3) + "Have a good trip."), "read on");
        check(!BridgesCore.repeating("") && !BridgesCore.repeating("--------------------------------------"), "no words");
    }

    /** How the text comes in: so many characters at a time; 0: pieces like the model's tokens. */
    private static final int[] STEPS = {1, 3, 7, 40, 0};

    /** Where the answer is stopped while it grows, or -1. */
    private static int stopAt(String text, int step) { return stopAt(text, step, null); }

    private static int stopAt(String text, int step, List<String> asked) {
        int[] all = text.codePoints().toArray();
        java.util.Random random = new java.util.Random(7);
        for (int n = 0; n < all.length; ) {
            n = Math.min(all.length, n + (step > 0 ? step : 1 + random.nextInt(6)));
            if (BridgesCore.repeatStart(new String(all, 0, n), asked) >= 0) return n;
        }
        return -1;
    }

    private static void looped(String before, String block, int soon, int step) {
        String text = before + repeat(block, 2000 / block.length() + 2);
        int at = stopAt(text, step);
        check(at > 0 && at <= before.length() + soon, "stopped at " + at + ": " + block);
        String kept = BridgesCore.trimmed(text.substring(0, text.offsetByCodePoints(0, at)));
        check(kept.equals((before + block).trim()) || block.length() < 12 && kept.length() <= before.length() + 2 * block.length(), "kept: " + kept);
    }

    /** A week plan of eight columns with this line under its header. */
    private static String week(String cell) {
        return "| Time | Mon | Tue | Wed | Thu | Fri | Sat | Sun |\n|" + repeat(cell, 8) + "\n" + repeat("| 9:00 | | | | | | | |\n", 9);
    }

    /** A habit table of 31 days with this cell for each day. */
    private static String month(String cell) {
        return "| Habit |" + repeat(cell, 31) + "\n|" + repeat("---|", 32) + "\n| Read |" + repeat(cell, 31) + "\n";
    }

    // a review of ac9ca5c, 21 Dec 2026: a service request is one whether or not it is connected here.
    private static void serviceAsked() {
        check("Gmail".equals(BridgesCore.serviceAsked("search for my flight")), "flight search is Gmail");
        check("Gmail".equals(BridgesCore.serviceAsked("search my gmail for my flight")), "gmail named");
        check("Calendar".equals(BridgesCore.serviceAsked("put it on my calendar")), "calendar add");
        check("Slack".equals(BridgesCore.serviceAsked("search Slack for the launch")), "slack");
        check("Google Drive".equals(BridgesCore.serviceAsked("find the budget in my drive")), "drive");
        check("Outlook".equals(BridgesCore.serviceAsked("check my Outlook inbox")), "outlook");
        check(BridgesCore.serviceAsked("next slide on the pendant") == null, "no pendant in this edition");
        check(BridgesCore.serviceAsked("make a page about cats") == null, "a page is no service");
        check(BridgesCore.serviceAsked("don't use Outlook") == null, "outlook refused");
        check(BridgesCore.serviceAsked("how do I add an event to my calendar?") == null, "a how-to question");
        check(!BridgesCore.asksForPage("what terminal is it?"), "follow-up is no page");
        check(!BridgesCore.asksForPage("and when does it land"), "follow-up 2 is no page");
        check(!BridgesCore.asksForPage("What is the landing time?"), "landing time is no page (clara)");
        check(!BridgesCore.asksForPage("which gate does it leave from"), "gate is no page");
        check(!BridgesCore.asksForPage("What time are we landing?"), "landing is no page (clara)");
        check(BridgesCore.isPageNote("(I showed a web page here.)"), "the page note");
        check(BridgesCore.isPage("<!DOCTYPE html><html><body>hi</body></html>"), "an HTML page");
        check(BridgesCore.isPage("Here:\n```html\n<div>hi</div>\n```"), "an html fence");
        check(!BridgesCore.isPage("```python\ndef f():\n    return 1\n```"), "python is no page (clara)");
        check(!BridgesCore.isPage("Use the <b> tag for bold."), "a tag named in words is no page");
        check(BridgesCore.isPageNote("(I opened a web page.)"), "a copy of the note");
        check(BridgesCore.isPageNote("web page)"), "the Fold8 answer");
        check(!BridgesCore.isPageNote("Your flight LF718 lands at 14:30."), "a real answer is no note");
        check(!BridgesCore.isPageNote("I can make a web page about Norway's fjords, its history and the northern lights if you want, or answer here."), "a long answer is no note");
        check(BridgesCore.asksForPage("make it a web page"), "web page asked");
        check(BridgesCore.asksForPage("make a page about my trip"), "page asked");
        check(BridgesCore.asksForPage("now build a dashboard of it"), "dashboard asked");
        check(BridgesCore.asksForPage("Create a flight tracker"), "make/create asked");
        String h = BridgesCore.notConnectedHint("Gmail", "Gmail is in the Google Play version of LocalFrontier");
        check(h.startsWith("\n\n[App: Gmail is not connected") && h.contains("Google Play version") && h.endsWith("not a web page.]"), "hint: " + h);
    }

    // a tester's Fold8, 21 Dec 2026: "(I showed a web page here.)" in place of each page was copied back as the answer.
    private static void withoutPages() {
        try {
            String rules = " [Answer with one HTML page.]";
            org.json.JSONArray chat = new org.json.JSONArray()
                .put(new org.json.JSONObject().put("role", "system").put("content", "page rules"))
                .put(new org.json.JSONObject().put("role", "user").put("content", "make a page about cats" + rules))
                .put(new org.json.JSONObject().put("role", "assistant").put("content", "<html><body>cats</body></html>"))
                .put(new org.json.JSONObject().put("role", "user").put("content", "that's nice" + rules))
                .put(new org.json.JSONObject().put("role", "assistant").put("content", "Thanks!"))
                .put(new org.json.JSONObject().put("role", "user").put("content", "search for my flight"));
            org.json.JSONArray out = new org.json.JSONArray().put(new org.json.JSONObject().put("role", "system").put("content", "tools"));
            org.json.JSONArray got = BridgesCore.withoutPages(chat, out, rules, t -> t.contains("<html"));
            check(got.length() == 4, "page and its request left out: " + got);
            check("tools".equals(got.getJSONObject(0).optString("content")), "new system first");
            check("that's nice".equals(got.getJSONObject(1).optString("content")), "page rules taken off a request");
            check("Thanks!".equals(got.getJSONObject(2).optString("content")), "a words reply kept");
            check("search for my flight".equals(got.getJSONObject(3).optString("content")), "the request asked now kept");
            check(!got.toString().contains("web page here"), "no page note to copy");
            check(chat.getJSONObject(3).optString("content").endsWith(rules), "the saved chat is unchanged");
        } catch (org.json.JSONException e) {
            check(false, "withoutPages json: " + e);
        }
    }
}
