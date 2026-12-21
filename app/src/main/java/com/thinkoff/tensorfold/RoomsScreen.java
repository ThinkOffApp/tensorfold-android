package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * LocalFrontier Rooms on the phone (19 Dec 2026): the small arrow at the top left opens the list of rooms;
 * tap a room and it opens in the chat screen itself (ChatActivity.enterRoom), with the same bubbles and message box. With no Rooms install connected, the arrow shows how to install one and takes
 * the phone link pasted from the install's "Add a phone" page (localfrontier-rooms://v1?base=&room=&key=).
 * The key is the one Room talk already keeps, encrypted with this phone's Keystore; it is never shown or logged.
 */
final class RoomsScreen {
    private static final int BG = 0xFF08080C, SURFACE = 0xFF15151E, BORDER = 0x17FFFFFF, LAVENDER = 0xFFE6B8FF,
            MUTED = 0xFF9A9AB0;
    private static final String OWNER_PREFS = "rooms_owner", OWNER_HANDLE = "handle";

    static boolean installed(Context c) {
        RoomTalkStore.Config cfg = RoomTalkStore.load(c);
        return cfg.serverUrl != null && !cfg.serverUrl.isEmpty() && RoomTalkStore.hasKey(c);
    }

    /** Saves a phone link's server and key, keeping Room talk's own name and switches as they were. */
    static void saveLink(Context c, RoomTalkCore.PhoneLink link) {
        RoomTalkStore.Config cfg = RoomTalkStore.load(c);
        String room = link.room != null && !link.room.isEmpty() ? link.room : cfg.roomSlug;
        RoomTalkStore.saveSettings(c, link.base, room, cfg.speakingName, cfg.otherPhonesCsv, cfg.talkEnabled, cfg.listenEnabled);
        RoomTalkStore.saveKey(c, link.key);
    }

    private final Activity activity;
    private final Dialog dialog;
    private final LinearLayout body;
    private final TextView title, back;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int epoch;

    private final RoomOpener opener;

    private RoomsScreen(Activity activity, RoomOpener opener) {
        this.activity = activity;
        this.opener = opener;
        dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(14), dp(12), dp(10));
        back = new TextView(activity);
        back.setText("‹");
        back.setTextSize(28);
        back.setTextColor(LAVENDER);
        back.setPadding(dp(8), 0, dp(14), dp(4));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> goBack());
        bar.addView(back);
        title = new TextView(activity);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        bar.addView(title);
        root.addView(bar);
        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        // Keep the title clear of the status bar and the message box above the navigation bar and keyboard
        // (Android 15 draws windows edge to edge, so the box was hidden behind the navigation bar).
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.ime() | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        dialog.setContentView(root);
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                goBack();
                return true;
            }
            return keyCode == android.view.KeyEvent.KEYCODE_BACK;
        });
        dialog.setOnDismissListener(d -> epoch++);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        }
    }

    /** The arrow's action: the rooms list, or how to install Rooms when none is connected. */
    static void open(Activity activity, RoomOpener opener) {
        RoomsScreen s = new RoomsScreen(activity, opener);
        if (installed(activity)) s.showList(); else s.showInstall(null);
        s.dialog.show();
    }

    /** From a scanned QR code or a tapped link: shows where it would connect and connects only on Connect. */
    static void openLink(Activity activity, String text, RoomOpener opener) {
        RoomsScreen s = new RoomsScreen(activity, opener);
        RoomTalkCore.PhoneLink link = RoomTalkCore.parsePhoneLink(text);
        if (link == null) s.showInstall("That code is not a LocalFrontier Rooms phone link.");
        else s.showConfirm(link);
        s.dialog.show();
    }

    private void showConfirm(RoomTalkCore.PhoneLink link) {
        epoch++;
        title.setText("Rooms");
        body.removeAllViews();
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(8), dp(20), dp(24));
        col.addView(text("Connect this phone to LocalFrontier Rooms?", 20, Color.WHITE, true));
        col.addView(text("Install: " + link.base + (link.room != null ? "\nRoom: " + link.room : "")
                + "\n\nThe phone will read and post in rooms there with the key from this code. Connect only to "
                + "your own install.", 15, MUTED, false));
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(0, dp(14), 0, 0);
        TextView connect = pill("Connect");
        connect.setOnClickListener(v -> {
            saveLink(activity, link);
            if (link.room != null) openRoomInChat(link.room, link.room); else showList();
        });
        TextView cancel = pill("Cancel");
        cancel.setOnClickListener(v -> dialog.dismiss());
        row.addView(connect);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(10), 0, 0, 0);
        row.addView(cancel, lp);
        col.addView(row);
        body.addView(col);
    }

    private void goBack() {
        dialog.dismiss();
    }

    private void showInstall(String problem) {
        epoch++;
        title.setText("Rooms");
        body.removeAllViews();
        ScrollView scroll = new ScrollView(activity);
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(8), dp(20), dp(24));
        col.addView(text("LocalFrontier Rooms", 20, Color.WHITE, true));
        col.addView(text("Private chat rooms for you, your phones and your AI agents, running on your own computer. "
                + "Nothing goes through a cloud service.", 15, MUTED, false));
        col.addView(text("Install", 16, Color.WHITE, true));
        col.addView(text("1. On a Mac or Linux computer with Docker, follow the install guide at groupmind.one. "
                + "The installer prints a setup code.\n"
                + "2. Open the address it shows, enter the setup code and pick a username and password.\n"
                + "3. Open Add a phone there and scan its QR code with this phone's camera, or copy the phone link "
                + "(it starts with localfrontier-rooms://) and paste it below.\n"
                + "The phone and the computer must be on the same Wi-Fi or Tailscale.", 15, MUTED, false));
        EditText field = new EditText(activity);
        field.setHint("localfrontier-rooms://v1?...");
        field.setHintTextColor(0x66FFFFFF);
        field.setTextColor(Color.WHITE);
        field.setTextSize(14);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_URI);
        field.setBackground(box(SURFACE));
        field.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.setMargins(0, dp(14), 0, dp(8));
        col.addView(field, flp);
        TextView error = text(problem == null ? "" : problem, 14, 0xFFFF8A80, false);
        LinearLayout row = new LinearLayout(activity);
        TextView paste = pill("Paste");
        paste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence clip = cm.getPrimaryClip().getItemAt(0).coerceToText(activity);
                if (clip != null) field.setText(clip.toString().trim());
            }
        });
        TextView connect = pill("Connect");
        connect.setOnClickListener(v -> {
            RoomTalkCore.PhoneLink link = RoomTalkCore.parsePhoneLink(field.getText().toString());
            if (link == null) { error.setText("Paste the whole phone link from Add a phone."); return; }
            saveLink(activity, link);
            showList();
        });
        row.addView(paste);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(dp(10), 0, 0, 0);
        row.addView(connect, clp);
        col.addView(row);
        col.addView(error);
        scroll.addView(col);
        body.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void showList() {
        final int my = ++epoch;
        title.setText("Rooms");
        body.removeAllViews();
        LinearLayout loading = new LinearLayout(activity);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setPadding(dp(14), dp(4), dp(14), dp(20));
        loading.addView(chatItem(), itemParams());
        TextView status = text("Loading rooms…", 15, MUTED, false);
        status.setPadding(dp(6), dp(8), dp(6), dp(8));
        loading.addView(status);
        body.addView(loading);
        RoomTalkStore.Config cfg = RoomTalkStore.load(activity);
        String key = cfg.agentKey;
        new Thread(() -> {
            String err = null;
            JSONArray rooms = null;
            try {
                rooms = new JSONObject(get(RoomTalkCore.normalizeBaseUrl(cfg.serverUrl) + "/api/v1/rooms", key))
                        .optJSONArray("rooms");
            } catch (Exception e) { err = describe(e); }
            final JSONArray list = rooms;
            final String problem = err;
            main.post(() -> {
                if (my != epoch) return;
                body.removeAllViews();
                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(dp(14), dp(4), dp(14), dp(20));
                col.addView(chatItem(), itemParams());
                TextView roomsHead = text("Rooms", 13, MUTED, true);
                roomsHead.setPadding(dp(6), dp(14), dp(6), dp(2));
                col.addView(roomsHead);
                if (problem != null) {
                    col.addView(text("Could not reach your Rooms install at " + cfg.serverUrl + ": " + problem
                            + "\nThe phone must be on the same Wi-Fi or Tailscale as the computer.", 15, 0xFFFF8A80, false));
                } else if (list == null || list.length() == 0) {
                    col.addView(text("This phone is not in any room yet. Add it to a room on your Rooms install.", 15, MUTED, false));
                } else {
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject r = list.optJSONObject(i);
                        if (r == null) continue;
                        String slug = r.optString("slug"), name = r.optString("name", slug);
                        TextView item = text(name.isEmpty() ? slug : name, 17, Color.WHITE, true);
                        item.setPadding(dp(16), dp(14), dp(16), dp(14));
                        item.setBackground(box(SURFACE));
                        item.setOnClickListener(v -> openRoomInChat(slug, name.isEmpty() ? slug : name));
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                        lp.setMargins(0, dp(6), 0, dp(6));
                        col.addView(item, lp);
                    }
                }
                TextView change = text("Connect another Rooms install", 14, LAVENDER, false);
                change.setPadding(dp(4), dp(16), dp(4), dp(8));
                change.setOnClickListener(v -> showInstall(null));
                col.addView(change);
                ScrollView scroll = new ScrollView(activity);
                scroll.addView(col);
                body.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
            });
        }, "rooms-list").start();
    }

    /** Where the room opens: the chat screen (ChatActivity.enterRoom). A null slug is the one-to-one model chat. */
    interface RoomOpener { void open(String slug, String name); }

    /** First in the list: back to the one-to-one chat with the model on this phone (19 Dec 2026). */
    private TextView chatItem() {
        TextView item = text("Chat with " + ModelSpec.current(activity).label, 17, Color.WHITE, true);
        item.setPadding(dp(16), dp(14), dp(16), dp(14));
        item.setBackground(box(SURFACE));
        item.setOnClickListener(v -> openRoomInChat(null, null));
        return item;
    }

    private LinearLayout.LayoutParams itemParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        return lp;
    }

    private void openRoomInChat(String slug, String name) {
        dialog.dismiss();
        opener.open(slug, name);
    }

    /** The room's latest messages, oldest first, read with this phone's key. */
    static List<RoomTalkCore.Message> fetchMessages(Context c, String slug) throws Exception {
        RoomTalkStore.Config cfg = RoomTalkStore.load(c);
        return RoomTalkCore.parseMessages(get(RoomTalkCore.messagesUrl(cfg.serverUrl, slug), cfg.agentKey));
    }

    /**
     * Posts what the person typed as the phone's owner (as_owner, see the server's lib/owner-phone.ts), so it shows
     * as them, not as the phone. Remembers the owner's handle from the reply to tell their own messages apart.
     * Returns the new message id.
     */
    static String postAsOwner(Context c, String slug, String text) throws Exception {
        RoomTalkStore.Config cfg = RoomTalkStore.load(c);
        JSONObject body = new JSONObject().put("room", slug).put("body", text).put("as_owner", true);
        JSONObject reply = new JSONObject(post(RoomTalkCore.postUrl(cfg.serverUrl), cfg.agentKey, body.toString()));
        String from = reply.optString("from", "");
        if (!from.isEmpty() && !from.equals("unknown")) {
            c.getSharedPreferences(OWNER_PREFS, Context.MODE_PRIVATE).edit()
                    .putString(OWNER_HANDLE + "_" + cfg.serverUrl, from).apply();
        }
        return reply.optString("id", null);
    }

    /** The owner's handle on the connected install, once the phone has posted there; null before. */
    static String ownerHandle(Context c) {
        RoomTalkStore.Config cfg = RoomTalkStore.load(c);
        return c.getSharedPreferences(OWNER_PREFS, Context.MODE_PRIVATE).getString(OWNER_HANDLE + "_" + cfg.serverUrl, null);
    }

    static String get(String url, String key) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);   // the key must never follow a redirect to another host
        c.setRequestProperty("X-API-Key", key);
        return read(c);
    }

    static String post(String url, String key, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("X-API-Key", key);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream o = c.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
        return read(c);
    }

    private static String read(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0 && out.size() < 4_000_000; ) out.write(buf, 0, n);
            in.close();
        }
        c.disconnect();
        if (code == 401 || code == 403) throw new Exception("this phone's key was refused");
        if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
        return out.toString("UTF-8");
    }

    static String describe(Exception e) {
        String m = e.getMessage();
        if (e instanceof java.net.UnknownHostException) return "the address was not found";
        if (e instanceof java.net.SocketTimeoutException || e instanceof java.net.ConnectException) return "no answer";
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(6), 0, dp(4));
        return t;
    }

    private TextView pill(String s) {
        TextView t = text(s, 14, LAVENDER, true);
        t.setPadding(dp(16), dp(9), dp(16), dp(9));
        t.setBackground(box(SURFACE));
        return t;
    }

    private GradientDrawable box(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(12));
        g.setStroke(1, BORDER);
        return g;
    }

    private int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }
}
