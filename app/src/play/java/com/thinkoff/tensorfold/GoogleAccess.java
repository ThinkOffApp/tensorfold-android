package com.thinkoff.tensorfold;

import android.accounts.Account;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.android.gms.auth.GoogleAuthUtil;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.CommonStatusCodes;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Play builds. The one Google connection behind Gmail, Google Calendar and Google Drive (all read-only), through
 * Google Play services' own sign-in (AuthorizationClient): Google shows the account and the permission, and hands
 * the app a short-lived access token. Connecting one asks Google only for its scope, on the account already
 * connected; Google keeps the scopes given before (incremental: the token covers them all). The app keeps no Google
 * password, no refresh token and no client id or secret: only which of the three is connected and which address.
 * Google cannot take back one scope alone (and this AuthorizationClient has no revoke for one), so Disconnect
 * revokes the access and ends all three; Settings says so.
 */
final class GoogleAccess {
    private GoogleAccess() {}

    static final int REQUEST = 4712;
    private static final String TAG = "TensorFold";
    private static final Handler main = new Handler(Looper.getMainLooper());
    static final String[] SCOPES = {GmailCore.SCOPE, CalendarCore.SCOPE, DriveCore.SCOPE};

    /** Reads the account's address with the scope just granted (each API has its own way to say it). */
    interface Check {
        String email(String token) throws Exception;
    }

    private static Consumer<String> waiting;
    private static List<String> waitingScopes;
    private static String waitingTitle;
    private static Check waitingCheck;
    /** The last token handed out per scope, so a refused one can be cleared from Play services' cache. */
    private static final java.util.Map<String, String> last = new java.util.concurrent.ConcurrentHashMap<>();

    /** Gmail's preferences, kept: Gmail was connected here before Calendar and Drive existed. */
    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("gmail", Context.MODE_PRIVATE);
    }

    private static String key(String scope) {
        return GmailCore.SCOPE.equals(scope) ? "on" : "on:" + scope;
    }

    static boolean connected(Context c, String scope) {
        return prefs(c).getBoolean(key(scope), false);
    }

    /** How many of Gmail, Calendar and Drive are connected (Disconnect ends them all). */
    static int count(Context c) {
        int n = 0;
        for (String s : SCOPES) if (connected(c, s)) n++;
        return n;
    }

    static String email(Context c) {
        return prefs(c).getString("email", "");
    }

    /** One scope; with account, the one already connected, so the new scope lands on the same Google account. */
    private static AuthorizationRequest request(String scope, String account) {
        return request(Collections.singletonList(scope), account);
    }

    /** Several scopes in one Google screen (Connect all); Google's screen lets the user untick any of them. */
    private static AuthorizationRequest request(List<String> scopes, String account) {
        List<Scope> asked = new java.util.ArrayList<>();
        for (String scope : scopes) asked.add(new Scope(scope));
        AuthorizationRequest.Builder b = AuthorizationRequest.builder().setRequestedScopes(asked);
        if (account != null && account.contains("@")) b.setAccount(new Account(account, "com.google"));
        return b.build();
    }

    /** Asks Google (its own screen) for one read-only scope. done gets null when connected, else why not. */
    static void connect(Activity a, String scope, String title, Check check, Consumer<String> done) {
        String account = count(a) > 0 ? email(a) : null;
        authorize(a, Collections.singletonList(scope), title, check, done, account, true);
    }

    private static String title(String scope) {
        return GmailCore.SCOPE.equals(scope) ? "Gmail" : CalendarCore.SCOPE.equals(scope) ? CalendarCore.TITLE : DriveCore.TITLE;
    }

    private static Check check(String scope) {
        return GmailCore.SCOPE.equals(scope) ? GmailMail::profileEmail : CalendarCore.SCOPE.equals(scope) ? CalendarApi::email : DriveApi::email;
    }

    /**
     * One Google screen for every one of Gmail, Google Calendar and Google Drive that is not connected yet. done gets
     * null when all of them connected, else why not, or which ones Google's screen left unticked.
     */
    static void connectAll(Activity a, Consumer<String> done) {
        List<String> missing = new java.util.ArrayList<>();
        for (String s : SCOPES) if (!connected(a, s)) missing.add(s);
        if (missing.isEmpty()) {
            done.accept(null);
            return;
        }
        String account = count(a) > 0 ? email(a) : null;
        authorize(a, missing, GoogleText.names(titles(missing)), null, done, account, true);
    }

    private static List<String> titles(List<String> scopes) {
        List<String> out = new java.util.ArrayList<>();
        for (String s : scopes) out.add(title(s));
        return out;
    }

    private static void authorize(Activity a, List<String> scopes, String title, Check check, Consumer<String> done, String account, boolean first) {
        Identity.getAuthorizationClient(a).authorize(request(scopes, account))
                .addOnSuccessListener(r -> {
                    if (r.hasResolution() && r.getPendingIntent() != null) {
                        waiting = done;
                        waitingScopes = scopes;
                        waitingTitle = title;
                        waitingCheck = check;
                        try {
                            a.startIntentSenderForResult(r.getPendingIntent().getIntentSender(), REQUEST, null, 0, 0, 0);
                        } catch (Exception e) {
                            waiting = null;
                            done.accept("Google sign-in could not open (" + e.getClass().getSimpleName() + ").");
                        }
                    } else {
                        finish(a, r, scopes, title, check, done);
                    }
                })
                .addOnFailureListener(e -> {
                    Log.i(TAG, "google: sign-in failed: " + e.getClass().getSimpleName());
                    // The saved address may not be an account on this phone (an alias): then Google lets the user pick.
                    if (first && account != null) {
                        authorize(a, scopes, title, check, done, null, false);
                        return;
                    }
                    done.accept("Google sign-in failed. If it says the app is not set up, " + title + " is not ready in this version yet.");
                });
    }

    /** Google's sign-in screen came back (ChatActivity.onActivityResult). True when it was ours. */
    static boolean onActivityResult(Activity a, int request, int result, Intent data) {
        if (request != REQUEST) return false;
        Consumer<String> done = waiting;
        List<String> scopes = waitingScopes;
        String title = waitingTitle;
        Check check = waitingCheck;
        waiting = null;
        waitingCheck = null;
        if (done == null || scopes == null) return true;
        if (result != Activity.RESULT_OK || data == null) {
            done.accept(title + " sign-in was cancelled.");
            return true;
        }
        try {
            finish(a, Identity.getAuthorizationClient(a).getAuthorizationResultFromIntent(data), scopes, title, check, done);
        } catch (Exception e) {
            done.accept(title + " sign-in failed.");
        }
        return true;
    }

    private static void finish(Context c, AuthorizationResult r, List<String> scopes, String title, Check asked, Consumer<String> done) {
        String token = r.getAccessToken();
        if (token == null) {
            done.accept("Google gave no " + title + " access.");
            return;
        }
        // Google's screen lets the user untick a permission: the ticked ones connect, the others are named.
        List<String> granted = r.getGrantedScopes();
        List<String> got = GoogleText.granted(scopes, granted), missed = new java.util.ArrayList<>(scopes);
        missed.removeAll(got);
        if (got.isEmpty()) {
            done.accept("Google did not give access to " + title + ". Connect again and leave its box ticked.");
            return;
        }
        for (String scope : got) last.put(scope, token);
        Check check = asked != null ? asked : check(got.get(0));
        String checked = title(got.get(0));
        new Thread(() -> {
            String email;
            try {
                email = check.email(token);
            } catch (Exception e) {
                main.post(() -> done.accept("Signed in, but " + checked + " did not answer. Try again."));
                return;
            }
            SharedPreferences.Editor ed = prefs(c).edit();
            String before = email(c);
            // Another account than the one connected before: the others were on that one, so they are off now.
            if (!before.isEmpty() && !before.equalsIgnoreCase(email)) {
                for (String s : SCOPES) ed.putBoolean(key(s), false);
            }
            for (String scope : got) ed.putBoolean(key(scope), true);
            ed.putString("email", email).apply();
            Log.i(TAG, "google: connected (" + count(c) + " of 3)");
            main.post(() -> done.accept(missed.isEmpty() ? null
                    : "Google did not give access to " + GoogleText.names(titles(missed)) + ". Connect again and leave its box ticked."));
        }).start();
    }

    /** A current access token for the scope, or null if Google needs the user again (reconnect in Settings). Throws when
     *  Google could not be reached: the connection is still good then. Blocking. */
    static String token(Context c, String scope, boolean fresh) throws GoogleHttp.Failure {
        try {
            String old = last.get(scope);
            if (fresh && old != null) GoogleAuthUtil.clearToken(c.getApplicationContext(), old);
            AuthorizationResult r = Tasks.await(Identity.getAuthorizationClient(c.getApplicationContext()).authorize(request(scope, null)),
                    20, java.util.concurrent.TimeUnit.SECONDS);
            if (r.hasResolution() || r.getAccessToken() == null) return null;
            last.put(scope, r.getAccessToken());
            return r.getAccessToken();
        } catch (Exception e) {
            Log.i(TAG, "google: no token: " + e.getClass().getSimpleName());
            if (noNetwork(e) || c.getSystemService(android.net.ConnectivityManager.class).getActiveNetwork() == null)
                throw new GoogleHttp.Failure(GoogleText.NETWORK);
            return null;
        }
    }

    /** No answer from Google (offline, too slow), as against its refusal. */
    private static boolean noNetwork(Throwable e) {
        for (; e != null; e = e.getCause()) {
            if (e instanceof java.io.IOException || e instanceof java.util.concurrent.TimeoutException) return true;
            if (e instanceof ApiException) {
                int code = ((ApiException) e).getStatusCode();
                return code == CommonStatusCodes.NETWORK_ERROR || code == CommonStatusCodes.TIMEOUT;
            }
        }
        return false;
    }

    /** Ends the access at Google (all three: one grant) and forgets the connection. done runs on the main thread. */
    static void disconnect(Context c, Runnable done) {
        new Thread(() -> {
            Set<String> tokens = new LinkedHashSet<>();
            for (String s : SCOPES) {
                if (!connected(c, s)) continue;
                try {
                    String t = token(c, s, false);
                    if (t != null) tokens.add(t);
                } catch (GoogleHttp.Failure offline) {
                    // Forgotten on the phone all the same.
                }
            }
            for (String t : tokens) {
                GmailMail.revoke(t);
                try {
                    GoogleAuthUtil.clearToken(c.getApplicationContext(), t);
                } catch (Exception ignored) {
                }
            }
            last.clear();
            prefs(c).edit().clear().apply();
            Log.i(TAG, "google: disconnected");
            main.post(done);
        }).start();
    }
}
