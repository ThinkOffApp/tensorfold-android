package com.thinkoff.tensorfold;

import android.content.Context;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.json.JSONException;
import org.json.JSONObject;

/** Portable chat package. KV is an optional, versioned performance snapshot; messages remain authoritative. */
final class ChatArchive {
    static final int VERSION = 1;
    private static final String MANIFEST = "manifest.json";
    private static final String KV = "active-kv.bin";
    private static final long MANIFEST_LIMIT = 128L * 1024 * 1024;
    private static final long KV_LIMIT = 32L * 1024 * 1024 * 1024;

    static final class Imported {
        final JSONObject chat;
        final String modelId, modelRevision;
        final int kvFormat;
        final File kv;
        Imported(JSONObject chat, String modelId, String modelRevision, int kvFormat, File kv) {
            this.chat = chat;
            this.modelId = modelId;
            this.modelRevision = modelRevision;
            this.kvFormat = kvFormat;
            this.kv = kv;
        }
    }

    private ChatArchive() {}

    static String modelRevision(Context context, String modelId) {
        ModelSpec model = ModelSpec.byId(modelId);
        if (model == null) return "";
        try { return ModelList.manifest(context, model).revision; }
        catch (Exception unavailable) { return ""; }
    }

    static boolean kvCompatible(Context context, JSONObject chat, String modelId, String revision, int kvFormat) {
        return kvFormat == EngineBridge.KV_FORMAT_VERSION && revision != null && !revision.isEmpty()
                && modelId.equals(chat.optString("request_model_id"))
                && revision.equals(modelRevision(context, modelId));
    }

    static void write(OutputStream destination, JSONObject chat, String modelId, String revision, File kv)
            throws IOException, JSONException {
        boolean includeKv = kv != null && kv.isFile() && kv.length() > 0;
        JSONObject manifest = new JSONObject()
                .put("format", "tensorfold-chat")
                .put("schema", VERSION)
                .put("source_app", BuildConfig.VERSION_NAME)
                .put("thread_id", chat.optString("id"))
                .put("model_id", modelId == null ? "" : modelId)
                .put("model_revision", revision == null ? "" : revision)
                .put("kv_format", includeKv ? EngineBridge.KV_FORMAT_VERSION : 0)
                .put("active_kv", includeKv)
                .put("kv_bytes", includeKv ? kv.length() : 0)
                .put("chat", chat);
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(destination))) {
            zip.setLevel(Deflater.BEST_SPEED);
            zip.putNextEntry(new ZipEntry(MANIFEST));
            zip.write(manifest.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
            if (includeKv) {
                zip.putNextEntry(new ZipEntry(KV));
                try (InputStream in = new BufferedInputStream(new FileInputStream(kv))) {
                    copy(in, zip, KV_LIMIT);
                }
                zip.closeEntry();
            }
        }
    }

    static Imported read(InputStream source, File tempDirectory) throws IOException, JSONException {
        byte[] manifestBytes = null;
        File kv = null;
        long kvBytes = 0;
        long kvLimit = Math.min(KV_LIMIT, Math.max(0, tempDirectory.getUsableSpace() - 64L * 1024 * 1024));
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(source))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (MANIFEST.equals(entry.getName())) {
                    if (manifestBytes != null) throw new IOException("Archive has duplicate manifests");
                    manifestBytes = readLimited(zip, MANIFEST_LIMIT);
                } else if (KV.equals(entry.getName())) {
                    if (kv != null) throw new IOException("Archive has duplicate KV snapshots");
                    kv = File.createTempFile("chat-import-", ".kv", tempDirectory);
                    try (FileOutputStream out = new FileOutputStream(kv)) {
                        kvBytes = copy(zip, out, kvLimit);
                        out.getFD().sync();
                    }
                } else {
                    throw new IOException("Unsupported archive entry: " + entry.getName());
                }
                zip.closeEntry();
            }
        } catch (IOException failure) {
            if (kv != null) kv.delete();
            throw failure;
        }
        if (manifestBytes == null) {
            if (kv != null) kv.delete();
            throw new IOException("Chat archive has no manifest");
        }
        try {
            JSONObject manifest = new JSONObject(new String(manifestBytes, java.nio.charset.StandardCharsets.UTF_8));
            if (!"tensorfold-chat".equals(manifest.optString("format")) || manifest.optInt("schema", -1) != VERSION)
                throw new IOException("Unsupported chat archive format");
            JSONObject chat = manifest.optJSONObject("chat");
            if (chat == null || chat.optJSONArray("history") == null || chat.optJSONArray("bubbles") == null)
                throw new IOException("Chat archive is missing its conversation");
            boolean expectedKv = manifest.optBoolean("active_kv", false);
            if (expectedKv != (kv != null) || (kv != null && kvBytes != manifest.optLong("kv_bytes", -1)))
                throw new IOException("KV checkpoint length does not match the manifest");
            return new Imported(chat, manifest.optString("model_id"), manifest.optString("model_revision"),
                    manifest.optInt("kv_format", 0), kv);
        } catch (IOException | JSONException | RuntimeException failure) {
            if (kv != null) kv.delete();
            throw failure;
        }
    }

    private static byte[] readLimited(InputStream in, long max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out, max);
        return out.toByteArray();
    }

    private static long copy(InputStream in, OutputStream out, long max) throws IOException {
        byte[] buffer = new byte[1024 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (total > max - n) throw new IOException("Chat archive entry exceeds available storage");
            out.write(buffer, 0, n);
            total += n;
        }
        return total;
    }
}
