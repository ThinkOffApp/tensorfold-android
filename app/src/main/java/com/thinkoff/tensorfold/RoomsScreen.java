package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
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
import java.util.Map;

/**
 * LocalFrontier Rooms on the phone: the two bubbles at the top left open the list of rooms; tap a room and it opens in
 * the chat screen itself (ChatActivity.enterRoom), with the same messages and message box. With no Rooms install
 * connected, the page shows how to install one and takes the phone link pasted from the install's "Add a phone" page (localfrontier-rooms://v1?base=&room=&key=).
 * The key is the one Room talk already keeps, encrypted with this phone's Keystore; it is never shown or logged.
 */
final class RoomsScreen {
    private static final int BG = 0xFF08080C, SURFACE = 0xFF15151E, BORDER = 0x17FFFFFF, LAVENDER = 0xFFE6B8FF,
            MUTED = 0xFF9A9AB0;
    /** How to install Rooms on a computer (25 Dec 2026: "it does not say how to install rooms??"). */
    static final String GUIDE = "https://localfrontier.app/rooms";
    static final String OWNER_HANDLE = "handle", PHONE_HANDLE = "phone";
    private static final String OWNER_PREFS = "rooms_owner", REACTS_AS = "reacts_as_", GUESSED = "guessed";

    static boolean installed(Context c) {
        RoomTalkStore.Config cfg = RoomTalkStore.load(c);
        return cfg.serverUrl != null && !cfg.serverUrl.isEmpty() && RoomTalkStore.hasKey(c);
    }

    /** Another key can be another person's: what this phone learned about its owner goes. */
    static void forgetOwner(Context c) {
        KEPT.clear();
        c.getSharedPreferences(OWNER_PREFS, Context.MODE_PRIVATE).edit().clear().apply();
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
    /** The last messages in the rooms list on the screen. */
    private Peeks peeks;

    private final RoomOpener opener;

    // ---- The community (Community.java), only in a build that has its server ----

    /** On top of the page; it stays the same one while the page under it is drawn again. */
    private LinearLayout communityPart;
    private CommunityCard community;
    /** The page with nothing connected, and the page that connects an install (Back leads from it to the page before). */
    private boolean onStart, onInstall;
    private final Runnable communityChanged = this::communityChanged;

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
        body = new LinearLayout(activity) {
            @Override protected void onWindowVisibilityChanged(int visibility) {
                super.onWindowVisibilityChanged(visibility);
                // Back from another app: what is no longer fresh is read again, once.
                if (visibility == VISIBLE) main.post(() -> {
                    if (peeks != null) peeks.start();
                    showAlerts();   // Android's own page for notifications may have been the other app
                    if (community != null && Community.joined(activity)) community.show();
                });
            }
        };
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
        // Android 16 also closes a dialog on Back by itself, unless this comes first.
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
        dialog.setOnDismissListener(d -> {
            epoch++;
            Community.drop(communityChanged);
            if (shown == this) shown = null;
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        }
    }

    /** The page on the screen, or null. */
    private static RoomsScreen shown;

    private void show() {
        close(activity);   // a scanned code can come while the list is open: one page, not two
        shown = this;
        if (Community.on()) Community.watch(communityChanged);
        dialog.show();
    }

    /** The page of this screen goes: a tapped notification opens a room, or the screen itself ends. */
    static void close(Activity of) {
        if (Community.on()) Community.closeRooms(of);
        if (shown != null && shown.activity == of) shown.dialog.dismiss();
    }

    /** What the two bubbles at the top left do: the rooms list, or how to install Rooms when none is connected. */
    static void open(Activity activity, RoomOpener opener) {
        RoomsScreen s = new RoomsScreen(activity, opener);
        s.showHome();
        s.show();
    }

    private void showHome() {
        if (installed(activity)) showList();
        else if (Community.on()) showStart();
        else showInstall(null);
    }

    /** Nothing is connected yet: the community, and the way to the person's own Rooms. */
    private void showStart() {
        epoch++;
        inFleet = onInstall = false;
        onStart = true;
        title.setText("Rooms");
        body.removeAllViews();
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(4), dp(14), dp(20));
        col.addView(communityPart(false));
        if (!HostedStore.rooms(activity).isEmpty()) {
            col.addView(head("On this phone"));
            col.addView(chatItem(), itemParams());
        }
        TextView add = text(CommunityText.LOCAL_BUTTON, 17, LAVENDER, true);
        add.setGravity(Gravity.CENTER);
        add.setMinHeight(dp(52));
        add.setBackground(box(SURFACE));
        add.setOnClickListener(v -> showInstall(null));
        LinearLayout.LayoutParams lp = itemParams();
        lp.topMargin = dp(20);
        col.addView(add, lp);
        TextView under = text(CommunityText.LOCAL_UNDER, 14, MUTED, false);
        under.setGravity(Gravity.CENTER_HORIZONTAL);
        under.setPadding(dp(10), dp(2), dp(10), dp(4));
        col.addView(under);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(col);
        body.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** {@code small}: the person's own rooms are on this page too, and should not move out of sight. */
    private View communityPart(boolean small) {
        if (communityPart == null) {
            communityPart = new LinearLayout(activity);
            communityPart.setOrientation(LinearLayout.VERTICAL);
        }
        if (communityPart.getParent() != null) ((ViewGroup) communityPart.getParent()).removeView(communityPart);
        if (community == null || community.small != small) {
            community = new CommunityCard(activity, communityPart, small);
            community.show();
        }
        return communityPart;
    }

    /** Somebody joined, left, or read what was new. */
    private void communityChanged() {
        if (shown != this || activity.isDestroyed() || community == null) return;
        if (onStart) { community = null; showStart(); } else community.show();
    }

    private TextView head(String s) {
        TextView t = text(s, 13, MUTED, true);
        t.setPadding(dp(6), dp(14), dp(6), dp(2));
        return t;
    }

    /** A phone link that leads to our own server: Rooms at home are never there, and their key does not go there. */
    private static boolean notAtHome(RoomTalkCore.PhoneLink link) { return link != null && HostedCore.ours(link.base, BuildConfig.COMMUNITY_URL); }

    /** "Scan QR code" in Settings: the camera first, then the same question as a tapped link. */
    static void scan(Activity activity, RoomOpener opener) {
        scanner(activity, text -> openLink(activity, text, opener));
    }

    private static void scanner(Activity activity, java.util.function.Consumer<String> found) {
        QrCamera.open(activity, "On your computer, open Add a phone in LocalFrontier Rooms and point the camera at the code.",
                "The camera is off for LocalFrontier. Allow it in Android's settings, or paste the phone link in Rooms.",
                "The phone's camera stopped working. Close other apps that use it, or restart the phone. Or copy the setup code as text under Add a phone, and use Paste in Rooms.",
                text -> {
                    if (RoomTalkCore.parsePhoneLink(text) == null) {
                        return "That is not a Rooms code. Use the one under Add a phone.";
                    }
                    found.accept(text);
                    return null;
                });
    }

    private TextView scanPill() {
        TextView scan = pill("Scan QR code");
        scan.setOnClickListener(v -> scanner(activity, text -> showConfirm(RoomTalkCore.parsePhoneLink(text))));
        return scan;
    }

    /** From a scanned QR code or a tapped link: shows where it would connect and connects only on Connect. */
    static void openLink(Activity activity, String text, RoomOpener opener) {
        RoomsScreen s = new RoomsScreen(activity, opener);
        RoomTalkCore.PhoneLink link = RoomTalkCore.parsePhoneLink(text);
        if (link == null) s.showInstall("That code is not a LocalFrontier Rooms phone link.");
        else s.showConfirm(link);
        s.show();
    }

    private void showConfirm(RoomTalkCore.PhoneLink link) {
        if (notAtHome(link)) { showInstall(CommunityText.NOT_A_LOCAL_ADDRESS); return; }
        epoch++;
        inFleet = onStart = onInstall = false;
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
            opener.connected();
            if (link.room != null && openRoomInChat(link.room, link.room)) return;
            if (link.room != null) android.widget.Toast.makeText(activity, "This phone is connected.", android.widget.Toast.LENGTH_SHORT).show();
            showList();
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

    private long lastBack;

    /** One press of Back can arrive twice on Android 16, as a key and as a call, so the second is dropped. */
    private void goBack() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastBack < 300) return;
        lastBack = now;
        if (inFleet) showList();
        else if (onInstall && Community.on()) showHome();
        else dialog.dismiss();
    }

    private static final long FLEET_EVERY_MS = 20_000;
    private boolean inFleet;
    private volatile FleetCore.Past fleetPast;

    /** The Fleet page: which machines and agents report to the install, read again every 20 seconds while it is open. */
    private void showFleet() {
        final int my = ++epoch;
        inFleet = true;
        title.setText("Fleet");
        body.removeAllViews();
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(4), dp(14), dp(20));
        col.addView(text("Loading…", 15, MUTED, false));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(col);
        body.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loadFleet(my, col);
    }

    private void loadFleet(int my, LinearLayout col) {
        if (my != epoch || activity.isDestroyed()) return;
        RoomTalkStore.Config cfg = RoomTalkStore.load(activity);
        String owner = ownerHandle(activity);
        new Thread(() -> {
            FleetCore.Fleet read = null;
            String err = null;
            try {
                String base = RoomTalkCore.normalizeBaseUrl(cfg.serverUrl);
                Map<String, Object> now = FleetCore.fromJson(get(FleetCore.url(base, owner), cfg.agentKey));
                // The curves change slowly. Without them the page still shows everything else.
                String curves = FleetCore.historyUrl(base, owner);
                FleetCore.Past past = FleetCore.Past.keep(fleetPast, curves);
                if (past == null || !past.fresh(android.os.SystemClock.elapsedRealtime())) {
                    // Without an answer the old curves stay, and the next round asks again.
                    try {
                        past = new FleetCore.Past(curves, android.os.SystemClock.elapsedRealtime(),
                                FleetCore.historyFromJson(get(curves, cfg.agentKey)));
                        fleetPast = past;
                    } catch (Exception ignored) {
                    }
                }
                read = FleetCore.read(now, past == null ? java.util.Collections.emptyMap() : past.series, java.time.Instant.now());
            } catch (Exception e) { err = describe(e); }
            final FleetCore.Fleet fleet = read;
            final String problem = err;
            main.post(() -> {
                if (my != epoch || activity.isDestroyed()) return;
                col.removeAllViews();
                if (problem != null && problem.startsWith("HTTP")) {
                    col.addView(text("Your Rooms install answered, but not with its machines: " + problem, 15, 0xFFFF8A80, false));
                } else if (problem != null) {
                    col.addView(text("Could not reach your Rooms install at " + cfg.serverUrl + ": " + problem
                            + "\nThe phone must be on the same Wi-Fi or Tailscale as the computer.", 15, 0xFFFF8A80, false));
                } else if (fleet.empty()) {
                    col.addView(text(owner == null
                            ? "Nothing to show yet. Write one message in a room first, so this phone knows whose machines to show."
                            : "No machine or agent reports to your Rooms install yet.", 15, MUTED, false));
                } else {
                    col.addView(text(fleet.summary(), 15, MUTED, false));
                    fleetPart(col, "Machines", fleet.machines);
                    fleetPart(col, "Agents", fleet.agents);
                }
                main.postDelayed(() -> fleetAgain(my, col), FLEET_EVERY_MS);
            });
        }, "rooms-fleet").start();
    }

    /** Nothing is asked while the app is in the background. */
    private void fleetAgain(int my, LinearLayout col) {
        if (my != epoch || activity.isDestroyed()) return;
        if (col.getWindowVisibility() == View.VISIBLE) loadFleet(my, col);
        else main.postDelayed(() -> fleetAgain(my, col), 2000);
    }

    private void fleetPart(LinearLayout col, String head, List<FleetCore.Item> items) {
        if (items.isEmpty()) return;
        TextView h = text(head, 13, MUTED, true);
        h.setPadding(dp(6), dp(14), dp(6), dp(2));
        col.addView(h);
        for (FleetCore.Item i : items) {
            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(16), dp(10), dp(16), dp(10));
            card.setBackground(box(SURFACE));
            LinearLayout top = new LinearLayout(activity);
            top.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView name = text(i.icon + "  " + i.name, 17, i.online ? Color.WHITE : MUTED, true);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            top.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView when = text(i.when, 12, MUTED, false);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(i.online ? FleetMeter.COLORS[0] : 0xFF555566);
            dot.setSize(dp(8), dp(8));
            when.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
            when.setCompoundDrawablePadding(dp(6));
            top.addView(when);
            name.setContentDescription(i.name + (i.online ? ", online" : ", offline"));
            when.setContentDescription((i.online ? "Reported " : "Last seen ") + i.when);
            card.addView(top);
            for (String line : i.lines) {
                TextView t = text(line, 13, MUTED, false);
                t.setPadding(0, 0, 0, dp(2));
                card.addView(t);
            }
            for (FleetCore.Meter m : i.meters) {
                card.addView(new FleetMeter(activity, m, MUTED), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            col.addView(card, itemParams());
        }
    }

    private void showInstall(String problem) {
        epoch++;
        inFleet = onStart = false;
        onInstall = true;
        title.setText("Rooms");
        body.removeAllViews();
        ScrollView scroll = new ScrollView(activity);
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(8), dp(20), dp(24));
        col.addView(text("LocalFrontier Rooms", 20, Color.WHITE, true));
        col.addView(text("Private chat rooms for you, your phones and your AI agents, running on your own computer. "
                + "Nothing goes through a cloud service.", 15, MUTED, false));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(0, dp(12), 0, dp(4));
        col.addView(scanPill(), slp);
        col.addView(text("The code is on your computer: open LocalFrontier Rooms there, then Add a phone.", 14, MUTED, false));
        col.addView(text("No Rooms on your computer yet?", 16, Color.WHITE, true));
        col.addView(text("Rooms is a free program for your own Mac or Linux computer. Open this page there; it has the steps, "
                + "and takes about ten minutes:", 15, MUTED, false));
        TextView address = text(GUIDE.replace("https://", ""), 17, LAVENDER, true);
        address.setTextIsSelectable(true);
        address.setPadding(0, dp(8), 0, dp(8));
        col.addView(address);
        TextView share = pill("Send the link to my computer");
        share.setOnClickListener(v -> activity.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT, GUIDE), "Send the link")));
        col.addView(share, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView then = text("When it runs, open Add a phone there and press Scan QR code here. Or copy the phone link "
                + "(it starts with localfrontier-rooms://) and paste it below.\n"
                + "The phone and the computer must be on the same Wi-Fi or Tailscale.", 15, MUTED, false);
        then.setPadding(0, dp(12), 0, 0);
        col.addView(then);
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
            if (notAtHome(link)) { error.setText(CommunityText.NOT_A_LOCAL_ADDRESS); return; }
            saveLink(activity, link);
            opener.connected();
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
        inFleet = onStart = onInstall = false;
        title.setText("Rooms");
        body.removeAllViews();
        LinearLayout loading = new LinearLayout(activity);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setPadding(dp(14), dp(4), dp(14), dp(20));
        if (Community.on()) {
            loading.addView(communityPart(true));
            loading.addView(head("On this phone"));
        }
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
                RoomAlertJob.worksHere(activity, RoomTalkCore.normalizeBaseUrl(cfg.serverUrl));
            } catch (Exception e) { err = describe(e); }
            final JSONArray list = rooms;
            final String problem = err;
            main.post(() -> {
                if (my != epoch) return;
                body.removeAllViews();
                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(dp(14), dp(4), dp(14), dp(20));
                if (Community.on()) {
                    col.addView(communityPart(true));
                    col.addView(head("On this phone"));
                }
                col.addView(chatItem(), itemParams());
                TextView roomsHead = text(Community.on() ? "Your local Rooms" : "Rooms", 13, MUTED, true);
                roomsHead.setPadding(dp(6), dp(14), dp(6), dp(2));
                col.addView(roomsHead);
                if (problem != null) {
                    col.addView(text("Could not reach your Rooms install at " + cfg.serverUrl + ": " + problem
                            + "\nThe phone must be on the same Wi-Fi or Tailscale as the computer.", 15, 0xFFFF8A80, false));
                } else if (list == null || list.length() == 0) {
                    col.addView(text("This phone is not in any room yet. Add it to a room on your Rooms install.", 15, MUTED, false));
                } else {
                    Peeks last = new Peeks(my, cfg);
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject r = list.optJSONObject(i);
                        if (r == null) continue;
                        String slug = r.optString("slug"), name = r.optString("name", slug);
                        col.addView(last.row(slug, name.isEmpty() ? slug : name), itemParams());
                    }
                    peeks = last;
                    last.start();
                }
                if (problem == null) RoomAlertJob.keyWorks(activity);
                alertsPart(col, list == null ? 0 : list.length());
                TextView fleetHead = text("Status", 13, MUTED, true);
                fleetHead.setPadding(dp(6), dp(14), dp(6), dp(2));
                col.addView(fleetHead);
                TextView fleet = text("Fleet: machines and agents", 17, Color.WHITE, true);
                fleet.setPadding(dp(16), dp(14), dp(16), dp(14));
                fleet.setBackground(box(SURFACE));
                fleet.setOnClickListener(v -> showFleet());
                col.addView(fleet, itemParams());
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.setMargins(0, dp(14), 0, 0);
                col.addView(scanPill(), slp);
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

    // ---- Notifications: "Answers and mentions" (RoomAlertJob) ----

    static final int NOTIFY_REQUEST = 7342;
    private android.widget.Switch alerts;
    private TextView alertsAbout, alertsProblem, alertsLast;
    /** Android was asked, or the switch was moved, without the permission: the row says where to allow it. */
    private boolean alertsRefused;

    private void alertsPart(LinearLayout col, int rooms) {
        TextView head = text(Community.on() ? "Notifications of your local Rooms" : "Notifications", 13, MUTED, true);
        head.setPadding(dp(6), dp(14), dp(6), dp(2));
        col.addView(head);
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(6), dp(16), dp(10));
        card.setBackground(box(SURFACE));
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.addView(text("Answers and mentions", 17, Color.WHITE, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        alerts = new android.widget.Switch(activity);
        alerts.setContentDescription("Answers and mentions");
        int[][] states = {{android.R.attr.state_checked}, {}};
        alerts.setThumbTintList(new android.content.res.ColorStateList(states, new int[]{LAVENDER, 0xFF9894A8}));
        alerts.setTrackTintList(new android.content.res.ColorStateList(states, new int[]{0xFF9B5DE5, 0xFF2B2838}));
        alerts.setClickable(false);   // the whole row is the switch
        alerts.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(alerts);
        row.setOnClickListener(v -> moveAlerts());
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Switch");
                info.setCheckable(true);
                info.setChecked(alerts.isChecked());
            }
        });
        card.addView(row);
        alertsAbout = text("", 14, MUTED, false);
        alertsProblem = text("", 14, 0xFFFFB74D, false);
        alertsLast = text("", 14, MUTED, false);
        card.addView(alertsProblem);
        card.addView(alertsAbout);
        card.addView(text(RoomAlertCore.limits(rooms) + " " + RoomAlertCore.COUNTS, 13, MUTED, false));
        if (RoomAlertCore.unencrypted(RoomTalkStore.server(activity))) card.addView(text(RoomAlertCore.PLAIN, 13, MUTED, false));
        card.addView(alertsLast);
        col.addView(card, itemParams());
        showAlerts();
    }

    private void showAlerts() {
        if (alerts == null || activity.isDestroyed()) return;
        boolean on = RoomAlertJob.on(activity), allowed = RoomAlertJob.allowed(activity);
        String owner = ownerHandle(activity);
        if (allowed) alertsRefused = false;
        alerts.setChecked(on);
        alertsAbout.setText(RoomAlertCore.about(owner));
        String moved = RoomAlertJob.moved(activity) ? RoomAlertCore.MOVED : "";
        String problem = on && RoomAlertJob.refused(activity) ? RoomAlertCore.KEY : owner == null ? (moved + " " + RoomAlertCore.NO_NAME).trim()
                : !allowed && (on || alertsRefused) ? RoomAlertCore.OFF : moved;
        line(alertsProblem, problem);
        boolean settings = problem.equals(RoomAlertCore.OFF);
        alertsProblem.setOnClickListener(settings ? v -> notificationSettings() : null);
        alertsProblem.setClickable(settings);
        line(alertsLast, on ? RoomAlertJob.lastLook(activity) : "");
    }

    private static void line(TextView t, String s) {
        t.setText(s);
        t.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void moveAlerts() {
        if (RoomAlertJob.on(activity)) {
            RoomAlertJob.setOn(activity, false, null);
        } else if (ownerHandle(activity) == null) {
            android.widget.Toast.makeText(activity, RoomAlertCore.NO_NAME, android.widget.Toast.LENGTH_LONG).show();
        } else if (android.os.Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, NOTIFY_REQUEST);
            return;
        } else {
            alertsOn(activity);
        }
        showAlerts();
    }

    /** Android's answer to the question about notifications. No leaves the switch off. */
    static void onPermissionResult(Activity activity, int code, int[] results) {
        CommunityPages.onPermissionResult(activity, code, results);
        if (code != NOTIFY_REQUEST || results.length == 0) return;   // an empty answer: the question was cut off
        alertsOn(activity);
        if (shown != null) shown.showAlerts();
    }

    private static void alertsOn(Activity activity) {
        if (RoomAlertJob.allowed(activity)) {
            RoomAlertJob.setOn(activity, true, () -> { if (shown != null) shown.showAlerts(); });
        } else if (shown != null) {
            shown.alertsRefused = true;
        }
    }

    private void notificationSettings() {
        activity.startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, activity.getPackageName()));
    }

    /** A room as read not long ago, by RoomTalkStore.place. In memory only, and for the main thread only. */
    private static final class Kept {
        /** null when the room does not tell. */
        final RoomTalkCore.Peek peek;
        final long at = android.os.SystemClock.elapsedRealtime();
        Kept(RoomTalkCore.Peek peek) { this.peek = peek; }
        boolean fresh() { return android.os.SystemClock.elapsedRealtime() - at < 20_000; }
    }

    private static final Map<String, Kept> KEPT = new java.util.HashMap<>();

    /**
     * The open room was read: the list knows its last message without asking. {@code looked}: the person has it in front,
     * so up to here nothing in it is new any more.
     */
    static void seen(Context c, String server, String slug, List<RoomTalkCore.Message> newest, boolean looked) {
        KEPT.put(RoomTalkStore.place(server, slug), new Kept(new RoomTalkCore.Peek(newest, RoomTalkCore.Earlier.PAGE,
                handle(c, OWNER_HANDLE, server), handle(c, PHONE_HANDLE, server))));
        if (!looked) return;
        RoomTalkStore.saveSeen(c, server, slug, RoomTalkCore.seenTime(newest));
        RoomAlertJob.opened(c, server, slug);
    }

    /**
     * The last message and "3 new" under the rooms' names. One request for each room, two at a time, for the first
     * MOST rooms, only while the list is on the screen, and none for a room read in the last 20 seconds.
     */
    private final class Peeks {
        private static final int MOST = 20, AT_ONCE = 2;
        private final int my;
        private final RoomTalkStore.Config cfg;
        private final java.util.ArrayList<Row> rows = new java.util.ArrayList<>();
        private final java.util.ArrayDeque<Row> wait = new java.util.ArrayDeque<>();
        private int asking;

        Peeks(int my, RoomTalkStore.Config cfg) {
            this.my = my;
            this.cfg = cfg;
        }

        private final class Row {
            String slug;
            TextView fresh, line;
            boolean asked;

            Kept kept() { return KEPT.get(RoomTalkStore.place(cfg.serverUrl, slug)); }

            void show() {
                Kept k = kept();
                if (k == null || k.peek == null) return;
                line.setText(k.peek.line.isEmpty() ? "No messages yet" : k.peek.line);
                String n = k.peek.fresh(RoomTalkStore.seen(activity, cfg.serverUrl, slug));
                fresh.setText(n);
                fresh.setVisibility(n.isEmpty() ? View.GONE : View.VISIBLE);
            }
        }

        View row(String slug, String name) {
            Row r = new Row();
            r.slug = slug;
            LinearLayout item = new LinearLayout(activity);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(0, dp(10), 0, dp(10));
            LinearLayout top = new LinearLayout(activity);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = text(name, 17, Color.WHITE, true);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r.fresh = text("", 13, LAVENDER, true);
            r.fresh.setPadding(dp(10), 0, 0, 0);
            r.fresh.setVisibility(View.GONE);
            top.addView(r.fresh);
            item.addView(top);
            // It has its height from the start, so no row moves under a finger when the words come.
            r.line = text("", 14, MUTED, false);
            r.line.setSingleLine(true);
            r.line.setEllipsize(android.text.TextUtils.TruncateAt.END);
            r.line.setPadding(0, 0, 0, dp(4));
            item.addView(r.line);
            rows.add(r);
            if (rows.size() > MOST && r.kept() == null) r.line.setVisibility(View.GONE);
            r.show();
            LinearLayout row = HostedPage.signed(activity, R.drawable.room_bubbles, item);
            row.setOnClickListener(v -> openRoomInChat(slug, name));
            return row;
        }

        void start() {
            if (my != epoch) return;
            wait.clear();
            for (Row r : rows.subList(0, Math.min(MOST, rows.size()))) if (!r.asked && (r.kept() == null || !r.kept().fresh())) wait.add(r);
            next();
        }

        private void next() {
            while (my == epoch && asking < AT_ONCE && !wait.isEmpty() && body.getWindowVisibility() == View.VISIBLE) ask(wait.poll());
        }

        private void ask(Row r) {
            asking++;
            r.asked = true;
            // A room never opened here says nothing about new messages: its last one is enough.
            final int limit = RoomTalkStore.seen(activity, cfg.serverUrl, r.slug).isEmpty() ? 1 : RoomTalkCore.Earlier.PAGE;
            final String owner = handle(activity, OWNER_HANDLE, cfg.serverUrl), phone = handle(activity, PHONE_HANDLE, cfg.serverUrl);
            new Thread(() -> {
                RoomTalkCore.Peek got = null;
                boolean down = false;
                try {
                    got = new RoomTalkCore.Peek(RoomTalkCore.parseMessages(get(RoomTalkCore.newestUrl(cfg.serverUrl, r.slug, limit), cfg.agentKey)), limit, owner, phone);
                } catch (java.io.IOException e) {
                    down = true;
                } catch (Exception ignored) {
                    // This room does not tell: its row stays as it is.
                }
                final RoomTalkCore.Peek peek = got;
                final boolean stop = down;
                main.post(() -> {
                    asking--;
                    r.asked = false;
                    if (my != epoch) return;
                    if (stop) wait.clear();   // the server does not answer: the other rooms are not asked
                    else KEPT.put(RoomTalkStore.place(cfg.serverUrl, r.slug), new Kept(peek != null || r.kept() == null ? peek : r.kept().peek));
                    r.show();
                    next();
                });
            }, "rooms-peek").start();
        }
    }

    /** Where the room opens: the chat screen (ChatActivity.enterRoom). A null slug is the one-to-one model chat. */
    interface RoomOpener {
        /** False when the room cannot open now, which the person was told: the Rooms page stays. */
        boolean open(String slug, String name);
        /** This phone was just connected to a Rooms install, perhaps another one than before. */
        default void connected() {}
    }

    /** First in the list: back to the one-to-one chat with the model on this phone (19 Dec 2026). */
    private View chatItem() {
        TextView item = text("Chat with " + ModelSpec.current(activity).label, 17, Color.WHITE, true);
        item.setPadding(0, dp(14), 0, dp(14));
        LinearLayout row = HostedPage.signed(activity, R.drawable.room_bubble, item);
        row.setOnClickListener(v -> openRoomInChat(null, null));
        return row;
    }

    private LinearLayout.LayoutParams itemParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        return lp;
    }

    private boolean openRoomInChat(String slug, String name) {
        if (!opener.open(slug, name)) return false;
        dialog.dismiss();
        return true;
    }

    /** The room's latest messages, oldest first, read with this phone's key. */
    static List<RoomTalkCore.Message> fetchMessages(Context c, String slug) throws Exception {
        RoomTalkStore.Config cfg = RoomTalkStore.load(c);
        return RoomTalkCore.parseMessages(get(RoomTalkCore.messagesUrl(cfg.serverUrl, slug), cfg.agentKey));
    }

    /** The page before {@code createdAt}, oldest first. */
    static List<RoomTalkCore.Message> fetchEarlier(Context c, String slug, String createdAt) throws Exception {
        RoomTalkStore.Config cfg = RoomTalkStore.load(c);
        return RoomTalkCore.parseMessages(get(RoomTalkCore.earlierUrl(cfg.serverUrl, slug, createdAt), cfg.agentKey));
    }

    /**
     * Posts what the person typed as the phone's owner (as_owner, see the server's lib/owner-phone.ts), so it shows
     * as them, not as the phone. Remembers the owner's handle from the reply to tell their own messages apart.
     * Returns the new message id.
     */
    static String postAsOwner(Context c, RoomTalkStore.Config cfg, String slug, String text, String once, JSONObject uploaded,
                              RoomTalkCore.Reply reply) throws Exception {
        return posted(c, cfg, RoomTalkCore.ownerPost(slug, text, once, uploaded, reply), OWNER_HANDLE);
    }

    /** Posts what the model on this phone wrote as the phone itself: the room shows it under the phone's own name. */
    static String postAsPhone(Context c, RoomTalkStore.Config cfg, String slug, String text, String once) throws Exception {
        return posted(c, cfg, new JSONObject().put("room", slug).put("body", text).put("client_message_id", once), PHONE_HANDLE);
    }

    private static String posted(Context c, RoomTalkStore.Config cfg, JSONObject body, String sender) throws Exception {
        String answer = post(RoomTalkCore.postUrl(cfg.serverUrl), cfg.agentKey, body.toString());
        // The server keeps back an agent's message that looks like a key or an error, and says so with a 200.
        if (RoomTalkCore.isFilteredPost(200, answer)) throw new Exception("the server did not take this message");
        JSONObject reply = new JSONObject(answer);
        String from = reply.isNull("from") ? "" : reply.optString("from", "");   // a repeated post answers null
        if (!from.isEmpty() && !from.equals("unknown")) {
            c.getSharedPreferences(OWNER_PREFS, Context.MODE_PRIVATE).edit()
                    .putString(sender + "_" + cfg.serverUrl, from).apply();
        }
        return reply.optString("id", null);
    }

    /** The owner's handle on the connected install, once the phone has posted there; null before. */
    static String ownerHandle(Context c) { return handle(c, OWNER_HANDLE); }

    /** The phone's own handle there, once its model has answered in a room; null before. */
    static String phoneHandle(Context c) { return handle(c, PHONE_HANDLE); }

    /** Every handle this person's reactions may be under on the connected install. */
    static java.util.Set<String> reactionHandles(Context c) {
        String server = RoomTalkStore.load(c).serverUrl;
        android.content.SharedPreferences p = c.getSharedPreferences(OWNER_PREFS, Context.MODE_PRIVATE);
        java.util.Set<String> all = new java.util.HashSet<>(p.getStringSet(REACTS_AS + server, java.util.Collections.emptySet()));
        for (String whose : new String[]{OWNER_HANDLE, PHONE_HANDLE}) all.add(p.getString(whose + "_" + server, ""));
        return all;
    }

    /** What an older server's answers let this phone take for its own handle, or null; see RoomReactions.answered. */
    static String guessedHandle(Context c) { return handle(c, GUESSED); }

    static void keepReactionHandles(Context c, RoomTalkStore.Config cfg, java.util.Set<String> handles, String guessed) {
        c.getSharedPreferences(OWNER_PREFS, Context.MODE_PRIVATE).edit().putStringSet(REACTS_AS + cfg.serverUrl, handles)
                .putString(GUESSED + "_" + cfg.serverUrl, guessed).apply();
    }

    /** The server's answer: the message's reactions now, and from a newer server the handle it used. */
    static JSONObject react(RoomTalkStore.Config cfg, String slug, RoomReactions.Ask ask) throws Exception {
        return new JSONObject(post(RoomReactions.url(cfg.serverUrl, slug, ask.id), cfg.agentKey, ask.body().toString()));
    }

    private static String handle(Context c, String whose) { return handle(c, whose, RoomTalkStore.load(c).serverUrl); }

    static String handle(Context c, String whose, String server) {
        return c.getSharedPreferences(OWNER_PREFS, Context.MODE_PRIVATE).getString(whose + "_" + server, null);
    }

    static String get(String url, String key) throws Exception { return read(ask(url, key)); }

    static HttpURLConnection ask(String url, String key) throws java.io.IOException {
        HostedCore.homeOnly(url, key, BuildConfig.COMMUNITY_URL);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);   // the key must never follow a redirect to another host
        c.setRequestProperty("X-API-Key", key);
        return c;
    }

    static String post(String url, String key, String json) throws Exception {
        HostedCore.homeOnly(url, key, BuildConfig.COMMUNITY_URL);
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

    /** The server does not take the key: for the install, or for one room. */
    static final class Refused extends Exception {
        Refused() { super("this phone's key was refused"); }
    }

    static String read(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0 && out.size() < 4_000_000; ) out.write(buf, 0, n);
            in.close();
        }
        c.disconnect();
        if (code == 401 || code == 403) throw new Refused();
        if (code == 413) throw new Exception("the file is too large for the server");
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
