package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.Collections;

public final class OutlookCoreTest {
    private static int checks;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
        checks++;
    }

    public static void main(String[] args) {
        // 1. Auth URL uses PKCE + read-only scopes only
        String url = OutlookCore.buildAuthUrl("12345678-abcd-ef01-2345-6789abcdef01", "st123", "ch456");
        check(url != null, "auth url built");
        check(url.contains("code_challenge_method=S256"), "pkce S256");
        check(url.contains("code_challenge=ch456"), "pkce challenge");
        check(url.contains("state=st123"), "state present");
        check(url.contains("Mail.Read") && url.contains("Calendars.Read"), "read-only scopes");
        check(!url.contains("Mail.Send") && !url.contains("ReadWrite"), "no write scopes");
        check(OutlookCore.buildAuthUrl("short", "s", "c") == null, "rejects short client id");

        // 2. Callback query parsing
        OutlookCore.CallbackResult ok = OutlookCore.parseCallbackQuery("code=abc999&state=st123", "st123");
        check(ok.ok() && "abc999".equals(ok.code), "valid callback");
        OutlookCore.CallbackResult badState = OutlookCore.parseCallbackQuery("code=abc999&state=wrong", "st123");
        check(!badState.ok() && badState.error.contains("state"), "rejects state mismatch");
        OutlookCore.CallbackResult denied = OutlookCore.parseCallbackQuery("error=access_denied&state=st123", "st123");
        check(!denied.ok() && denied.error.contains("cancelled"), "handles cancel");

        // 3. Tool names & arguments
        check(OutlookCore.handles("outlook_search"), "handles outlook_search");
        check(OutlookCore.handles("outlook_read"), "handles outlook_read");
        check(OutlookCore.handles("outlook_calendar"), "handles outlook_calendar");
        check(!OutlookCore.handles("gmail_search"), "does not handle gmail");
        check(OutlookCore.calendarDays(null) == 7, "default calendar days 7");
        check(OutlookCore.calendarDays("99") == 30, "clamps calendar days max 30");
        check(OutlookCore.calendarDays("-5") == 1, "clamps calendar days min 1");

        // 4. HTML stripping & formatting
        String stripped = OutlookCore.stripHtml("<html><script>evil()</script><body><p>Hello &amp; welcome!</p></body></html>");
        check(stripped.contains("Hello & welcome!") && !stripped.contains("evil()"), "strips html & scripts");
        String letters = OutlookCore.stripHtml("<p>3. M&auml;rz,&nbsp;G&uuml;ltig &#8364; &quot;ok&quot; it&#39;s &lt;b&gt;</p>");
        check("3. M\u00e4rz, G\u00fcltig \u20ac \"ok\" it's <b>".equals(letters.trim()), "letters and signs by name: " + letters);

        OutlookCore.Summary s = new OutlookCore.Summary("AAMk1", "Alice <a@b.com>", "Q4 Plan", "2026-12-19 14:30", "Looks good");
        String searchText = OutlookCore.formatSearch("Q4", Collections.singletonList(s));
        check(searchText.contains("id=AAMk1") && searchText.contains("Q4 Plan"), "formats search");

        OutlookCore.CalendarEvent ev = new OutlookCore.CalendarEvent("Design Review", "2026-12-20 10:00", "2026-12-20 11:00", "Room 4B", "Carol", false);
        String calText = OutlookCore.formatCalendar(7, Arrays.asList(ev));
        String days = OutlookCore.formatCalendar(7, Arrays.asList(
                new OutlookCore.CalendarEvent("Holiday", "2026-12-22 00:00", "2027-01-02 00:00", "", "", true),
                new OutlookCore.CalendarEvent("Birthday", "2026-12-26 00:00", "2026-12-27 00:00", "", "", true),
                new OutlookCore.CalendarEvent("No end", "2026-12-28 00:00", "", "", "", true)));
        check(days.contains("2026-12-22 to 2027-01-01 (all day) | Holiday") && days.contains(". 2026-12-26 (all day) | Birthday")
                && days.contains(". 2026-12-28 (all day) | No end"), "all-day events name their last day: " + days);
        check(calText.contains("Design Review") && calText.contains("Room 4B"), "formats calendar");

        // 5. Microsoft's UTC times in the phone's time zone, summer and winter
        java.util.TimeZone berlin = java.util.TimeZone.getTimeZone("Europe/Berlin"), helsinki = java.util.TimeZone.getTimeZone("Europe/Helsinki");
        check("2026-12-25 10:00".equals(OutlookCore.localTime("2026-12-25T09:00:00.0000000", berlin)), "Berlin winter");
        check("2026-07-01 10:00".equals(OutlookCore.localTime("2026-07-01T08:00:00.0000000", berlin)), "Berlin summer");
        check("2026-12-25 10:00".equals(OutlookCore.localTime("2026-12-25T08:00:00Z", helsinki)), "Helsinki mail");
        check("2026-12-26 01:30".equals(OutlookCore.localTime("2026-12-25T23:30:00Z", helsinki)), "over midnight");
        check("".equals(OutlookCore.localTime("", berlin)) && "2026-12-25 09:00".equals(OutlookCore.localTime("2026-12-25T09:00", berlin)), "short times as they are");
        check(!calText.contains("UTC;") && calText.contains(java.util.TimeZone.getDefault().getID()), "the list names the phone's time zone: " + calText);

        System.out.println("OutlookCoreTest: " + checks + " checks passed");
    }
}
