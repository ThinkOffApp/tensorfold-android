package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** The accounts a build offers. Arguments: edition, then true or false for Google, Slack and Outlook, as in its BuildConfig (scripts/test-accounts.sh). */
public final class AccountsTest {
    private static int checks;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("FAIL: " + what);
    }
    private static boolean names(String text) {
        return text.toLowerCase(Locale.ROOT).matches("(?s).*\\b(?:gmail|google|slack|outlook|microsoft|bridges?|accounts?)\\b.*");
    }

    public static void main(String[] a) {
        boolean play = a[0].equals("play"), google = Boolean.parseBoolean(a[1]), slack = Boolean.parseBoolean(a[2]), outlook = Boolean.parseBoolean(a[3]);
        String now = String.join(" ", a) + ": ";
        check(Accounts.GOOGLE == google && Accounts.SLACK == slack && Accounts.OUTLOOK == outlook, now + "the build's own values");
        boolean any = play && (google || slack) || outlook;
        check(Accounts.ANY == any, now + "any account");
        check(Accounts.PAGE.equals(any ? "Accounts and web" : "Web search"), now + "the page's name");

        List<String> tools = Arrays.asList("gmail_search", "gmail_read", "calendar_events", "calendar_read", "drive_search", "drive_read",
                "outlook_search", "outlook_read", "outlook_calendar", "slack_search", "slack_read", "slack_send");
        for (String tool : tools) {
            boolean here = tool.startsWith("slack") ? slack : tool.startsWith("outlook") ? outlook : google;
            check(Accounts.service(tool) != null, tool + " belongs to a service");
            check((Accounts.refusal(tool) == null) == here, now + tool + " is refused only when its service was left out");
            check((Accounts.hint(Accounts.service(tool)) == null) == here, now + tool + ": the model is told only then");
        }
        // The phone's own tools work in every build, the calendar app's event among them.
        for (String tool : new String[] {"set_timer", "set_alarm", "add_event", "send_message", "save_note", "search_notes", "web_search", "market_quote", "call_contact", "where_am_i"})
            check(Accounts.service(tool) == null && Accounts.refusal(tool) == null, tool + " is no account's");

        // Asking for one that was left out: the model says so and does not send the user to Settings or to Premium.
        for (String[] ask : new String[][] {{"What's on my calendar tomorrow?", "Calendar"}, {"Search my email for the hotel", "Gmail"},
                {"Find the lease on Google Drive", "Google Drive"}, {"Search Slack for the launch date", "Slack"}, {"Check my Outlook inbox", "Outlook"}}) {
            check(ask[1].equals(BridgesCore.serviceAsked(ask[0])), ask[0]);
            String hint = Accounts.hint(ask[1]);
            check(hint == null || hint.contains("this version of the app cannot") && !hint.contains("Settings") && !hint.contains("Premium"), now + "no offer in the hint: " + ask[1]);
        }
        check(Accounts.hint(null) == null && Accounts.cannot("Notes") == null, "other requests go on as before");
        // Nothing is connected, so an event still gets the phone's own tool.
        check("add_event".equals(BridgesCore.serviceTool("Add dinner with Tom on Friday at 19 to my calendar", false, false, false, false)), "an event needs no account");

        for (boolean builtIn : new boolean[] {true, false}) {
            String line = Accounts.pageLine(play && google, play && slack, builtIn), row = PremiumText.row(google, slack, outlook), intro = PremiumText.intro(any);
            StringBuilder all = new StringBuilder(Accounts.PAGE + "\n" + line + "\n" + row + "\n" + intro);
            for (String[] f : PremiumText.features(google, slack, outlook, true)) all.append('\n').append(f[0]).append('\n').append(f[1]);
            for (BridgeDay.State s : BridgeDay.State.values()) all.append('\n').append(BridgeDay.line(s, 5, false, any)).append('\n').append(BridgeDay.line(s, 5, true, any));
            if (!google && !slack && !outlook) check(!names(all.toString()), now + "a text still names an account:\n" + all);
            String lower = all.toString().toLowerCase(Locale.ROOT);
            check(lower.contains("gmail") == google && lower.contains("slack") == slack && lower.contains("outlook") == outlook, now + "the texts name what the build offers");
        }
        if (google && slack && outlook) check(Accounts.pageLine(play, play, true).equals(play ? "Google, Outlook, Slack, web search" : "Outlook, web search"), now + "all on: the line as before");
        System.out.println("AccountsTest " + now + checks + " checks passed");
    }
}
