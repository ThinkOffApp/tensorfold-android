package com.thinkoff.tensorfold;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Shares Canvas pages read-only from cache/share/ and grants read/write access to one temporary prompt draft in
 * cache/prompt-edit/. Access is limited to the URI granted by the launching intent; the provider is not exported.
 * The same job as androidx FileProvider, without adding a library to an app that has none.
 * URIs look like content://<package>.share/<folder>/<name>.html.
 *
 * The other way round for "Take a photo" in a room: the camera app writes its photo into a file that this app made in
 * the cache folder room-photo/, and only that one it was granted.
 */
public final class ShareProvider extends ContentProvider {
    static String authority(Context c) {
        return c.getPackageName() + ".share";
    }

    /** The folder shared files are written to. */
    static File folder(Context c) {
        return new File(c.getCacheDir(), "share");
    }

    /** Creates a short-lived writable prompt draft for an editor app selected by the user. */
    static Uri createPromptDraft(Context c, String body) throws IOException {
        File dir = new File(c.getCacheDir(), "prompt-edit");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Could not create prompt draft folder");
        File file = new File(dir, UUID.randomUUID() + ".txt");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
            out.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return new Uri.Builder().scheme("content").authority(authority(c))
                .appendPath("prompt-edit").appendPath(file.getName()).build();
    }

    static File promptFile(Context c, Uri uri) throws IOException {
        List<String> parts = uri.getPathSegments();
        if (!"content".equals(uri.getScheme()) || !authority(c).equals(uri.getAuthority())
                || parts.size() != 2 || !"prompt-edit".equals(parts.get(0)))
            throw new IOException("Invalid prompt draft URI");
        File root = new File(c.getCacheDir(), "prompt-edit").getCanonicalFile();
        File file = new File(root, parts.get(1)).getCanonicalFile();
        if (!root.equals(file.getParentFile()) || !file.isFile()) throw new IOException("Prompt draft is missing");
        return file;
    }

    static void deletePromptDraft(Context c, Uri uri) {
        try { promptFile(c, uri).delete(); } catch (Exception ignored) {}
    }

    /** The folder the camera app's photos come to. */
    static File photos(Context c) {
        return new File(c.getCacheDir(), PHOTOS);
    }

    private static final String PHOTOS = "room-photo";

    static void clearOld(File root) {
        File[] old = root.listFiles();
        if (old != null) {   // files shared more than a day ago are no longer needed
            long cutoff = System.currentTimeMillis() - 24L * 3600 * 1000;
            for (File dir : old) {
                if (dir.lastModified() >= cutoff) continue;
                File[] inside = dir.listFiles();
                if (inside != null) for (File f : inside) f.delete();
                dir.delete();
            }
        }
    }

    static Uri uriFor(Context c, File file) {
        File dir = file.getParentFile();
        return new Uri.Builder().scheme("content").authority(authority(c))
                .appendPath(dir == null ? "" : dir.getName()).appendPath(file.getName()).build();
    }

    /** Resolves one file below share/ or prompt-edit/; paths cannot escape either app-private folder. */
    private File fileFor(Uri uri) {
        Context c = getContext();
        if (c == null) return null;
        List<String> parts = uri.getPathSegments();
        if (parts.size() != 2) return null;
        for (String p : parts) if (p.isEmpty() || p.equals(".") || p.equals("..") || p.contains("/")) return null;
        try {
            if (parts.get(0).equals(PHOTOS)) {
                File dir = photos(c).getCanonicalFile(), f = new File(dir, parts.get(1)).getCanonicalFile();
                return dir.equals(f.getParentFile()) && f.isFile() ? f : null;
            }
            File root = ("prompt-edit".equals(parts.get(0)) ? c.getCacheDir() : folder(c)).getCanonicalFile();
            File f = new File(new File(root, parts.get(0)), parts.get(1)).getCanonicalFile();
            File parent = f.getParentFile();
            if (parent == null || !root.equals(parent.getParentFile())) return null;
            return f.isFile() ? f : null;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        String path = uri.getPath();
        if (path == null) return "text/html";
        if (path.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (path.endsWith(".jpg")) return "image/jpeg";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".wav")) return "audio/x-wav";
        if (path.endsWith(".zip")) return "application/zip";
        return path.endsWith(".txt") ? "text/plain" : "text/html";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = fileFor(uri);
        if (f == null) throw new FileNotFoundException(uri.toString());
        if ("r".equals(mode)) return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        if (!uri.getPathSegments().isEmpty() && PHOTOS.equals(uri.getPathSegments().get(0)))
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
        if (!"prompt-edit".equals(uri.getPathSegments().get(0)))
            throw new FileNotFoundException("read only");
        int flags;
        switch (mode) {
            case "w":
            case "wt":
                flags = ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_TRUNCATE;
                break;
            case "wa":
                flags = ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_APPEND;
                break;
            case "rw":
                flags = ParcelFileDescriptor.MODE_READ_WRITE;
                break;
            case "rwt":
                flags = ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_TRUNCATE;
                break;
            default:
                throw new FileNotFoundException("Unsupported mode");
        }
        return ParcelFileDescriptor.open(f, flags);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = fileFor(uri);
        if (f == null) return null;
        String[] cols = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        java.util.ArrayList<String> names = new java.util.ArrayList<>();
        java.util.ArrayList<Object> values = new java.util.ArrayList<>();
        for (String col : cols) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                names.add(col);
                values.add(f.getName());
            } else if (OpenableColumns.SIZE.equals(col)) {
                names.add(col);
                values.add(f.length());
            }
        }
        MatrixCursor cursor = new MatrixCursor(names.toArray(new String[0]), 1);
        cursor.addRow(values.toArray());
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }
}
