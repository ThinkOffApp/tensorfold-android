package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Photos and files in a room (24 Dec 2026: "we need attach in LF rooms"): Android's own picker, a strip of what
 * was picked above the message box, the upload to the user's own Rooms server, and the pictures in the messages.
 * The picked files are copied into the app's cache and deleted once sent or removed.
 */
final class RoomAttach {
    static final int PHOTOS = 5201, FILES = 5202;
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
        new AlertDialog.Builder(activity).setTitle("Attach")
                .setItems(new String[]{"Photo or video", "File"}, (d, which) -> open(which == 0)).show();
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
        final int my = epoch;
        for (int i = 0; i < picked.size() && i < free; i++) {
            final Uri uri = picked.get(i);
            copying++;
            WORK.execute(() -> {
                Item item = null;
                String problem = null;
                try { item = copy(uri); }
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
        redraw();
        return true;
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
            if (item.mime.startsWith("image/")) {
                if (item.mime.matches("image/(?:heic|heif)(?:-sequence)?")) toJpeg(item);   // browsers cannot show these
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
        item.name = item.name.replaceFirst("(?i)\\.hei[cf]$", "") + ".jpg";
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
        for (Item i : items) i.file.delete();
        items.clear();
        redraw();
    }

    /** Copies left behind when the app was closed half way. */
    static void sweep(Activity activity) {
        final File dir = new File(activity.getCacheDir(), "room-attach");
        final long old = System.currentTimeMillis() - 24 * 3600_000L;
        WORK.execute(() -> {
            File[] left = dir.listFiles();
            if (left != null) for (File f : left) if (f.lastModified() < old) f.delete();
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

    /** What came with a message: the picture itself when it is on the user's own server, else something to tap. Null: nothing. */
    static View shown(Activity activity, String base, RoomTalkCore.Message m, Bitmap own, Runnable loaded) {
        float density = activity.getResources().getDisplayMetrics().density;
        if (web(m.imageUrl) && sameHost(base, m.imageUrl)) {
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
                fetch(activity, base, m.imageUrl, (int) (320 * density), got -> {
                    frame.removeAllViews();
                    if (got != null) p.setImageBitmap(got);
                    frame.addView(got != null ? p : link(activity, PICTURE, m.imageUrl));
                    loaded.run();
                });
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
