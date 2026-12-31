package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

/**
 * Play builds. Gmail, read-only, on the one Google connection it shares with Google Calendar and Google Drive
 * (GoogleAccess: Google Play services' own sign-in, AuthorizationClient). The app keeps no Google password, no
 * refresh token and no client id or secret; it only remembers that Gmail is connected and which address. Works once
 * the app's OAuth client (package name + signing SHA-1) and the gmail.readonly scope are set up in Google Cloud.
 */
final class Gmail {
    private Gmail() {}

    static final boolean OFFERED = Accounts.GOOGLE;
    static final int REQUEST = GoogleAccess.REQUEST;

    static boolean connected(Context c) {
        return OFFERED && GoogleAccess.connected(c, GmailCore.SCOPE);
    }

    /** A Google connection from an earlier version is still saved, and this build does not offer Google: only to end it. */
    static boolean kept(Context c) {
        return !OFFERED && GoogleAccess.count(c) > 0;
    }

    static String email(Context c) {
        return GoogleAccess.email(c);
    }

    /** Asks Google (its own screen) for read-only Gmail access. done gets null when connected, else why not. */
    static void connect(Activity a, java.util.function.Consumer<String> done) {
        GoogleAccess.connect(a, GmailCore.SCOPE, "Gmail", GmailMail::profileEmail, done);
    }

    /** One Google screen for every one of Gmail, Google Calendar and Google Drive not connected yet. */
    static void connectAll(Activity a, java.util.function.Consumer<String> done) {
        GoogleAccess.connectAll(a, done);
    }

    /** Google's sign-in screen came back (ChatActivity.onActivityResult), for any of the three. True when it was ours. */
    static boolean onActivityResult(Activity a, int request, int result, Intent data) {
        return GoogleAccess.onActivityResult(a, request, result, data);
    }

    /** A current access token, or null if Google needs the user again (then: reconnect in Settings). Blocking. */
    static String token(Context c, boolean fresh) throws GoogleHttp.Failure {
        return GoogleAccess.token(c, GmailCore.SCOPE, fresh);
    }

    /** Ends the access at Google and forgets the connection: Gmail, Calendar and Drive together. done on the main thread. */
    static void disconnect(Context c, Runnable done) {
        GoogleAccess.disconnect(c, done);
    }
}
