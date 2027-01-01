package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Settings and Android Keystore-encrypted API key storage for "Room talk".
 */
final class RoomTalkStore {
    private RoomTalkStore() {}

    private static final String PREFS = "room_talk_prefs";
    private static final String KEY_ALIAS = "localfrontier_room_talk_aes";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private static final String P_URL = "server_url";
    private static final String P_ROOM = "room_slug";
    private static final String P_NAME = "speaking_name";
    private static final String P_PHONES = "other_phones";
    private static final String P_TALK = "talk_enabled";
    private static final String P_LISTEN = "listen_enabled";
    private static final String P_KEY_ENC = "agent_key_enc";

    static final class Config {
        final String serverUrl;
        final String roomSlug;
        final String speakingName;
        final String otherPhonesCsv;
        final boolean talkEnabled;
        final boolean listenEnabled;
        final String agentKey;

        Config(String serverUrl, String roomSlug, String speakingName, String otherPhonesCsv,
               boolean talkEnabled, boolean listenEnabled, String agentKey) {
            this.serverUrl = serverUrl;
            this.roomSlug = roomSlug;
            this.speakingName = speakingName;
            this.otherPhonesCsv = otherPhonesCsv;
            this.talkEnabled = talkEnabled;
            this.listenEnabled = listenEnabled;
            this.agentKey = agentKey;
        }

        boolean ready() {
            return talkEnabled
                    && !serverUrl.isEmpty()
                    && !roomSlug.isEmpty()
                    && !speakingName.isEmpty()
                    && agentKey != null
                    && !agentKey.isEmpty();
        }
    }

    /** The connected install's address alone, without opening the key; empty for none. */
    static String server(Context c) {
        return RoomTalkCore.normalizeBaseUrl(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(P_URL, ""));
    }

    static Config load(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String url = RoomTalkCore.normalizeBaseUrl(p.getString(P_URL, ""));
        String room = p.getString(P_ROOM, RoomTalkCore.DEFAULT_ROOM);
        if (room == null || room.trim().isEmpty()) room = RoomTalkCore.DEFAULT_ROOM;
        String name = p.getString(P_NAME, RoomTalkCore.DEFAULT_NAME);
        if (name == null || name.trim().isEmpty()) name = RoomTalkCore.DEFAULT_NAME;
        String phones = p.getString(P_PHONES, RoomTalkCore.DEFAULT_OTHER_PHONES);
        if (phones == null) phones = RoomTalkCore.DEFAULT_OTHER_PHONES;
        boolean talk = p.getBoolean(P_TALK, false);
        // Listen for people is off on Android by default (Duo is the ear).
        boolean listen = p.getBoolean(P_LISTEN, false);
        String key = readKey(c);
        return new Config(url, room.trim(), name.trim(), phones.trim(), talk, listen, key);
    }

    static void saveSettings(Context c, String serverUrl, String roomSlug, String speakingName,
                             String otherPhonesCsv, boolean talkEnabled, boolean listenEnabled) {
        String room = (roomSlug == null || roomSlug.trim().isEmpty()) ? RoomTalkCore.DEFAULT_ROOM : roomSlug.trim();
        String name = (speakingName == null || speakingName.trim().isEmpty()) ? RoomTalkCore.DEFAULT_NAME : speakingName.trim();
        String phones = otherPhonesCsv == null ? "" : otherPhonesCsv.trim();
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(P_URL, RoomTalkCore.normalizeBaseUrl(serverUrl))
                .putString(P_ROOM, room)
                .putString(P_NAME, name)
                .putString(P_PHONES, phones)
                .putBoolean(P_TALK, talkEnabled)
                .putBoolean(P_LISTEN, listenEnabled)
                .apply();
        RoomAlertJob.serverSaved(c);
    }

    static boolean hasKey(Context c) {
        String k = readKey(c);
        return k != null && !k.isEmpty();
    }

    static void saveKey(Context c, String rawKey) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String clean = rawKey == null ? "" : rawKey.trim();
        boolean other = !clean.equals(readKey(c));
        if (other) RoomsScreen.forgetOwner(c);
        if (clean.isEmpty()) p.edit().remove(P_KEY_ENC).apply();
        else p.edit().putString(P_KEY_ENC, encrypt(clean)).apply();
        if (other) RoomAlertJob.keySaved(c);
    }

    /** Encrypted with a key that stays in this phone's Keystore. */
    static String encrypt(String clean) {
        try {
            SecretKey secretKey = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey);
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(clean.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("Android Keystore encryption failed", e);
        }
    }

    static String readKey(Context c) {
        return decrypt(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(P_KEY_ENC, null));
    }

    /** null when there is nothing, or this phone's Keystore cannot read it. */
    static String decrypt(String encoded) {
        try {
            return open(encoded);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * True when {@code encoded} can never be read here again: the Keystore key it was made with is gone or is another
     * one. False when it can be read, and also after an error that may pass, such as a Keystore that is busy.
     */
    static boolean lost(String encoded) {
        try {
            return open(encoded) == null;
        } catch (Gone | javax.crypto.AEADBadTagException | android.security.keystore.KeyPermanentlyInvalidatedException | IllegalArgumentException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static final class Gone extends Exception {}

    private static String open(String encoded) throws Exception {
        if (encoded == null || encoded.isEmpty()) return null;
        int sep = encoded.indexOf(':');
        if (sep <= 0) return null;
        byte[] iv = Base64.decode(encoded.substring(0, sep), Base64.NO_WRAP);
        byte[] ct = Base64.decode(encoded.substring(sep + 1), Base64.NO_WRAP);
        SecretKey secretKey = existingKey();
        if (secretKey == null) throw new Gone();
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(128, iv));
        String out = new String(cipher.doFinal(ct), StandardCharsets.UTF_8).trim();
        return out.isEmpty() ? null : out;
    }

    /** The time of the last message seen in each room on this phone, by server and room. */
    private static final String SEEN = "room_seen";

    /** The server and the room as one key. */
    static String place(String server, String slug) { return RoomTalkCore.normalizeBaseUrl(server) + " " + slug.trim(); }

    /** Empty when the room was never opened on this phone. */
    static String seen(Context c, String server, String slug) {
        return c.getSharedPreferences(SEEN, Context.MODE_PRIVATE).getString(place(server, slug), "");
    }

    /** Everything up to this time was on the screen. It only goes forward. */
    static void saveSeen(Context c, String server, String slug, String createdAt) {
        if (createdAt.isEmpty()) return;
        String was = seen(c, server, slug);
        if (!was.isEmpty() && !RoomTalkCore.before(was, createdAt)) return;
        c.getSharedPreferences(SEEN, Context.MODE_PRIVATE).edit().putString(place(server, slug), createdAt).apply();
    }

    private static SecretKey existingKey() throws Exception {
        KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
        ks.load(null);
        KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
        return entry instanceof KeyStore.SecretKeyEntry ? ((KeyStore.SecretKeyEntry) entry).getSecretKey() : null;
    }

    private static SecretKey getOrCreateKey() throws Exception {
        SecretKey have = existingKey();
        if (have != null) return have;
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        kg.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }
}
