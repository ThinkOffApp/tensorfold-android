package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * What this phone keeps of the community, apart from the person's own Rooms (RoomTalkStore). The key and the return code
 * are encrypted with a key in this phone's Keystore, and are written before the first request that uses them, so a call
 * whose answer was lost can be repeated with the same secret.
 */
final class HostedStore {
    private HostedStore() {}

    private static final String PREFS = "hosted_rooms", KEY = "key", CODE = "code", CODE_KNOWN = "code_known", NEXT_CODE = "next_code",
            NAME = "name", HANDLE = "handle", LAST_NAME = "last_name", OUT = "signed_out", DELETING = "deleting", KEEP_KEY = "keep_key", SEEN = "seen_";
    /** The community's own marks. None of them says that the person wants anything else on our server. */
    private static final String ROOMS = "community_rooms", SUSPENDED = "community_suspended", MAX_CHARS = "community_max_chars", LINKS = "community_links_", TERMS_NOW = "community_terms", OPENED = "community_opened",
            ALERTS = "community_alerts", CURSOR = "community_cursor_", TOLD = "community_told_", SHOWN = "community_shown_";
    private static final SecureRandom RANDOM = new SecureRandom();

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ── This phone's key and the return code ───────────────────────────

    private static String lastSealed, lastKey;

    /** This phone's key; null before it was made. */
    static synchronized String key(Context c) {
        String sealed = prefs(c).getString(KEY, null);
        if (sealed == null) return null;
        if (sealed.equals(lastSealed)) return lastKey;
        String k = RoomTalkStore.decrypt(sealed);
        if (k != null) {
            lastSealed = sealed;
            lastKey = k;
        }
        return k;
    }

    private static int read(Context c) {
        String sealed = prefs(c).getString(KEY, null);
        return sealed == null ? HostedSteps.MISSING : key(c) != null ? HostedSteps.READ : RoomTalkStore.lost(sealed) ? HostedSteps.LOST : HostedSteps.FAILED;
    }

    /** There is a key, but the Keystore does not give it just now: nothing may be asked without it, or as a new phone. */
    static synchronized boolean unread(Context c) { return HostedSteps.key(() -> read(c), false) == HostedSteps.STOP; }

    static final int READY = 0, UNREAD = 1, NOT_STORED = 2;

    /**
     * Before "Agree and join" or "Come back" is sent: makes the key and the return code where they are missing. A key that
     * can never be read again (the app was installed over kept data) is replaced, and so is one the server has signed out;
     * one that only cannot be read now just with {@code again}, when the person enters a return code.
     */
    static synchronized int prepare(Context c, boolean again) {
        int step = HostedSteps.key(() -> read(c), again);
        if (step == HostedSteps.STOP) return UNREAD;
        try {
            SharedPreferences.Editor e = prefs(c).edit();
            boolean fresh = step == HostedSteps.MAKE || out(c);
            if (fresh) e.putString(KEY, RoomTalkStore.encrypt(HostedCore.phoneKey(RANDOM))).remove(OUT).remove(NEXT_CODE);
            // The code of the account that signed this phone out stays with that account.
            if (fresh || code(c) == null) e.putString(CODE, RoomTalkStore.encrypt(HostedCore.returnCode(RANDOM))).putBoolean(CODE_KNOWN, false);
            return e.commit() && key(c) != null && code(c) != null ? READY : NOT_STORED;
        } catch (RuntimeException e) {
            return NOT_STORED;
        }
    }

    /** The server has signed this phone's key out: nothing signs it in again before the person does. */
    static boolean out(Context c) { return prefs(c).getBoolean(OUT, false); }

    static synchronized void signedOutByServer(Context c, String key) {
        if (key == null || !key.equals(key(c))) return;   // a late answer for a key that is not used any more
        prefs(c).edit().putBoolean(OUT, true).commit();
    }

    /** The deletion of the account was sent and not answered yet. */
    static boolean deleting(Context c) { return prefs(c).getBoolean(DELETING, false); }

    static void deleting(Context c, boolean on) { if (deleting(c) != on) prefs(c).edit().putBoolean(DELETING, on).commit(); }

    /** Asked before every deletion: see HostedSteps.keepsKey. */
    static void keepKey(Context c, boolean on) { prefs(c).edit().putBoolean(KEEP_KEY, on).commit(); }

    static String code(Context c) { return RoomTalkStore.decrypt(prefs(c).getString(CODE, null)); }

    static void codeKnown(Context c, String code) {
        prefs(c).edit().putString(CODE, RoomTalkStore.encrypt(code)).putBoolean(CODE_KNOWN, true).remove(NEXT_CODE).commit();
    }

    static HostedSteps.Codes codes(Context c) {
        return new HostedSteps.Codes() {
            @Override public String next() { return RoomTalkStore.decrypt(prefs(c).getString(NEXT_CODE, null)); }
            @Override public String own() { return code(c); }
            @Override public boolean known() { return prefs(c).getBoolean(CODE_KNOWN, false); }
            @Override public String fresh() {
                String code = HostedCore.returnCode(RANDOM);
                try {
                    return prefs(c).edit().putString(CODE, RoomTalkStore.encrypt(code)).putBoolean(CODE_KNOWN, false).remove(NEXT_CODE).commit() ? code : null;
                } catch (RuntimeException e) { return null; }
            }
            @Override public void works(String code) { codeKnown(c, code); }
        };
    }

    /** A new code is made; it takes the place of all others once the server has it. False when this phone cannot store it. */
    static boolean nextCode(Context c) {
        if (prefs(c).contains(NEXT_CODE) && codes(c).next() != null) return true;   // the same one until then
        try {
            return prefs(c).edit().putString(NEXT_CODE, RoomTalkStore.encrypt(HostedCore.returnCode(RANDOM))).commit();
        } catch (RuntimeException e) { return false; }
    }

    // ── The account ────────────────────────────────────────────────────

    static void account(Context c, HostedCore.Account a) {
        prefs(c).edit().putString(NAME, a.name).putString(HANDLE, a.handle).putBoolean(SUSPENDED, a.suspended).remove(OUT).remove(DELETING).apply();
    }

    static void joined(Context c, HostedCore.Joined j, String roomName) {
        SharedPreferences.Editor e = prefs(c).edit().putBoolean(SUSPENDED, false).remove(OUT).remove(DELETING);
        if (!j.name.isEmpty()) e.putString(NAME, j.name);
        if (!j.handle.isEmpty()) e.putString(HANDLE, j.handle);
        e.apply();
        List<Place> all = rooms(c);
        all.removeIf(p -> p.slug.equals(j.room));
        all.add(new Place(j.room, roomName));
        rooms(c, all);
    }

    /** The person's name; null while this phone knows no account. It stays after leaving: coming back needs no new one. */
    static String name(Context c) { return prefs(c).getString(NAME, null); }

    static String handle(Context c) { return prefs(c).getString(HANDLE, ""); }

    /** The server does not know this phone's key any more: the name stays as a suggestion only, and nothing is asked before the next tap. */
    static void signedOut(Context c) {
        String n = name(c);
        SharedPreferences.Editor e = prefs(c).edit().remove(NAME).remove(HANDLE).remove(ROOMS).remove(SUSPENDED);
        if (n != null) e.putString(LAST_NAME, n);
        e.apply();
        CommunityAlerts.setOn(c, false);
    }

    /** What to write into "Nickname" first. Never the name given to the model: that one stays on this phone. */
    static String lastName(Context c) { return prefs(c).getString(LAST_NAME, ""); }

    static boolean suspended(Context c) { return prefs(c).getBoolean(SUSPENDED, false); }

    static void suspended(Context c, boolean on) {
        if (suspended(c) == on) return;
        prefs(c).edit().putBoolean(SUSPENDED, on).apply();
        if (on) CommunityAlerts.setOn(c, false);
    }

    /** The account is gone from the server: nothing of it stays here, and the next one gets new secrets. Only see keepKey. */
    static synchronized void clear(Context c) {
        CommunityAlerts.setOn(c, false);
        String key = prefs(c).getBoolean(KEEP_KEY, false) ? prefs(c).getString(KEY, null) : null;
        SharedPreferences.Editor e = prefs(c).edit().clear();
        if (key != null) e.putString(KEY, key);
        e.commit();
        lastSealed = lastKey = null;
    }

    // ── The rooms this person is in ────────────────────────────────────

    static final class Place {
        final String slug, name;

        Place(String slug, String name) { this.slug = slug; this.name = name == null || name.isEmpty() ? CommunityText.NAME : name; }
    }

    static List<Place> rooms(Context c) {
        List<Place> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(ROOMS, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(new Place(a.getJSONObject(i).getString("slug"), a.getJSONObject(i).optString("name")));
        } catch (JSONException ignored) {
        }
        return out;
    }

    static void rooms(Context c, List<Place> all) {
        JSONArray a = new JSONArray();
        try {
            for (Place p : all) a.put(new JSONObject().put("slug", p.slug).put("name", p.name));
        } catch (JSONException e) { return; }
        prefs(c).edit().putString(ROOMS, a.toString()).commit();
        if (all.isEmpty()) CommunityAlerts.setOn(c, false);   // after leaving, nothing asks the server before the next tap
    }

    static boolean in(Context c, String slug) {
        for (Place p : rooms(c)) if (p.slug.equals(slug)) return true;
        return false;
    }

    static void leftRoom(Context c, String slug) {
        List<Place> all = rooms(c);
        if (all.removeIf(p -> p.slug.equals(slug))) rooms(c, all);
        prefs(c).edit().remove(SEEN + slug).remove(CURSOR + slug).remove(TOLD + slug).remove(SHOWN + slug).apply();
    }

    static long seen(Context c, String slug) { return prefs(c).getLong(SEEN + slug, 0); }

    static void seen(Context c, String slug, long seq) { if (seen(c, slug) < seq) prefs(c).edit().putLong(SEEN + slug, seq).apply(); }

    // ── What the list of public rooms said last ────────────────────────

    static void about(Context c, HostedCore.PublicRooms p) {
        prefs(c).edit().putInt(MAX_CHARS, p.maxChars).putString(TERMS_NOW, p.termsNow).putString(LINKS + "rules", p.rules)
                .putString(LINKS + "terms", p.terms).putString(LINKS + "privacy", p.privacy).apply();
        for (HostedCore.PublicRoom r : p.rooms) if (r.door.equals("open")) prefs(c).edit().putBoolean(OPENED, true).apply();
    }

    /** This phone has seen an open door, or somebody here was in. Before that, a closed door or no answer may mean that the community has not opened yet. */
    static boolean opened(Context c) { return prefs(c).getBoolean(OPENED, false) || name(c) != null || !lastName(c).isEmpty(); }

    static int maxChars(Context c) { return prefs(c).getInt(MAX_CHARS, 2000); }

    static String termsNow(Context c) { return prefs(c).getString(TERMS_NOW, ""); }

    /** {@code what}: rules, terms or privacy. */
    static String link(Context c, String what) { return prefs(c).getString(LINKS + what, ""); }

    // ── Notifications ──────────────────────────────────────────────────

    static boolean alerts(Context c) { return prefs(c).getBoolean(ALERTS, false); }

    static void alerts(Context c, boolean on) {
        SharedPreferences.Editor e = prefs(c).edit().putBoolean(ALERTS, on);
        for (String k : prefs(c).getAll().keySet()) if (k.startsWith(CURSOR) || k.startsWith(TOLD) || k.startsWith(SHOWN)) e.remove(k);
        e.commit();
    }

    /** The mark of the last look; below zero before the first one. */
    static long cursor(Context c, String slug) { return prefs(c).getLong(CURSOR + slug, -1); }

    static long told(Context c, String slug) { return prefs(c).getLong(TOLD + slug, 0); }

    /** The post the notification on the phone is about; empty for none. */
    static String shown(Context c, String slug) { return prefs(c).getString(SHOWN + slug, ""); }

    static void looked(Context c, String slug, long cursor, long told, String shown) {
        prefs(c).edit().putLong(CURSOR + slug, cursor).putLong(TOLD + slug, told).putString(SHOWN + slug, shown).apply();
    }

    static void shown(Context c, String slug, String id) { prefs(c).edit().putString(SHOWN + slug, id).apply(); }
}
