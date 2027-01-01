package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.time.ZoneId;
import java.util.function.Consumer;

/**
 * The community: public rooms on our own server, inside the Rooms page. Its connection has nothing to do with the
 * person's own Rooms: another address, another key, another store (HostedStore), other calls (HostedApi). The app
 * contacts the server only after a tap on the card, and after leaving not before the next tap.
 */
final class Community {
    private Community() {}

    /**
     * The server's address, the one build setting (TF_COMMUNITY_URL, see build.gradle). Empty: the card is not shown and
     * nothing of the community can be reached, so a build cannot carry an unfinished one by accident.
     */
    static final String BASE = BuildConfig.COMMUNITY_URL;
    static final String APP = HostedApi.appHeader(BuildConfig.VERSION_CODE);

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static boolean on() { return !BASE.isEmpty(); }

    /** The person is in at least one room of the community. Only then the app asks the server by itself. */
    static boolean joined(Context c) { return on() && !HostedStore.rooms(c).isEmpty(); }

    // ── State changes ──────────────────────────────────────────────────

    private static Runnable changed;

    /** One watcher, the Rooms page while it is open; called on the main thread. */
    static void watch(Runnable r) { changed = r; }

    static void drop(Runnable r) { if (changed == r) changed = null; }

    static void tell() { MAIN.post(() -> { if (changed != null) changed.run(); }); }

    // ── Calls ──────────────────────────────────────────────────────────

    interface Task<T> { T run(HostedApi api) throws HostedApi.Problem; }

    /** Without this phone's key: the list of public rooms. */
    static HostedApi stranger() { return new HostedApi(BASE, null, APP); }

    private static HostedApi api(Context c) throws HostedApi.Problem {
        // Without its key this phone would look like one that is signed out.
        if (HostedStore.unread(c)) throw new HostedApi.Problem(0, HostedApi.Problem.UNREAD, "", null, 0);
        return new HostedApi(BASE, HostedStore.key(c), APP);
    }

    /** One call on this thread. Nothing else is ever sent when the server refuses, above all no purchase. */
    static <T> T call(Context c, Task<T> task) throws HostedApi.Problem {
        String key = HostedStore.key(c);
        try {
            return task.run(api(c));
        } catch (HostedApi.Problem p) {
            if (p.is("signed_out")) HostedStore.signedOutByServer(c, key);
            if (p.is("suspended")) HostedStore.suspended(c, true);
            throw p;
        }
    }

    /** Off the main thread; the answer comes back on it. */
    static <T> void run(Context c, Task<T> task, Consumer<T> ok, Consumer<HostedApi.Problem> no) {
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                T got = call(app, task);
                MAIN.post(() -> ok.accept(got));
            } catch (HostedApi.Problem p) {
                MAIN.post(() -> no.accept(p));
            }
        }, "community").start();
    }

    // ── What a refusal leads to ────────────────────────────────────────

    /** Shows what belongs to {@code p}. {@code again} repeats the call where that can help. {@code room}: see CommunityText.says. Main thread. */
    static void explain(Activity a, HostedApi.Problem p, boolean room, Runnable again, Consumer<String> say) {
        if (a.isFinishing() || a.isDestroyed()) return;
        String words = CommunityText.says(p, room, ZoneId.systemDefault());
        switch (p.code) {
            case "terms":
                askTerms(a, again, say);
                break;
            case "key":
                if (HostedStore.deleting(a)) { deleted(a); break; }   // the deletion that got no answer had arrived
                // fall through
            case "signed_out":
                HostedStore.signedOut(a);
                closeRooms(a);
                CommunityPages.join(a, words);
                tell();
                break;
            case "suspended":
                closeRooms(a);
                CommunityPages.team(a);
                tell();
                break;
            default:
                say.accept(words);
        }
    }

    /** The terms have changed: nothing can be written before they are accepted. Deleting, blocking and leaving do not wait for this. */
    private static void askTerms(Activity a, Runnable again, Consumer<String> say) {
        AlertDialog d = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("New terms").setMessage(CommunityText.NEW_TERMS)
                .setPositiveButton("Accept", (x, w) -> run(a, api -> api.acceptTerms(api.account().termsNow), done -> again.run(),
                        p -> say.accept(CommunityText.says(p, false, ZoneId.systemDefault()))))
                .setNeutralButton("Read them", null).setNegativeButton("Not now", (x, w) -> say.accept("Please accept the new terms first.")).create();
        d.show();
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> CommunityPages.terms(a));
    }

    /** This person is not in that room any more. */
    static void left(Activity a, String slug) {
        HostedStore.leftRoom(a, slug);
        CommunityAlerts.opened(a, slug);
        CommunityRoom.forget(slug);
        tell();
    }

    static void deleted(Activity a) {
        CommunityRoom.forget(null);
        HostedStore.clear(a);
        closeRooms(a);
        tell();
        android.widget.Toast.makeText(a.getApplicationContext(), CommunityText.DELETED, android.widget.Toast.LENGTH_LONG).show();
    }

    /** Every page and room of the community on this screen. The Rooms page under them stays. */
    static void closeRooms(Activity a) {
        CommunityRoom.close(a);
        HostedPage.closeAll(a);
    }
}
