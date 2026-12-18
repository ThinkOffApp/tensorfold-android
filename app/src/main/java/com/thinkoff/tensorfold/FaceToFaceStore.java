package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Settings storage for offline acoustic "Face to face" mode (LF-CHIRP v1).
 */
final class FaceToFaceStore {
    private FaceToFaceStore() {}

    private static final String PREFS = "face_to_face_prefs";
    private static final String P_ENABLED = "enabled";
    private static final String P_CHIRP_ID = "chirp_id";
    private static final String P_PHONES = "phones_map";
    private static final String P_TEXT = "text_only";
    private static final String P_GROUP = "group_key_enc";

    /** The group this phone is in: one random key, shared with the phones paired with it. null while there is none. */
    static byte[] groupKey(Context c) {
        String k = RoomTalkStore.decrypt(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(P_GROUP, null));
        try {
            byte[] b = k == null ? null : java.util.Base64.getDecoder().decode(k);
            return b != null && b.length == KEY_BYTES ? b : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** null leaves the group. */
    static void saveGroupKey(Context c, byte[] key) {
        SharedPreferences.Editor e = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (key == null) e.remove(P_GROUP);
        else e.putString(P_GROUP, RoomTalkStore.encrypt(java.util.Base64.getEncoder().encodeToString(key)));
        e.apply();
    }

    static final class Config {
        final boolean enabled;
        final int chirpId;
        final String phonesMap;
        /** The phones write to each other on screen: no sound, no microphone. */
        final boolean textOnly;

        Config(boolean enabled, int chirpId, String phonesMap, boolean textOnly) {
            this.enabled = enabled;
            this.chirpId = chirpId;
            this.phonesMap = phonesMap;
            this.textOnly = textOnly;
        }
    }

    /** Group mode waits for a later release (petrus, 17 Dec 2026): its button and settings are hidden and it stays off. */
    static final boolean OFFERED = GroupEdition.OFFERED;
    /** The same as in LfChirp and FaceLinkSecure, which are not in every build. */
    static final int DEFAULT_CHIRP_ID = 2;
    static final String DEFAULT_PHONES_MAP = "";
    private static final int KEY_BYTES = 32;

    static Config load(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean enabled = OFFERED && p.getBoolean(P_ENABLED, false);
        int id = p.getInt(P_CHIRP_ID, DEFAULT_CHIRP_ID);
        if (id < 1 || id > 63) id = DEFAULT_CHIRP_ID;
        String map = p.getString(P_PHONES, DEFAULT_PHONES_MAP);
        if (map == null || map.trim().isEmpty()) map = DEFAULT_PHONES_MAP;
        return new Config(enabled, id, map.trim(), p.getBoolean(P_TEXT, false));
    }

    static void saveTextOnly(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(P_TEXT, on).apply();
    }

    static void save(Context c, boolean enabled, int chirpId, String phonesMap) {
        int id = Math.max(1, Math.min(63, chirpId));
        String map = (phonesMap == null || phonesMap.trim().isEmpty()) ? DEFAULT_PHONES_MAP : phonesMap.trim();
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(P_ENABLED, enabled)
                .putInt(P_CHIRP_ID, id)
                .putString(P_PHONES, map)
                .apply();
    }
}
