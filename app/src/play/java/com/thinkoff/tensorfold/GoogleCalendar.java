package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Context;

/**
 * Play builds. Google Calendar, read-only (calendar.readonly), on the one Google connection shared with Gmail and
 * Google Drive (GoogleAccess). Works once the Calendar API is on in the app's Google Cloud project and the scope is
 * on its consent screen.
 */
final class GoogleCalendar {
    private GoogleCalendar() {}

    static final boolean OFFERED = Accounts.GOOGLE;

    static boolean connected(Context c) {
        return OFFERED && GoogleAccess.connected(c, CalendarCore.SCOPE);
    }

    static String email(Context c) {
        return GoogleAccess.email(c);
    }

    static void connect(Activity a, java.util.function.Consumer<String> done) {
        GoogleAccess.connect(a, CalendarCore.SCOPE, CalendarCore.TITLE, CalendarApi::email, done);
    }

    static String token(Context c, boolean fresh) throws GoogleHttp.Failure {
        return GoogleAccess.token(c, CalendarCore.SCOPE, fresh);
    }

    /** Ends the whole Google connection: Google cannot take back one scope alone. */
    static void disconnect(Context c, Runnable done) {
        GoogleAccess.disconnect(c, done);
    }
}
