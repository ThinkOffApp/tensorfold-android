package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.ZoneId;

/**
 * Web search without a key of the user's own, through our server to Brave: the public Play build only. The user's own
 * key (WebSearch) always goes first. Only for the user's own chat on this phone: Brave does not allow passing its search
 * on, so Connect, Server mode, rooms, paired phones and Group mode ask WebSearch.key alone and never this.
 */
final class BuiltInSearch {
    private BuiltInSearch() {}

    /** Debug builds only: a server on the developer's own computer, asked with made-up proofs. Empty in every release. */
    private static final String DEV = BuildConfig.DEBUG ? BuildConfig.SEARCH_BASE : "";
    private static final String BASE = BuiltInSearchCore.base(BuildConfig.DEBUG, DEV);
    /**
     * Not in a test build with open bridges: its testers would search at our cost and could not subscribe. Nor in a
     * debug build without a server of its own.
     */
    static final boolean EDITION = BuildConfig.FLAVOR.equals("play") && !BuildConfig.BRIDGES_FREE && !BASE.isEmpty();
    private static final String PREFS = "built_in_search", ON = "on", WHO = "who", USED = "used", LIMIT = "limit", RESETS = "resets", DAY_OVER = "day_over";

    /** The switch is shown: this build has it and Google Play sells Premium on this phone. */
    static boolean offered(Context c) { return EDITION && Premium.sold(c); }

    /** The user turned it on. */
    static boolean chosen(Context c) { return prefs(c).getBoolean(ON, false); }

    static void choose(Context c, boolean on) { prefs(c).edit().putBoolean(ON, on).apply(); }

    /** The private chat may search with it. Also once the free day is over: then the model is told what brings it back. */
    static boolean on(Context c) { return offered(c) && chosen(c) && !FaceToFaceStore.load(c).enabled; }

    static String settingsLine(Context c) {
        boolean premium = Premium.active(c);
        String proof = proof(c, premium);
        String who = proof == null ? "" : BuiltInSearchCore.sha256(proof);
        return BuiltInSearchCore.settings(premium, day(c, who), known(c, who),
                System.currentTimeMillis(), ZoneId.systemDefault());
    }

    /** One search over the network. Call it off the main thread. */
    static AgentTools.Result run(Context c, AgentTools.Call call) {
        String q = BuiltInSearchCore.words(call.args.get("query"));
        if (q.isEmpty()) return AgentTools.Result.refused("the search words are empty");
        if (!on(c)) return AgentTools.Result.refused("web search is off");
        boolean premium = Premium.active(c);
        String plan = premium ? BuiltInSearchCore.PREMIUM : BuiltInSearchCore.DAY;
        ZoneId zone = ZoneId.systemDefault();
        try {
            String proof = proof(c, premium);
            // Premium counts for a while without Play; the server needs Play's own word.
            if (proof == null) throw new BuiltInSearchCore.No(premium ? "Google Play has not confirmed the subscription on this phone yet"
                    : "the built-in web search is not available on this phone", premium ? "they can open the app again with a connection" : "", false);
            String who = BuiltInSearchCore.sha256(proof);
            BuiltInSearchCore.No no = BuiltInSearchCore.before(plan, !premium && day(c, who) == BridgeDay.State.OVER,
                    known(c, who), System.currentTimeMillis(), zone);
            if (no != null) throw no;
            long began = System.nanoTime();
            String[] r = post(BuiltInSearchCore.request(q, plan, proof));
            int status = Integer.parseInt(r[0]);
            BuiltInSearchCore.Count count = BuiltInSearchCore.count(r[1]);
            if (count != null) keep(c, who, count);
            if (BuiltInSearchCore.dayEnded(status, r[1], plan)) prefs(c).edit().putString(DAY_OVER, who).apply();
            // The code only: never the words, the proof or what was found.
            android.util.Log.i("TensorFold", "built-in search: " + status);
            if (status != 200) throw BuiltInSearchCore.failure(status, r[1], plan, zone);
            BridgeAccess.connected(c);   // the one free day starts here too, once a search was really given
            WebSearch.Answer a = WebSearch.readBrave(200, r[1]);
            String took = String.format(java.util.Locale.US, " (Brave, %.1f s%s)", (System.nanoTime() - began) / 1e9,
                    count == null ? "" : ", " + count.left() + " of " + count.limit + " left");
            return new AgentTools.Result(WebSearch.forModel(q, a), "🌐 " + WebSearch.shown(q, a) + took, true, BuiltInSearchCore.kept(q, a), false);
        } catch (BuiltInSearchCore.No no) {
            return no.result();
        } catch (WebSearch.Failure f) {
            return new AgentTools.Result("Not done: " + f.getMessage() + ". Tell the user.", "🌐 Web search failed: " + f.getMessage(), true);
        } catch (Exception e) {
            return new AgentTools.Result("Not done: the web search failed. Tell the user.", "🌐 Web search failed", true);
        }
    }

    private static String proof(Context c, boolean premium) {
        if (!DEV.isEmpty()) return premium ? "dev-premium" : "dev-day-1";
        return premium ? Premium.token(c) : BuiltInSearchCore.dayId(android.provider.Settings.Secure.getString(
                c.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID));
    }

    /** Over by the app's own clock, or because the server said so: it knows a free day from before the app was installed again. */
    private static BridgeDay.State day(Context c, String who) {
        return !who.isEmpty() && who.equals(prefs(c).getString(DAY_OVER, "")) ? BridgeDay.State.OVER : BridgeAccess.state(c);
    }

    /** The server said that this phone's free day is over, whatever the app's own clock says. */
    static boolean dayOver(Context c) {
        String over = prefs(c).getString(DAY_OVER, ""), proof = over.isEmpty() ? null : proof(c, false);
        return proof != null && over.equals(BuiltInSearchCore.sha256(proof));
    }

    /** The count belongs to one subscription or one free day: with another proof it is not known. */
    private static BuiltInSearchCore.Count known(Context c, String who) {
        SharedPreferences p = prefs(c);
        return !who.isEmpty() && who.equals(p.getString(WHO, "")) ? new BuiltInSearchCore.Count(p.getInt(USED, 0), p.getInt(LIMIT, 0), p.getLong(RESETS, 0)) : null;
    }

    private static void keep(Context c, String who, BuiltInSearchCore.Count n) {
        prefs(c).edit().putString(WHO, who).putInt(USED, n.used).putInt(LIMIT, n.limit).putLong(RESETS, n.resets).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String[] post(String body) throws WebSearch.Failure {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(BASE + "/v1/search").openConnection();
            conn.setRequestMethod("POST");
            conn.setInstanceFollowRedirects(false);   // the proof goes to our server and nowhere else
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(20000);   // for news the server may ask Brave twice
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "LocalFrontier");   // Android's own names the phone model
            return WebSearch.send(conn, body);
        } catch (java.net.SocketTimeoutException e) {
            throw new WebSearch.Failure("the search server did not answer; the user can try again in a moment");
        } catch (IOException e) {
            throw new WebSearch.Failure("the phone could not reach the search server (no connection)");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
