package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.function.Consumer;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Microsoft Outlook (Mail + Calendar, read-only) PKCE OAuth and Android Keystore-encrypted token storage.
 * Zero server of ours; works in all Android builds.
 */
final class Outlook {
    private Outlook() {}

    static final boolean OFFERED = Accounts.OUTLOOK;
    private static final String TAG = "TensorFold";
    private static final String KEY_ALIAS = "app.localfrontier.outlook.aes";
    private static final Handler main = new Handler(Looper.getMainLooper());

    // The sign-in waiting for the browser is kept encrypted as "signin" (SignInWait); these only while the process lives.
    private static Consumer<String> pendingDone;
    private static long pendingEpoch;

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("outlook", Context.MODE_PRIVATE);
    }

    static boolean connected(Context c) {
        SharedPreferences p = prefs(c);
        return OFFERED && p.getBoolean("on", false) && (!readSecret(c, "refresh").isEmpty() || !readSecret(c, "access").isEmpty());
    }

    /** A connection from an earlier version is still saved, and this build does not offer Outlook: only to end it. */
    static boolean kept(Context c) {
        return !OFFERED && prefs(c).getBoolean("on", false);
    }

    static String email(Context c) {
        return prefs(c).getString("email", "");
    }

    /** Optional build-time client ID from AndroidManifest meta-data (`outlook_oauth_client_id`). */
    private static String manifestClientId(Context c) {
        try {
            android.content.pm.ApplicationInfo ai = c.getPackageManager()
                    .getApplicationInfo(c.getPackageName(), android.content.pm.PackageManager.GET_META_DATA);
            String v = ai.metaData == null ? null : ai.metaData.getString("outlook_oauth_client_id");
            return v == null ? "" : v.trim();
        } catch (Exception e) {
            return "";
        }
    }

    static boolean builtInClientId(Context c) {
        return !manifestClientId(c).isEmpty();
    }

    static String clientId(Context c) {
        String builtIn = manifestClientId(c);
        if (!builtIn.isEmpty()) return builtIn;
        return prefs(c).getString("client_id", "");
    }

    static void connect(Activity a, String enteredClientId, Consumer<String> done) {
        String cid = builtInClientId(a) ? clientId(a) : (enteredClientId == null ? "" : enteredClientId.trim());
        if (!OutlookCore.isValidClientId(cid)) {
            done.accept("Enter a valid Microsoft App (Client) ID.");
            return;
        }
        String verifier = OutlookCore.randomBase64Url(32);
        String challenge = OutlookCore.pkceChallenge(verifier);
        String state = OutlookCore.randomBase64Url(16);
        String url = OutlookCore.buildAuthUrl(cid, state, challenge);
        if (url == null) {
            done.accept("Enter a valid Microsoft App (Client) ID.");
            return;
        }
        String kept = encrypt(new SignInWait(state, verifier, cid, System.currentTimeMillis() + SignInWait.KEPT_MS).line());
        if (kept == null) {
            done.accept("Microsoft sign-in failed. Please try again.");
            return;
        }
        prefs(a).edit().putString("signin", kept).apply();
        pendingDone = done;
        pendingEpoch = currentEpoch();   // noted before the browser opens, so a Disconnect while signing in also wins
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            clearPending(a);
            done.accept("Could not open browser for Microsoft sign-in.");
        }
    }

    /** Handles the `localfrontier://outlook?code=...&state=...` redirect in ChatActivity.onNewIntent, and in onCreate when
     *  Android had closed the app behind the browser. */
    static boolean handleIntent(Context c, Intent intent) {
        if (intent == null) return false;
        Uri uri = intent.getData();
        if (uri == null) return false;
        if (!OutlookCore.REDIRECT_SCHEME.equalsIgnoreCase(uri.getScheme())
                || !OutlookCore.REDIRECT_HOST.equalsIgnoreCase(uri.getHost())) {
            return false;
        }
        intent.setData(null);   // used once: a rebuilt screen gets the same intent again
        if (!OFFERED) return true;
        SignInWait wait = SignInWait.of(readSecret(c, "signin"), System.currentTimeMillis());
        // A new process has lost Settings' own answer line: a short message says it instead.
        Consumer<String> done = pendingDone != null ? pendingDone : err -> android.widget.Toast.makeText(c.getApplicationContext(),
                err == null ? "Outlook connected" + (email(c).isEmpty() ? "" : ": " + email(c)) : err, android.widget.Toast.LENGTH_LONG).show();
        final long startEpoch = pendingDone != null ? pendingEpoch : currentEpoch();
        clearPending(c);
        if (wait == null) {
            if (!connected(c)) done.accept(SignInWait.INTERRUPTED);
            return true;
        }
        final String verifier = wait.verifier, cid = wait.client;

        OutlookCore.CallbackResult cb = OutlookCore.parseCallbackQuery(uri.getEncodedQuery(), wait.state);
        if (!cb.ok()) {
            done.accept(cb.error);
            return true;
        }
        new Thread(() -> {
            try {
                OutlookGraph.TokenResponse tok = OutlookGraph.exchangeCode(cb.code, cid, verifier);
                String email = OutlookGraph.profileEmail(tok.accessToken);
                if (!saveTokensIf(c, startEpoch, tok, email, builtInClientId(c) ? null : cid)) {
                    Log.i(TAG, "outlook: disconnected during sign-in, tokens dropped");
                    main.post(() -> done.accept("Microsoft sign-in was cancelled."));
                    return;
                }
                Log.i(TAG, "outlook: connected");
                main.post(() -> done.accept(null));
            } catch (Exception e) {
                Log.i(TAG, "outlook: connect failed: " + e.getClass().getSimpleName());
                main.post(() -> done.accept("Microsoft sign-in failed. Please try again."));
            }
        }, "outlook-auth").start();
        return true;
    }

    private static void clearPending(Context c) {
        prefs(c).edit().remove("signin").apply();
        pendingDone = null;
    }

    /** Bumped on every disconnect. A refresh or sign-in that started before a disconnect must not save its
     *  tokens afterwards, or Outlook would quietly connect again. Read and save under LOCK. */
    private static final ConnectionEpoch CONNECTION = new ConnectionEpoch();
    static long currentEpoch() { return CONNECTION.current(); }

    private static boolean saveTokensIf(Context c, long startEpoch, OutlookGraph.TokenResponse tok, String email, String cid) {
        return CONNECTION.save(startEpoch, () -> saveTokens(c, tok, email, cid));
    }

    /** Returns a valid access token (refreshing if expired), or null if user must reconnect. Throws when
     *  Microsoft could not be reached: the connection is still good then. Blocking. */
    static String token(Context c, boolean forceRefresh) throws java.io.IOException {
        long startEpoch = currentEpoch();
        long now = System.currentTimeMillis();
        long exp = prefs(c).getLong("expires_at", 0L);
        String access = readSecret(c, "access");
        if (!forceRefresh && !access.isEmpty() && now < exp) return access;
        String refresh = readSecret(c, "refresh");
        String cid = clientId(c);
        if (refresh.isEmpty() || !OutlookCore.isValidClientId(cid)) return null;
        try {
            OutlookGraph.TokenResponse tok = OutlookGraph.refreshToken(refresh, cid);
            // Disconnected while the refresh ran: drop the new tokens instead of connecting again.
            if (!saveTokensIf(c, startEpoch, tok, null, null)) {
                Log.i(TAG, "outlook: disconnected during refresh, tokens dropped");
                return null;
            }
            return tok.accessToken;
        } catch (OutlookGraph.Unauthorized e) {
            Log.i(TAG, "outlook: refresh refused");
            return null;
        } catch (java.io.IOException e) {
            Log.i(TAG, "outlook: refresh failed: " + e.getClass().getSimpleName());
            throw e;
        }
    }

    /** Clears local Outlook tokens without calling /me/revokeSignInSessions (which signs out all Microsoft apps). */
    static void disconnect(Context c, Runnable done) {
        CONNECTION.end(() -> prefs(c).edit().clear().apply());
        Log.i(TAG, "outlook: disconnected");
        main.post(done);
    }

    private static void saveTokens(Context c, OutlookGraph.TokenResponse tok, String email, String cid) {
        SharedPreferences.Editor ed = prefs(c).edit();
        ed.putBoolean("on", true);
        ed.putLong("expires_at", System.currentTimeMillis() + Math.max(60, tok.expiresIn - 60) * 1000L);
        if (email != null && !email.isEmpty()) ed.putString("email", email);
        if (cid != null && !cid.isEmpty()) ed.putString("client_id", cid);
        String encAccess = encrypt(tok.accessToken);
        if (encAccess != null) ed.putString("access", encAccess);
        if (tok.refreshToken != null && !tok.refreshToken.isEmpty()) {
            String encRefresh = encrypt(tok.refreshToken);
            if (encRefresh != null) ed.putString("refresh", encRefresh);
        }
        ed.apply();
    }

    private static String readSecret(Context c, String key) {
        String raw = prefs(c).getString(key, "");
        if (raw == null || raw.isEmpty()) return "";
        String dec = decrypt(raw);
        return dec == null ? "" : dec;
    }

    private static SecretKey secretKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return (SecretKey) ks.getKey(KEY_ALIAS, null);
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private static String encrypt(String plain) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[1 + iv.length + ct.length];
            out[0] = (byte) iv.length;
            System.arraycopy(iv, 0, out, 1, iv.length);
            System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
            return Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private static String decrypt(String encoded) {
        try {
            byte[] raw = Base64.decode(encoded, Base64.NO_WRAP);
            if (raw.length < 2) return null;
            int ivLen = raw[0] & 0xFF;
            if (raw.length <= 1 + ivLen) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, raw, 1, ivLen));
            byte[] pt = cipher.doFinal(raw, 1 + ivLen, raw.length - 1 - ivLen);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
