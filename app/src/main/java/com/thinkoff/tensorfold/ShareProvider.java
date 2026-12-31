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

/**
 * Hands a shared Canvas page to the app the user picks in the share sheet: read only, one file at a time, only from
 * the app's cache folder share/, and only to an app the share intent granted it to (the provider is not exported).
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

    /** The file a URI names, or null for anything outside share/ (two path parts, no way out of the folder). */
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
            File root = folder(c).getCanonicalFile();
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
        if (uri.getPath() != null && uri.getPath().endsWith(".png")) return "image/png";
        if (uri.getPath() != null && uri.getPath().endsWith(".wav")) return "audio/x-wav";
        return uri.getPath() != null && uri.getPath().endsWith(".jpg") ? "image/jpeg" : "text/html";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        boolean photo = !uri.getPathSegments().isEmpty() && uri.getPathSegments().get(0).equals(PHOTOS);
        if (!"r".equals(mode) && !photo) throw new FileNotFoundException("read only");
        File f = fileFor(uri);
        if (f == null) throw new FileNotFoundException(uri.toString());
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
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
