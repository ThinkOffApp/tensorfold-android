package com.thinkoff.tensorfold;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Photos and files in a room (24 Dec 2026: "we need attach in LF rooms"): Android's own picker, a strip of what
 * was picked above the message box, the upload to the user's own Rooms server, and the pictures in the messages.
 * The picked files are copied into the app's cache and deleted once sent or removed. "Take a photo" opens the phone's
 * own camera app. A picture goes without the place where it was taken (RoomPhotoCore).
 */
final class RoomAttach {
    static final int PHOTOS = 5201, FILES = 5202, CAMERA = 5203, CAMERA_ALLOWED = 5204;
    /** The server's own limit. */
    static final long MAX_BYTES = 200L * 1024 * 1024;
    static final int MAX_ITEMS = 10;
    private static final long MAX_PICTURE = 30L * 1024 * 1024;

    static final class Item {
        File file;
        String name, mime;
        Bitmap thumb;
        /** What was said with it, fixed at the first try: the server keeps the first one it got under this mark. */
        String words;
        /** The message it answers, fixed with the words. */
        RoomTalkCore.Reply reply;
        /** The same for every try, so a lost answer does not store it twice. */
        final String once = UUID.randomUUID().toString();
    }

    private static final LruCache<String, Bitmap> PICTURES = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getAllocationByteCount(); }
    };
    private static final ExecutorService WORK = Executors.newFixedThreadPool(2);

    private final Activity activity;
    private final Runnable changed;
    private final java.util.function.Consumer<String> say;
    /** Gets an unsent file that was taken away, for its words. */
    private final java.util.function.Consumer<Item> giveBack;
    private final List<Item> items = new ArrayList<>();
    private final HorizontalScrollView strip;
    private final LinearLayout row;
    /** Goes up when the room changes: a copy still running for the old room is thrown away. */
    private int epoch;
    private int copying;
    /** The room the picker was opened for. */
    private int pickedFor = -1;
    /** The empty file the camera app was given; null when it is not open. */
    private File photo;

    RoomAttach(Activity activity, Runnable changed, java.util.function.Consumer<String> say, java.util.function.Consumer<Item> giveBack) {
        this.giveBack = giveBack;
        this.activity = activity;
        this.changed = changed;
        this.say = say;
        strip = new HorizontalScrollView(activity);
        strip.setHorizontalScrollBarEnabled(false);
        row = new LinearLayout(activity);
        row.setPadding(0, 0, 0, dp(6));
        strip.addView(row);
        strip.setVisibility(View.GONE);
    }

    View strip() { return strip; }
    boolean any() { return !items.isEmpty(); }
    boolean copying() { return copying > 0; }

    void choose() {
        boolean camera = activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
                && new Intent(MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(activity.getPackageManager()) != null;
        String[] ways = camera ? new String[]{"Take a photo", "Photo or video", "File"} : new String[]{"Photo or video", "File"};
        new AlertDialog.Builder(activity).setTitle("Attach").setItems(ways, (d, which) -> {
            if (camera && which == 0) takePhoto();
            else open(which == ways.length - 2);
        }).show();
    }

    /** The app has the camera permission for its own QR scanner, so Android asks for it before the camera app too. */
    private void takePhoto() {
        if (items.size() + copying >= MAX_ITEMS) {
            say.accept("At most " + MAX_ITEMS + " at a time.");
            return;
        }
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_ALLOWED);
            return;
        }
        dropPhoto();
        File dir = ShareProvider.photos(activity);
        dir.mkdirs();
        File f = new File(dir, "photo-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".jpg");
        try {
            f.createNewFile();
            Uri to = ShareProvider.uriFor(activity, f);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, to)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri("", to));
            photo = f;
            pickedFor = epoch;
            activity.startActivityForResult(i, CAMERA);
        } catch (java.io.IOException | android.content.ActivityNotFoundException | SecurityException e) {
            photo = f;
            dropPhoto();
            say.accept("The camera could not be opened.");
        }
    }

    void onPermissionResult(int code, int[] results, boolean inRoom) {
        if (code != CAMERA_ALLOWED || results.length == 0 || !inRoom) return;   // no result: the question was closed
        if (results[0] == PackageManager.PERMISSION_GRANTED) takePhoto();
        else say.accept("The camera is off. Allow it in Android's settings.");
    }

    private void dropPhoto() {
        if (photo != null) photo.delete();
        photo = null;
    }

    /** Android often closes an app while the camera is open: the photo still comes back to the room it was taken for. */
    void save(Bundle out) { if (photo != null) out.putString("room_photo", photo.getName()); }

    void restore(Bundle b, boolean inRoom) {
        String name = b.getString("room_photo");
        if (name == null) return;
        photo = new File(ShareProvider.photos(activity), name);
        pickedFor = inRoom ? epoch : -1;
    }

    private void photoTaken(boolean ok, boolean inRoom) {
        File f = photo;
        photo = null;
        if (f == null) return;
        try { activity.revokeUriPermission(ShareProvider.uriFor(activity, f), Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (RuntimeException ignored) { }
        if (ok && inRoom && pickedFor == epoch && f.length() > 0) {
            add(() -> taken(f));
            redraw();
            return;
        }
        f.delete();
        if (ok) say.accept(!inRoom || pickedFor != epoch ? "The room was closed or changed. Take the photo again." : "The camera gave no photo.");
    }

    /** The photo no larger than this app sends any, and with nothing but the picture in it. */
    private Item taken(File f) throws Exception {
        Item item = new Item();
        item.name = f.getName();
        item.mime = "image/jpeg";
        item.file = f;
        boolean done = false;
        try {
            File dir = new File(activity.getCacheDir(), "room-attach");
            dir.mkdirs();
            File to = File.createTempFile("attach", null, dir);
            if (!f.renameTo(to)) {
                to.delete();
                throw new java.io.IOException("not moved");
            }
            item.file = to;
            toJpeg(item);
            item.thumb = decode(item.file, dp(260));
            done = true;
            return item;
        } finally {
            if (!done) item.file.delete();
        }
    }

    private void open(boolean photos) {
        Intent i;
        if (photos && Build.VERSION.SDK_INT >= 33) {
            i = new Intent(MediaStore.ACTION_PICK_IMAGES).putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MAX_ITEMS);
        } else {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            if (photos) i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        }
        pickedFor = epoch;
        try {
            activity.startActivityForResult(i, photos ? PHOTOS : FILES);
        } catch (android.content.ActivityNotFoundException e) {
            say.accept("This phone has no app to pick files with.");
        }
    }

    /** True when the answer was for this picker. */
    boolean onActivityResult(int request, int result, Intent data, boolean inRoom) {
        if (request == CAMERA) {
            photoTaken(result == Activity.RESULT_OK, inRoom);
            return true;
        }
        if (request != PHOTOS && request != FILES) return false;
        if (result != Activity.RESULT_OK || data == null) return true;
        if (!inRoom || pickedFor != epoch) {
            say.accept("The room was closed or changed. Attach again.");
            return true;
        }
        List<Uri> picked = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) picked.add(clip.getItemAt(i).getUri());
        else if (data.getData() != null) picked.add(data.getData());
        int free = MAX_ITEMS - items.size() - copying;
        if (picked.size() > free) say.accept("At most " + MAX_ITEMS + " at a time.");
        for (int i = 0; i < picked.size() && i < free; i++) {
            final Uri uri = picked.get(i);
            add(() -> copy(uri));
        }
        redraw();
        return true;
    }

    private void add(java.util.concurrent.Callable<Item> get) {
        final int my = epoch;
        copying++;
        WORK.execute(() -> {
            Item item = null;
            String problem = null;
            try { item = get.call(); }
            catch (Exception | OutOfMemoryError e) { problem = e instanceof TooLarge ? e.getMessage() : "That file could not be read."; }
            final Item got = item;
            final String why = problem;
            activity.runOnUiThread(() -> {
                if (my != epoch || activity.isDestroyed()) {
                    if (got != null) got.file.delete();
                    return;
                }
                copying--;
                if (why != null) say.accept(why);
                else items.add(got);
                redraw();
            });
        });
    }

    private static final class TooLarge extends Exception {
        TooLarge() { super("That file is over 200 MB."); }
    }

    private Item copy(Uri uri) throws Exception {
        Item item = new Item();
        String mime = activity.getContentResolver().getType(uri);
        item.mime = mime == null || !mime.matches("[\\w.+-]+/[\\w.+-]+") ? "application/octet-stream" : mime;
        try (Cursor c = activity.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) item.name = c.getString(0);
        } catch (RuntimeException ignored) {
        }
        if (item.name == null || item.name.trim().isEmpty()) {
            String end = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(item.mime);
            item.name = "file" + (end == null ? "" : "." + end);
        }
        File dir = new File(activity.getCacheDir(), "room-attach");
        dir.mkdirs();
        item.file = File.createTempFile("attach", null, dir);
        boolean done = false;
        try {
            try (InputStream in = activity.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(item.file)) {
                if (in == null) throw new java.io.IOException("no stream");
                byte[] buf = new byte[1 << 16];
                long total = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    if ((total += n) > MAX_BYTES) throw new TooLarge();
                    out.write(buf, 0, n);
                }
            }
            byte[] first = first(item.file);
            String kind = RoomPhotoCore.kind(first);
            // Some apps do not tell that a file is a picture, or say something else.
            if (kind != null && !item.mime.startsWith("image/")) item.mime = kind;
            if (item.mime.startsWith("image/")) {
                if (item.mime.matches("image/(?:heic|heif)(?:-sequence)?")) toJpeg(item);   // browsers cannot show these
                else withoutPlace(item, first);
                try { item.thumb = decode(item.file, dp(260)); } catch (Exception ignored) { }
            }
            done = true;
            return item;
        } finally {
            if (!done) item.file.delete();
        }
    }

    private void toJpeg(Item item) throws Exception {
        Bitmap b = decode(item.file, 4096);
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(item.file))) { b.compress(Bitmap.CompressFormat.JPEG, 90, out); }
        item.mime = "image/jpeg";
        item.name = item.name.replaceFirst("(?i)\\.(?:hei[cf]|avif|png|webp|dng|tiff?|jpe?g)$", "") + ".jpg";
    }

    /** A picture says where it was taken: that stays on this phone. Written anew only when it cannot be cut out. */
    private void withoutPlace(Item item, byte[] first) throws Exception {
        if (RoomPhotoCore.isJpeg(first)) {
            File clean = new File(item.file.getPath() + ".clean");
            try {
                try (InputStream in = new FileInputStream(item.file); OutputStream out = new FileOutputStream(clean)) { RoomPhotoCore.clean(in, out); }
                if (clean.renameTo(item.file)) return;
            } catch (java.io.IOException e) {
                // Not made as others are.
            } finally { clean.delete(); }
            toJpeg(item);
        } else if (hasPlace(item.file)) toJpeg(item);
    }

    private static byte[] first(File f) throws java.io.IOException {
        byte[] b = new byte[RoomPhotoCore.FIRST];
        try (InputStream in = new FileInputStream(f)) { return java.util.Arrays.copyOf(b, Math.max(0, in.read(b))); }
    }

    private static boolean hasPlace(File f) {
        try { return new android.media.ExifInterface(f.getPath()).getLatLong(new float[2]); }
        catch (java.io.IOException | RuntimeException e) { return false; }
    }

    /** Turned the right way up, no side longer than `most`. */
    private static Bitmap decode(File f, int most) throws Exception {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (d, info, s) -> {
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w = info.getSize().getWidth(), h = info.getSize().getHeight(), side = Math.max(w, h);
            if (side > most) d.setTargetSize(Math.max(1, (int) ((long) w * most / side)), Math.max(1, (int) ((long) h * most / side)));
        });
    }

    /** Hands over what was picked and empties the strip. */
    List<Item> take() {
        List<Item> all = new ArrayList<>(items);
        items.clear();
        redraw();
        return all;
    }

    /** The room shows it, so it was stored although its answer was lost. */
    void arrived(String once) {
        for (Item i : items) if (i.once.equals(once)) {
            items.remove(i);
            i.file.delete();
            redraw();
            return;
        }
    }

    /** Puts back what could not be sent. */
    void putBack(List<Item> unsent) {
        items.addAll(0, unsent);
        redraw();
    }

    /** Another room, or none: nothing picked for this one goes there. */
    void clear() {
        epoch++;
        copying = 0;
        dropPhoto();
        for (Item i : items) i.file.delete();
        items.clear();
        redraw();
    }

    /** Copies left behind when the app was closed half way. */
    static void sweep(Activity activity) {
        final File[] dirs = {new File(activity.getCacheDir(), "room-attach"), ShareProvider.photos(activity)};
        final long old = System.currentTimeMillis() - 24 * 3600_000L;
        WORK.execute(() -> {
            for (File dir : dirs) {
                File[] left = dir.listFiles();
                if (left != null) for (File f : left) if (f.lastModified() < old) f.delete();
            }
        });
    }

    private void redraw() {
        row.removeAllViews();
        for (Item item : items) row.addView(chip(item));
        if (copying > 0) row.addView(label("Getting " + (copying == 1 ? "the file" : copying + " files") + "\u2026"));
        strip.setVisibility(items.isEmpty() && copying == 0 ? View.GONE : View.VISIBLE);
        changed.run();
    }

    private View chip(Item item) {
        LinearLayout c = new LinearLayout(activity);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(6), dp(4), dp(4), dp(4));
        c.setBackground(box());
        if (item.thumb != null) {
            ImageView p = new ImageView(activity);
            p.setImageBitmap(item.thumb);
            p.setScaleType(ImageView.ScaleType.CENTER_CROP);
            c.addView(p, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        TextView n = label(item.words == null || item.words.isEmpty() ? item.name : item.name + " \u00B7 " + item.words);
        n.setMaxWidth(dp(150));
        c.addView(n);
        TextView x = label("\u2715");
        x.setContentDescription("Remove " + item.name);
        x.setMinWidth(dp(40));
        x.setMinHeight(dp(40));
        x.setGravity(Gravity.CENTER);
        x.setOnClickListener(v -> {
            if (!items.remove(item)) return;
            item.file.delete();
            redraw();
            if (item.words != null) giveBack.accept(item);
        });
        c.addView(x);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView label(String s) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(13);
        t.setTextColor(0xFFD4A5E9);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        return t;
    }

    private static GradientDrawable box(int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF14121C);
        g.setCornerRadius(radius);
        g.setStroke(1, 0x40FFFFFF);
        return g;
    }

    private GradientDrawable box() { return box(dp(12)); }

    /** Sends one file to the user's own server; its answer names the address. Not on the main thread. */
    static JSONObject upload(String base, String key, Item item) throws Exception {
        HostedCore.homeOnly(base, key, BuildConfig.COMMUNITY_URL);
        String mark = "LocalFrontier-" + UUID.randomUUID();
        String name = item.name.replaceAll("[\"\\\\\\p{Cntrl}]", "_");
        byte[] head = ("--" + mark + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name + "\"\r\nContent-Type: "
                + item.mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + mark + "--\r\n").getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c = (HttpURLConnection) new URL(RoomTalkCore.normalizeBaseUrl(base) + "/api/v1/upload").openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(120_000);
        c.setInstanceFollowRedirects(false);   // the key must never follow a redirect to another host
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("X-API-Key", key);
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + mark);
        c.setFixedLengthStreamingMode(head.length + item.file.length() + tail.length);
        // Writing has no time limit of its own: on a dead connection (a tunnel) it would hang for many minutes.
        final java.util.concurrent.atomic.AtomicLong moved = new java.util.concurrent.atomic.AtomicLong(System.nanoTime());
        final java.util.concurrent.atomic.AtomicBoolean stuck = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.Timer watch = new java.util.Timer("room-upload-watch", true);
        watch.schedule(new java.util.TimerTask() {
            @Override public void run() {
                if (System.nanoTime() - moved.get() < 30_000_000_000L) return;
                stuck.set(true);
                cancel();
                c.disconnect();
            }
        }, 5000, 5000);
        try (OutputStream o = c.getOutputStream(); InputStream in = new FileInputStream(item.file)) {
            o.write(head);
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) {
                o.write(buf, 0, n);
                moved.set(System.nanoTime());
            }
            o.write(tail);
        } catch (java.io.IOException e) {
            c.disconnect();
            throw stuck.get() ? new Exception("the connection stopped") : e;
        } finally { watch.cancel(); }
        return new JSONObject(RoomsScreen.read(c));
    }

    /**
     * What came with a message: the picture itself when it is on the user's own server, else something to tap. Null:
     * nothing. {@code loaded} gets the change to the screen when a picture has come. {@code tap}: pictures too only on a tap.
     */
    static View shown(Activity activity, String base, RoomTalkCore.Message m, Bitmap own, boolean tap, java.util.function.Consumer<Runnable> loaded) {
        float density = activity.getResources().getDisplayMetrics().density;
        if (!tap && web(m.imageUrl) && sameHost(base, m.imageUrl)) {
            android.widget.FrameLayout frame = new android.widget.FrameLayout(activity);
            ImageView p = new ImageView(activity);
            p.setAdjustViewBounds(true);
            p.setMaxWidth((int) (260 * density));
            p.setMaxHeight((int) (320 * density));
            p.setMinimumHeight((int) (48 * density));
            p.setContentDescription("Picture. Tap to open.");
            p.setOnClickListener(v -> view(activity, m.imageUrl));
            Bitmap ready = own != null ? own : PICTURES.get(m.imageUrl);
            if (ready != null) {
                p.setImageBitmap(ready);
                frame.addView(p);
            } else {
                frame.addView(link(activity, "Loading picture\u2026", m.imageUrl));
                fetch(activity, base, m.imageUrl, (int) (320 * density), got -> loaded.accept(() -> {
                    frame.removeAllViews();
                    if (got != null) p.setImageBitmap(got);
                    frame.addView(got != null ? p : link(activity, PICTURE, m.imageUrl));
                }));
            }
            return frame;
        }
        String url = !m.imageUrl.isEmpty() ? m.imageUrl : !m.fileUrl.isEmpty() ? m.fileUrl : m.audioUrl;
        if (!web(url)) return null;
        return link(activity, !m.imageUrl.isEmpty() ? PICTURE : !m.fileUrl.isEmpty()
                ? "\uD83D\uDCCE " + (m.fileName.isEmpty() ? "Open file" : m.fileName) : "\uD83C\uDFA7 Play sound", url);
    }

    private static final String PICTURE = "\uD83D\uDDBC\uFE0F Open picture";

    private static View link(Activity activity, String words, String url) {
        TextView t = new TextView(activity);
        t.setText(words);
        t.setTextSize(14);
        t.setTextColor(0xFFD4A5E9);
        int pad = (int) (12 * activity.getResources().getDisplayMetrics().density);
        t.setPadding(pad, pad, pad, pad);
        t.setBackground(box(pad));
        t.setOnClickListener(v -> view(activity, url));
        return t;
    }

    static boolean web(String url) { return url != null && url.matches("(?i)https?://.+"); }

    /** Pictures load by themselves only from the server the phone is connected to, so nobody else learns who reads. */
    static boolean sameHost(String base, String url) {
        try {
            String a = new java.net.URI(RoomTalkCore.normalizeBaseUrl(base)).getHost(), b = new java.net.URI(url).getHost();
            if (a == null || b == null) return false;
            a = a.toLowerCase(java.util.Locale.ROOT);
            b = b.toLowerCase(java.util.Locale.ROOT);
            // The same computer by its short name and by its full Tailscale name.
            String longer = a.length() > b.length() ? a : b, shorter = longer == a ? b : a;
            return a.equals(b) || shorter.indexOf('.') < 0 && longer.endsWith(".ts.net") && longer.startsWith(shorter + ".");
        } catch (Exception e) {
            return false;
        }
    }

    static void view(Activity activity, String url) {
        try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (RuntimeException e) { android.widget.Toast.makeText(activity, "No app can open this.", android.widget.Toast.LENGTH_SHORT).show(); }
    }

    /** A short name and a full one that look alike must also be the same computer. Not on the main thread. */
    private static boolean sameComputer(String base, String url) throws Exception {
        String a = new java.net.URI(RoomTalkCore.normalizeBaseUrl(base)).getHost(), b = new java.net.URI(url).getHost();
        if (a.equalsIgnoreCase(b)) return true;
        List<java.net.InetAddress> ours = java.util.Arrays.asList(java.net.InetAddress.getAllByName(a));
        for (java.net.InetAddress i : java.net.InetAddress.getAllByName(b)) if (ours.contains(i)) return true;
        return false;
    }

    private static void fetch(Activity activity, String base, String url, int side, java.util.function.Consumer<Bitmap> then) {
        WORK.execute(() -> {
            Bitmap b = null;
            File f = null;
            try {
                if (!sameComputer(base, url)) throw new java.io.IOException("another computer");
                f = File.createTempFile("room", null, activity.getCacheDir());
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(20_000);
                c.setInstanceFollowRedirects(false);
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(f)) {
                    if (c.getResponseCode() != 200) throw new java.io.IOException("HTTP " + c.getResponseCode());
                    byte[] buf = new byte[1 << 16];
                    long total = 0;
                    for (int n; (n = in.read(buf)) > 0; ) {
                        if ((total += n) > MAX_PICTURE) throw new java.io.IOException("too large");
                        out.write(buf, 0, n);
                    }
                } finally { c.disconnect(); }
                b = decode(f, side);
                PICTURES.put(url, b);
            } catch (Exception | OutOfMemoryError ignored) {
                // A link takes its place and opens it in the browser.
            } finally { if (f != null) f.delete(); }
            final Bitmap got = b;
            activity.runOnUiThread(() -> {
                if (!activity.isDestroyed()) then.accept(got);
            });
        });
    }

    private int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }
}
