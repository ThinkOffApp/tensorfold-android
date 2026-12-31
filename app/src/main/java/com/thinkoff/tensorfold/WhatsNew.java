package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * "What's new": the release notes, the same words as the release post (16 Dec 2026), on the first three
 * opens of each new version, with "Don't show again". Read from assets/whats-new.json and shown only when its
 * version is the app's versionName. The iPhone app's WhatsNewGate, the same rule.
 */
final class WhatsNew {
    private WhatsNew() {}

    static final int OPENS_TO_SHOW = 3;
    private static final String PREFS = "whats_new_prefs";

    static String key(String version) { return "opens_" + version; }

    /** Call once per app open. True when the notes should show this time; that open is then counted. */
    static boolean shouldShow(SharedPreferences prefs, String appVersion, String notesVersion) {
        if (notesVersion == null || !notesVersion.equals(appVersion)) return false;
        int opens = prefs.getInt(key(appVersion), 0);
        if (opens >= OPENS_TO_SHOW) return false;
        prefs.edit().putInt(key(appVersion), opens + 1).apply();
        return true;
    }

    static void stop(SharedPreferences prefs, String appVersion) {
        prefs.edit().putInt(key(appVersion), OPENS_TO_SHOW).apply();
    }

    /** Shows the notes if this open is one of the first three of this version. {@code create}: see isHere. */
    private static boolean shownThisRun;

    static void maybeShow(Activity activity, boolean create) {
        if (shownThisRun) return;  // folding the phone makes the activity again: that is not a new open
        shownThisRun = true;
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            String version = info.versionName.replace("-test", "");   // a test-track build, see build.gradle
            JSONObject notes = read(activity);
            if (notes == null) return;
            SharedPreferences prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (!shouldShow(prefs, version, notes.optString("version", null))) return;
            JSONArray items = notes.getJSONArray("items");
            boolean voice = VoiceModels.offered(activity);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                if (!isHere(item, create)) continue;
                if (text.length() > 0) text.append("\n\n");
                text.append("• ").append(item.getString("title")).append("\n").append(text(item, voice));
            }
            new AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(notes.getString("title"))
                    .setMessage(text.toString())
                    .setPositiveButton("OK", null)
                    .setNegativeButton("Don't show again", (d, w) -> stop(prefs, version))
                    .show();
        } catch (Exception ignored) {
            // No notes, or a broken file: the app opens as usual.
        }
    }

    /** Making pictures, sounds and books is not in a release build (createItems in ChatActivity): such a build says nothing of it. */
    static boolean isHere(JSONObject item, boolean create) { return create || !item.optBoolean("needsCreate"); }

    /** A note that names the story voice has other words for the phones that are not offered it. */
    static String text(JSONObject item, boolean voice) throws org.json.JSONException {
        return voice || !item.has("textWithoutVoice") ? item.getString("text") : item.getString("textWithoutVoice");
    }

    private static JSONObject read(Context context) {
        try (InputStream in = context.getAssets().open("whats-new.json")) {
            byte[] data = new byte[in.available()];
            int n = 0;
            while (n < data.length) {
                int r = in.read(data, n, data.length - n);
                if (r < 0) break;
                n += r;
            }
            JSONObject notes = new JSONObject(new String(data, 0, n, StandardCharsets.UTF_8));
            return notes.getJSONArray("items").length() > 0 ? notes : null;
        } catch (Exception e) {
            return null;
        }
    }
}
