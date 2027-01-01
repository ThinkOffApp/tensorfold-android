package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** One full-screen page of the community, looking like the rooms list: a title with Back, a column that scrolls, and one line for what went wrong. */
final class HostedPage {
    static final int BG = 0xFF08080C, SURFACE = 0xFF15151E, BORDER = 0x17FFFFFF, LAVENDER = 0xFFE6B8FF, MUTED = 0xFF9A9AB0, RED = 0xFFFF8A80,
            SOFT = 0xFFD2D0DC, PINK = 0xFFC71585, PURPLE = 0xFF7C28B9;
    private static final List<HostedPage> OPEN = new ArrayList<>();

    final Activity activity;
    private final Dialog dialog;
    private final TextView title;
    private LinearLayout col;
    private final ScrollView scroll;
    private TextView line;
    private boolean busy;
    /** Grows with every new content, so an answer for the old one is dropped. */
    private int shown;
    /** What Back does instead of closing the page; null: close. */
    Runnable onBack;
    Runnable onClosed;

    HostedPage(Activity a, String name) {
        activity = a;
        dialog = new Dialog(a, android.R.style.Theme_Black_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(14), dp(12), dp(10));
        TextView back = new TextView(a);
        back.setText("\u2039");
        back.setTextSize(28);
        back.setTextColor(LAVENDER);
        back.setPadding(dp(8), 0, dp(14), dp(4));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> goBack());
        bar.addView(back);
        title = new TextView(a);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);
        scroll = new ScrollView(a);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        // Clear of the system bars and the keyboard, as in RoomsScreen.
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
        dialog.setOnKeyListener(backKey(this::goBack));
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
        dialog.setOnDismissListener(d -> {
            shown++;
            OPEN.remove(this);
            if (onClosed != null) onClosed.run();
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        }
        begin(name);
        OPEN.add(this);
        CommunityRoom.quiet();
        dialog.show();
    }

    /** Back as a key. A press that began by closing the keyboard ends here with only its second half, and is not another one. */
    static android.content.DialogInterface.OnKeyListener backKey(Runnable back) {
        boolean[] down = {false};
        return (d, code, event) -> {
            if (code != android.view.KeyEvent.KEYCODE_BACK) return false;
            boolean whole = down[0];
            down[0] = event.getAction() == android.view.KeyEvent.ACTION_DOWN;
            if (whole && event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) back.run();
            return true;
        };
    }

    /** A page without a field says so: on Android 16 a keyboard that was open below would otherwise take the first press of Back. */
    private void keyboard(boolean wanted) {
        if (dialog.getWindow() == null) return;
        if (wanted) dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        else dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    }

    /** All of them on this screen. */
    static void closeAll(Activity of) { for (HostedPage p : new ArrayList<>(OPEN)) if (p.activity == of) p.close(); }

    private long lastBack;

    /** One press of Back can arrive twice on Android 16, as a key and as a call, so the second is dropped. */
    private void goBack() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastBack < 300) return;
        lastBack = now;
        if (onBack != null) onBack.run(); else close();
    }

    void close() {
        try { dialog.dismiss(); } catch (IllegalArgumentException ignored) { }   // its activity has gone
        OPEN.remove(this);
    }

    boolean alive() { return dialog.isShowing() && !activity.isFinishing() && !activity.isDestroyed(); }

    /** Empties the page for new content. */
    void begin(String name) {
        keyboard(false);
        shown++;
        busy = false;
        onBack = null;
        secure(false);
        title.setText(name);
        col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(4), dp(20), dp(28));
        line = null;
        scroll.removeAllViews();
        scroll.addView(col);
        scroll.scrollTo(0, 0);
    }

    /** A page with a key or a code stays out of screenshots and the recent apps. */
    void secure(boolean on) {
        if (dialog.getWindow() == null) return;
        // A debug build has only made-up codes of a test server, and its screens are looked at in pictures.
        if (on && !BuildConfig.DEBUG) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    // ── What is on it ──────────────────────────────────────────────────

    void add(View v, int above) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(above), 0, 0);
        col.addView(v, lp);
    }

    void addWide(View v, int above) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(above), 0, 0);
        col.addView(v, lp);
    }

    TextView big(String s) { return put(s, 20, Color.WHITE, true); }

    TextView words(String s) { return put(s, 15, MUTED, false); }

    TextView head(String s) {
        TextView t = put(s, 13, MUTED, true);
        t.setPadding(0, dp(18), 0, dp(2));
        return t;
    }

    private TextView put(String s, int size, int color, boolean bold) {
        TextView t = text(activity, s, size, color, bold);
        addWide(t, 0);
        return t;
    }

    /** A heading inside the page, a little smaller than {@link #big}. */
    TextView mid(String s) {
        TextView t = put(s, 16, Color.WHITE, true);
        t.setPadding(0, dp(14), 0, dp(2));
        return t;
    }

    static TextView text(Activity a, String s, float size, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        int p = Math.round(5 * a.getResources().getDisplayMetrics().density);
        t.setPadding(0, p, 0, p);
        return t;
    }

    /** A word that is tapped, without a frame. */
    TextView link(String s, Runnable tap) {
        TextView t = put(s, 15, LAVENDER, true);
        t.setMinHeight(dp(44));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setOnClickListener(v -> tap.run());
        return t;
    }

    TextView button(String s, Runnable tap) {
        TextView t = pill(s, tap);
        add(t, 12);
        return t;
    }

    TextView pill(String s, Runnable tap) {
        TextView t = text(activity, s, 15, LAVENDER, true);
        t.setMinHeight(dp(44));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), dp(9), dp(18), dp(9));
        t.setBackground(box(activity, SURFACE));
        t.setOnClickListener(v -> tap.run());
        return t;
    }

    /** The one thing this page is for. */
    TextView go(String s, Runnable tap) {
        TextView t = go(activity, s, tap);
        addWide(t, 14);
        return t;
    }

    static TextView go(Activity a, String s, Runnable tap) {
        float d = a.getResources().getDisplayMetrics().density;
        TextView t = text(a, s, 16, Color.WHITE, true);
        t.setMinHeight(Math.round(50 * d));
        t.setGravity(Gravity.CENTER);
        t.setPadding(Math.round(18 * d), Math.round(10 * d), Math.round(18 * d), Math.round(10 * d));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{PINK, PURPLE});
        g.setCornerRadius(25 * d);
        t.setBackground(g);
        t.setOnClickListener(v -> tap.run());
        return t;
    }

    /** A choice as wide as the page. */
    TextView wide(String s, Runnable tap) {
        TextView t = pill(s, tap);
        t.setMinHeight(dp(50));
        addWide(t, 10);
        return t;
    }

    /** The two or three choices of a page, side by side. */
    void buttons(TextView... all) {
        LinearLayout row = new LinearLayout(activity);
        for (TextView t : all) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(10));
            row.addView(t, lp);
        }
        addWide(row, 14);
    }

    /** One thing with a line about it, tapped for more; {@code tap} may be null. */
    LinearLayout row(String name, String about, Runnable tap) {
        LinearLayout r = row(activity, name, about, tap);
        addWide(r, 8);
        return r;
    }

    /** Two bubbles for a room, one for the private chat (room_bubbles, room_bubble). The words beside it say the same. */
    static ImageView sign(Activity a, int drawable) {
        ImageView v = new ImageView(a);
        v.setImageResource(drawable);
        v.setColorFilter(LAVENDER);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /** A row of the Rooms page: the sign, then the words, which bring their own space above and below. */
    static LinearLayout signed(Activity a, int drawable, View words) {
        float d = a.getResources().getDisplayMetrics().density;
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Math.round(16 * d), 0, Math.round(16 * d), 0);
        r.setBackground(box(a, SURFACE));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(24 * d), Math.round(24 * d));
        lp.setMarginEnd(Math.round(14 * d));
        r.addView(sign(a, drawable), lp);
        r.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return r;
    }

    static LinearLayout row(Activity a, String name, String about, Runnable tap) {
        float d = a.getResources().getDisplayMetrics().density;
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(Math.round(16 * d), Math.round(9 * d), Math.round(16 * d), Math.round(9 * d));
        r.setMinimumHeight(Math.round(48 * d));
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(box(a, SURFACE));
        TextView n = text(a, name, 16, Color.WHITE, true);
        n.setPadding(0, 0, 0, 0);
        r.addView(n);
        if (about != null && !about.isEmpty()) {
            TextView t = text(a, about, 13, MUTED, false);
            t.setPadding(0, Math.round(2 * d), 0, 0);
            r.addView(t);
        }
        if (tap != null) r.setOnClickListener(v -> tap.run());
        return r;
    }

    EditText field(String hint, String now, int most, boolean lines) {
        keyboard(true);
        EditText f = new EditText(activity);
        f.setHint(hint);
        f.setHintTextColor(0x66FFFFFF);
        f.setTextColor(Color.WHITE);
        f.setTextSize(16);
        f.setSingleLine(!lines);
        if (lines) f.setMinLines(3);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | (lines ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        f.setFilters(new InputFilter[]{new InputFilter.LengthFilter(most)});
        f.setText(now == null ? "" : now);
        f.setSelection(f.length());
        f.setBackground(box(activity, SURFACE));
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.addTextChangedListener(new android.text.TextWatcher() {   // what was wrong with the words before says nothing about the new ones
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable s) {
                if (line != null && line.getCurrentTextColor() == RED) line.setVisibility(View.GONE);
            }
        });
        addWide(f, 12);
        return f;
    }

    /** What went wrong, at the end of the page or where it was first placed with {@link #lineHere}. */
    void say(String s) {
        if (!alive() && s.isEmpty()) return;
        if (!alive()) { Toast.makeText(activity.getApplicationContext(), s, Toast.LENGTH_LONG).show(); return; }
        if (line == null) lineHere();
        line.setTextColor(s.endsWith("\u2026") ? MUTED : RED);   // "One moment..." is no problem
        line.setText(s);
        line.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    void lineHere() {
        line = put("", 14, RED, false);
        line.setVisibility(View.GONE);
        line.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    // ── Calls ──────────────────────────────────────────────────────────

    /** One call at a time. Problems the page does not know lead where the contract says; {@code again} repeats this. */
    <T> void run(Community.Task<T> task, Consumer<T> ok) { run(task, ok, p -> false); }

    /** {@code own} answers true for a problem it has dealt with. */
    <T> void run(Community.Task<T> task, Consumer<T> ok, java.util.function.Predicate<HostedApi.Problem> own) {
        if (busy) return;
        busy = true;
        final int my = shown;
        say("One moment\u2026");
        Community.run(activity, task, got -> {
            if (!alive() || my != shown) return;
            busy = false;
            say("");
            ok.accept(got);
        }, p -> {
            if (!alive() || my != shown) return;
            busy = false;
            say("");
            if (!own.test(p)) Community.explain(activity, p, false, () -> run(task, ok, own), this::say);
        });
    }

    /** A call next to the page's own: everything else on it can be tapped meanwhile. {@code no} runs before a problem is explained. */
    <T> void aside(Community.Task<T> task, Consumer<T> ok, java.util.function.Predicate<HostedApi.Problem> no) {
        final int my = shown;
        Community.run(activity, task, got -> {
            if (alive() && my == shown) ok.accept(got);
        }, p -> {
            if (alive() && my == shown && !no.test(p)) Community.explain(activity, p, false, () -> aside(task, ok, no), this::say);
        });
    }

    // ── Small things ───────────────────────────────────────────────────

    /** Asks before something that cannot be undone. */
    static void ask(Activity a, String title, String text, String yes, Runnable then) {
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setMessage(text)
                .setPositiveButton(yes, (d, w) -> then.run()).setNegativeButton("Cancel", null).show();
    }

    static void copy(Activity a, String label, String text, boolean secret) {
        ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        ClipData d = ClipData.newPlainText(label, text);
        if (secret) {   // Android 13 and later do not show it in the corner then
            android.os.PersistableBundle b = new android.os.PersistableBundle();
            b.putBoolean("android.content.extra.IS_SENSITIVE", true);
            d.getDescription().setExtras(b);
        }
        cm.setPrimaryClip(d);
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(a, "Copied", Toast.LENGTH_SHORT).show();
    }

    static void share(Activity a, String text, String title) {
        a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title));
    }

    static void web(Activity a, String address) {
        if (!address.startsWith("https://") && !address.startsWith("http://")) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)));
        } catch (RuntimeException e) {
            Toast.makeText(a, address, Toast.LENGTH_LONG).show();
        }
    }

    static GradientDrawable box(Activity a, int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(12 * a.getResources().getDisplayMetrics().density);
        g.setStroke(1, BORDER);
        return g;
    }

    int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }
}
