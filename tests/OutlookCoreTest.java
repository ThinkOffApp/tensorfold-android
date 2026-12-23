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

        OutlookCore.Summary s = new OutlookCore.Summary("AAMk1", "Alice <a@b.com>", "Q4 Plan", "2026-12-19 14:30", "Looks good");
        String searchText = OutlookCore.formatSearch("Q4", Collections.singletonList(s));
        check(searchText.contains("id=AAMk1") && searchText.contains("Q4 Plan"), "formats search");

        OutlookCore.CalendarEvent ev = new OutlookCore.CalendarEvent("Design Review", "2026-12-20 10:00", "2026-12-20 11:00", "Room 4B", "Carol", false);
        String calText = OutlookCore.formatCalendar(7, Arrays.asList(ev));
        check(calText.contains("Design Review") && calText.contains("Room 4B"), "formats calendar");

        System.out.println("OutlookCoreTest: " + checks + " checks passed");
    }
}
