package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** The Play edition has both the billing entitlement and the callback activity. */
final class SlackConnection {
    static final boolean OFFERED = BuildConfig.FLAVOR.equals("play") && Accounts.SLACK;
    /** This build can really connect to Slack; the Premium screen names Slack only then. */
    static final boolean SET_UP = OFFERED && !BuildConfig.SLACK_CLIENT_ID.isEmpty();
    /** This build may search and read Slack, not only send. */
    static final boolean SEARCH = BuildConfig.SLACK_SEARCH;
    private static final String LIMITED = SEARCH ? "Slack is rate limiting searches. Try again later." : "Slack asks to wait. Try again later.";
    private static final String KEY = "lf-slack-v1";
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Object lock = new Object();
    private static volatile SlackCore.Hits hits;
    private static volatile boolean disconnecting;
    /** The last post left the phone and Slack gave no clear answer, so it may have been carried out. Guarded by lock. */
    private static boolean mayHaveArrived;
    private static final class Failure extends Exception {
        Failure(String msg) { super(msg); }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(KEY,Context.MODE_PRIVATE); }
    static boolean connected(Context c) { return OFFERED && !disconnecting && prefs(c).contains("grant"); }
    /** A connection from an earlier version is still saved, and this build does not offer Slack: only to end it. */
    static boolean kept(Context c) { return !OFFERED && !disconnecting && prefs(c).contains("grant"); }
    static boolean usable(Context c) { return connected(c) && BridgeAccess.open(c) && !FaceToFaceStore.load(c).enabled; }
    static void clearSearch() { hits = null; }
    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY)) return (SecretKey)ks.getKey(KEY,null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private static void store(Context c, JSONObject s) throws Exception { store(c,"grant",s.toString()); }
    private static void store(Context c, String name, String text) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key());
        byte[] encrypted = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
        String value = Base64.getEncoder().encodeToString(cipher.getIV()) + "." + Base64.getEncoder().encodeToString(encrypted);
        if (!prefs(c).edit().putString(name,value).commit()) throw new Failure("Slack sign-in could not be saved.");
    }
    private static JSONObject read(Context c) throws Exception { return new JSONObject(read(c,"grant")); }
    private static String read(Context c, String name) throws Exception {
        String[] parts = prefs(c).getString(name,"").split("\\.");
        if (parts.length != 2) throw new Failure("Reconnect Slack in Settings.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.getDecoder().decode(parts[0])));
        return new String(cipher.doFinal(Base64.getDecoder().decode(parts[1])),StandardCharsets.UTF_8);
    }
    /** The sign-in waiting for the browser, or null. Kept encrypted: Android often closes the app behind the browser. */
    private static SignInWait waiting(Context c) {
        try { return prefs(c).contains("signin") ? SignInWait.of(read(c,"signin"),System.currentTimeMillis()) : null; }
        catch (Exception e) { return null; }
    }
    private static void forgetSignIn(Context c) { prefs(c).edit().remove("signin").apply(); }
    private static void show(Context c, String text) {
        main.post(() -> Toast.makeText(c.getApplicationContext(),text,Toast.LENGTH_LONG).show());
    }
    static void settings(Activity a) {
        boolean on = connected(a), paid = BridgeAccess.open(a);
        AlertDialog.Builder b = new AlertDialog.Builder(a,android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Slack")
                .setMessage((BridgeAccess.line(a).isEmpty() ? "" : BridgeAccess.line(a) + "\n\n") + (on ? "Connected. " : "") + SlackCore.about(SEARCH));
        if (on) b.setNegativeButton("Disconnect", (d,w) -> disconnect(a.getApplicationContext()));
        else b.setNegativeButton("Cancel",null);
        if (!paid) b.setPositiveButton("See Premium",(d,w) -> Premium.show(a));
        else if (!on) b.setPositiveButton("Connect Slack",(d,w) -> connect(a));
        else b.setPositiveButton("Close",null);
        b.show();
    }

    private static void connect(Activity a) {
        if (!OFFERED || disconnecting || !BridgeAccess.open(a)) return;
        if (BuildConfig.SLACK_CLIENT_ID.isEmpty()) { show(a,"Slack is awaiting workspace setup in this build."); return; }
        SignInWait login = new SignInWait(SlackCore.random(),SlackCore.random(),BuildConfig.SLACK_CLIENT_ID,System.currentTimeMillis()+SignInWait.KEPT_MS);
        try {
            store(a,"signin",login.line());
            String url = SlackCore.authorize(BuildConfig.SLACK_CLIENT_ID,login.state,login.verifier,SEARCH);
            a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (Exception e) {
            forgetSignIn(a);
            show(a,"Could not open Slack sign-in.");
        }
    }

    static void callback(Context c, String url) {
        if (!OFFERED) { forgetSignIn(c); return; }
        SignInWait login = waiting(c);
        if (login == null || !BridgeAccess.open(c)) {
            android.util.Log.i("TensorFold", "Slack sign-in: reply ignored (" + (login == null ? "no sign-in waiting, or too late"
                    : "no Premium") + ")");
            if (login == null && !connected(c)) show(c,SignInWait.INTERRUPTED);
            return;
        }
        String code;
        try { code = SlackCore.code(url,login.state); } catch (Exception invalid) { return; }
        android.util.Log.i("TensorFold", "Slack sign-in: reply " + SlackCore.shape(url));
        if (code == null) {
            String reason = SlackCore.refusal(url);
            show(c, reason != null ? SlackCore.refusalMessage(reason)
                    : SlackCore.isStale(url,login.state) ? "That Slack page came from an earlier Connect tap. Tap Connect Slack once and finish on the page it opens."
                    : "Slack sign-in was cancelled or could not be verified.");
            return;
        }
        forgetSignIn(c);
        worker.execute(() -> {
            synchronized (lock) {
                try {
                    if (connected(c) || disconnecting || !BridgeAccess.open(c)) return;
                    exchange(c,BuildConfig.SLACK_CLIENT_ID,false,SlackCore.form("code",code,
                            "code_verifier",login.verifier,"redirect_uri",SlackCore.REDIRECT));
                    clearSearch();
                    BridgeAccess.connected(c);
                    android.util.Log.i("TensorFold", "Slack sign-in: connected");
                    show(c,"Slack connected. Start a new chat to use it.");
                } catch (Exception e) {
                    // The kind of failure only, never the reply's text or a token.
                    android.util.Log.i("TensorFold", "Slack sign-in: failed (" + e.getClass().getSimpleName() + ")");
                    show(c,"Slack sign-in failed. Check workspace access and try again.");
                }
            }
        });
    }

    private static JSONObject post(String method, String token, String body, boolean json) throws Exception {
        mayHaveArrived = false;
        HttpsURLConnection http = (HttpsURLConnection)new URL("https://slack.com/api/"+method).openConnection();
        try {
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setConnectTimeout(12000);
            http.setReadTimeout(20000);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            if (token != null) http.setRequestProperty("Authorization","Bearer " + token);
            http.setRequestProperty("Content-Type",json ? "application/json; charset=utf-8" : "application/x-www-form-urlencoded");
            try (OutputStream out = http.getOutputStream()) {
                mayHaveArrived = true;   // connected: from here on a lost answer does not mean a lost message
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int status = http.getResponseCode();
            if (status == 429) {
                mayHaveArrived = false;
                throw new Failure(LIMITED);
            }
            if (status != 200) throw new Failure("Slack could not be reached. Try again.");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = http.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (bytes.size()+n > 2000000) throw new Failure("Try a narrower Slack query.");
                    bytes.write(buf,0,n);
                }
            }
            JSONObject reply = new JSONObject(bytes.toString("UTF-8"));
            mayHaveArrived = !reply.has("ok");
            if (!reply.optBoolean("ok")) {
                switch (reply.optString("error")) {
                    case "invalid_auth": case "token_revoked": case "token_expired":
                    case "invalid_refresh_token": case "invalid_grant": throw new Failure("Reconnect Slack in Settings.");
                    case "ratelimited": throw new Failure(LIMITED);
                    case "missing_scope": case "not_allowed_token_type":
                        throw new Failure("Slack has not allowed sending yet. Disconnect and connect Slack again in Settings.");
                    case "channel_not_found": case "not_in_channel": case "is_archived": case "restricted_action":
                        throw new Failure("Slack did not find that channel, or you are not in it.");
                    default: throw new Failure("Check Slack workspace access and permissions.");
                }
            }
            return reply;
        } finally { http.disconnect(); }
    }

    private static String exchange(Context c, String client, boolean refresh, String form) throws Exception {
        JSONObject s = SlackCore.session(post("oauth.v2.access",null,
                SlackCore.form("client_id",client)+"&"+form,false),refresh,client,System.currentTimeMillis());
        try { store(c,s); }
        catch (Exception e) {
            prefs(c).edit().clear().commit();
            post("auth.revoke",s.getString("access"),"",false);
            throw e;
        }
        return s.getString("access");
    }
    private static String current(Context c) throws Exception {
        JSONObject s = read(c);
        if (s.getLong("expires") > System.currentTimeMillis()+90000) return s.getString("access");
        return exchange(c,s.getString("client"),true,SlackCore.form("grant_type","refresh_token","refresh_token",s.getString("refresh")));
    }
    static void disconnect(Context c) {
        forgetSignIn(c);
        disconnecting = true;
        clearSearch();
        worker.execute(() -> {
            synchronized (lock) {
                boolean revoked = false;
                try {
                    String token = current(c);
                    revoked = post("auth.revoke",token,"",false).optBoolean("revoked");
                } catch (Exception ignored) { }
                boolean removed = prefs(c).edit().clear().commit();
                try {
                    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
                    ks.load(null);
                    ks.deleteEntry(KEY);
                } catch (Exception ignored) { }
                clearSearch();
                disconnecting = false;
                show(c,!removed ? "Could not clear the Slack connection. Check Slack settings."
                        : revoked ? "Slack disconnected." : "Disconnected locally. Remove access in Slack to confirm revocation.");
            }
        });
    }

    /** Sends one message as the user. Only the Send button of ChatActivity's card calls this, never the model. Returns
     *  null when sent, else the line to show. Runs on the caller's thread: not the UI thread. */
    static String send(Context c, String channel, String text) {
        synchronized (lock) {
            if (!usable(c)) return SlackCore.sendProblem(false, "Slack needs a private chat and a connection in Settings, with the free day or Premium.");
            boolean sending = false;   // a failed token refresh comes before the message
            try {
                String token = current(c);
                sending = true;
                post("chat.postMessage", token, SlackCore.sendBody(channel, text).toString(), true);
                android.util.Log.i("TensorFold", "Slack send: sent");
                return null;
            } catch (Failure e) {
                android.util.Log.i("TensorFold", "Slack send: " + (sending && mayHaveArrived ? "no clear answer" : "refused by Slack"));
                return SlackCore.sendProblem(sending && mayHaveArrived, e.getMessage());
            }
            catch (Exception e) {
                android.util.Log.i("TensorFold", "Slack send: failed (" + e.getClass().getSimpleName() + ")");
                return SlackCore.sendProblem(sending && mayHaveArrived, "Slack could not be reached. Try again.");
            }
        }
    }

    static AgentTools.Result run(Context c, AgentTools.Call call) {
        synchronized (lock) {
            if (!usable(c)) {
                android.util.Log.i("TensorFold", "Slack " + call.name + ": not usable (connected " + connected(c) + ")");
                return AgentTools.Result.refused("Slack needs a private chat and a connection in Settings, with the free day or Premium.");
            }
            if (!SEARCH) return AgentTools.Result.refused("Slack cannot be searched or read here, only slack_send works.");
            try {
                if ("slack_read".equals(call.name)) {
                    SlackCore.Hits saved = hits;
                    String text = saved == null ? null : saved.read(call.args.get("id"),SystemClock.elapsedRealtime());
                    return text == null ? AgentTools.Result.refused("Use an id from a recent Slack search.")
                            : new AgentTools.Result(text,"Read a Slack message",true);
                }
                if (!"slack_search".equals(call.name)) return AgentTools.Result.refused("Unknown Slack tool.");
                clearSearch();
                String body = SlackCore.searchBody(call.args.get("query")).toString();
                String token = current(c);
                if (!usable(c)) return AgentTools.Result.refused("Slack disconnected.");
                JSONObject reply = post("assistant.search.context",token,body,true);
                if (!usable(c)) return AgentTools.Result.refused("Slack disconnected.");
                SlackCore.Hits found = new SlackCore.Hits(reply,SystemClock.elapsedRealtime());
                hits = found;
                return new AgentTools.Result(found.summary,"Searched Slack",true);
            } catch (Failure e) { return AgentTools.Result.refused(e.getMessage()); }
            catch (Exception e) { return AgentTools.Result.refused("Slack search failed. Check the connection and query."); }
        }
    }
}
