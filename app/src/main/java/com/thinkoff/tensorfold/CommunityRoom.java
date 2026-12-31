package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A room of the community on the screen. A page of its own, not the chat screen that the person's own Rooms use: nothing
 * of the chat, its model, its voice or its keys is in reach here, and nothing of here in there. Words only.
 */
final class CommunityRoom {
    private static final int BG = HostedPage.BG, SURFACE = HostedPage.SURFACE, RAISED = 0xFF1E1E2B, LINE = HostedPage.BORDER, STRONG = 0x29FFFFFF,
            LAVENDER = HostedPage.LAVENDER, SOFT = HostedPage.SOFT, MUTED = HostedPage.MUTED, GREEN = 0xFF4CD985, AMBER = 0xFFFFB74D;
    /** More lines than this are not kept on the screen; older ones come back when somebody scrolls up. */
    private static final int MOST = 400, KEEP = 200;

    private static CommunityRoom shown;
    /** What was typed and not sent, by room, while the app runs. */
    private static final Map<String, HostedCore.Draft> DRAFTS = new HashMap<>();

    private final Activity activity;
    private final String slug;
    private String name;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Dialog dialog;
    private final TextView title, status, notice, pinned, error, replying, counter, fresh, top;
    private final View dot, replyRow;
    private final LinearLayout posts;
    private final ScrollView scroll;
    private final EditText box;
    private final TextView send;

    private HostedCore.Reader reader = new HostedCore.Reader();
    private final HostedCore.Draft draft;
    private HostedCore.Room about;
    private HostedCore.You you = new HostedCore.You(null);
    private boolean paused, sending, loadingOlder, olderFailed, closed;
    /** Another number: what was asked before is not wanted any more. */
    private int epoch;
    private HostedApi.Call waiting;
    private int failures;
    private String trouble = "";
    private String pinnedId = "";

    // ── Opening and closing ────────────────────────────────────────────

    static void open(Activity a, String slug, String name) {
        if (isOpen(a, slug)) return;
        close(a);
        shown = new CommunityRoom(a, slug, name);
        shown.dialog.show();
    }

    static boolean isOpen(Activity of, String slug) { return shown != null && shown.activity == of && shown.slug.equals(slug) && !shown.closed; }

    static void close(Activity of) { if (shown != null && shown.activity == of) shown.dismiss(); }

    /** What was typed goes with the account ({@code null}: of every room). */
    static void forget(String slug) { if (slug == null) DRAFTS.clear(); else DRAFTS.remove(slug); }

    private void dismiss() {
        closed = true;   // at once: Android calls the listener only later, and the same room can open again before that
        try { dialog.dismiss(); } catch (IllegalArgumentException ignored) { }   // its activity has gone
    }

    private CommunityRoom(Activity a, String slug, String name) {
        activity = a;
        this.slug = slug;
        this.name = name;
        draft = DRAFTS.computeIfAbsent(slug, s -> new HostedCore.Draft());
        dialog = new Dialog(a, android.R.style.Theme_Black_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(a) {
            @Override protected void onWindowVisibilityChanged(int visibility) {
                super.onWindowVisibilityChanged(visibility);
                if (visibility == VISIBLE) listen(); else pause();
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(10), dp(12), dp(8));
        TextView back = text("\u2039", 28, LAVENDER, false);
        back.setPadding(dp(8), 0, dp(14), dp(4));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> goBack());
        bar.addView(back);
        title = text(name, 18, Color.WHITE, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView menu = new ImageView(a);
        menu.setImageResource(R.drawable.room_more);
        menu.setColorFilter(LAVENDER);
        menu.setScaleType(ImageView.ScaleType.CENTER);
        menu.setBackground(HostedPage.box(a, SURFACE));
        menu.setContentDescription("Menu of the room");
        menu.setOnClickListener(v -> CommunityPages.menu(activity, slug, this.name, you.notices));
        bar.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(44)));
        root.addView(bar);

        LinearLayout state = new LinearLayout(a);
        state.setGravity(Gravity.CENTER_VERTICAL);
        state.setPadding(dp(16), dp(6), dp(16), dp(6));
        state.setBackgroundColor(0xFF101018);
        dot = new View(a);
        state.addView(dot, new LinearLayout.LayoutParams(dp(7), dp(7)));
        status = text(CommunityText.EVERYBODY, 12, SOFT, false);
        status.setPadding(dp(8), 0, 0, 0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        state.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(state, wide());

        notice = text(CommunityText.WROTE, 15, LAVENDER, true);
        notice.setMinHeight(dp(44));
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.setPadding(dp(16), dp(6), dp(16), dp(6));
        notice.setBackgroundColor(0xFF24142A);
        notice.setVisibility(View.GONE);
        notice.setOnClickListener(v -> CommunityPages.team(activity));
        root.addView(notice, wide());

        pinned = text("", 13, SOFT, false);
        pinned.setSingleLine(true);
        pinned.setEllipsize(TextUtils.TruncateAt.END);
        pinned.setMinHeight(dp(40));
        pinned.setGravity(Gravity.CENTER_VERTICAL);
        pinned.setPadding(dp(16), dp(4), dp(16), dp(4));
        pinned.setVisibility(View.GONE);
        pinned.setOnClickListener(v -> toPinned());
        root.addView(pinned, wide());

        FrameLayout middle = new FrameLayout(a);
        scroll = new ScrollView(a);
        LinearLayout inside = new LinearLayout(a);
        inside.setOrientation(LinearLayout.VERTICAL);
        inside.setPadding(dp(12), dp(8), dp(12), dp(8));
        top = text("", 13, MUTED, false);
        top.setGravity(Gravity.CENTER);
        top.setMinHeight(dp(32));
        top.setOnClickListener(v -> { olderFailed = false; older(); });
        top.setClickable(false);
        inside.addView(top, wide());
        posts = new LinearLayout(a);
        posts.setOrientation(LinearLayout.VERTICAL);
        inside.addView(posts, wide());
        scroll.addView(inside);
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            if (y < v.getHeight()) older();
            if (atEnd()) { fresh().setVisibility(View.GONE); read(); }
        });
        // The keyboard makes the list lower: the last lines stay in view.
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int was = ob - ot, now = b - t;
            if (was > now && inside.getHeight() - scroll.getScrollY() - was < dp(60)) scroll.post(this::toEnd);
        });
        middle.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fresh = text("New posts  \u2193", 14, Color.WHITE, true);
        fresh.setPadding(dp(16), dp(10), dp(16), dp(10));
        fresh.setBackground(round(HostedPage.PURPLE, 0, 20));
        fresh.setVisibility(View.GONE);
        fresh.setOnClickListener(v -> toEnd());
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        fp.bottomMargin = dp(10);
        middle.addView(fresh, fp);
        root.addView(middle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        error = text("", 14, HostedPage.RED, false);
        error.setPadding(dp(18), dp(6), dp(18), dp(2));
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(error, wide());

        LinearLayout reply = new LinearLayout(a);
        reply.setGravity(Gravity.CENTER_VERTICAL);
        reply.setPadding(dp(18), 0, dp(8), 0);
        replying = text("", 13, SOFT, false);
        replying.setSingleLine(true);
        replying.setEllipsize(TextUtils.TruncateAt.END);
        reply.addView(replying, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView drop = text("\u2715", 15, SOFT, false);
        drop.setGravity(Gravity.CENTER);
        drop.setContentDescription("Do not reply");
        drop.setOnClickListener(v -> reply(null));
        reply.addView(drop, new LinearLayout.LayoutParams(dp(44), dp(40)));
        replyRow = reply;
        root.addView(reply, wide());

        LinearLayout composer = new LinearLayout(a);
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(dp(14), dp(4), dp(6), dp(4));
        composer.setBackground(round(SURFACE, STRONG, 24));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        box = new EditText(a);
        box.setHint(CommunityText.hint(null));
        box.setHintTextColor(0x66FFFFFF);
        box.setTextColor(Color.WHITE);
        box.setTextSize(16);
        box.setBackground(null);
        box.setMaxLines(6);
        box.setMinHeight(dp(44));
        box.setPadding(0, dp(10), 0, dp(10));
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        box.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        box.setText(draft.words);
        words.addView(box, wide());
        counter = text("", 12, MUTED, false);
        counter.setPadding(0, 0, 0, dp(6));
        counter.setVisibility(View.GONE);
        words.addView(counter, wide());
        composer.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        send = text("\u2191", 20, Color.WHITE, true);
        send.setGravity(Gravity.CENTER);
        send.setContentDescription("Send");
        send.setOnClickListener(v -> send());
        composer.addView(send, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout.LayoutParams cp = wide();
        cp.setMargins(dp(12), dp(4), dp(12), dp(10));
        root.addView(composer, cp);
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                draft.words = s.toString();
                typed();
            }
        });

        // Clear of the system bars and the keyboard, as in RoomsScreen.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.ime() | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        dialog.setContentView(root);
        dialog.setOnKeyListener(HostedPage.backKey(this::goBack));
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
        dialog.setOnDismissListener(d -> {
            closed = true;
            pause();
            if (shown == this) shown = null;
            CommunityCard.stale();
            Community.tell();
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        }
        reply(draft.reply);
        typed();
        state();
    }

    private TextView fresh() { return fresh; }

    private long lastBack;

    /** One press of Back can arrive twice on Android 16, as a key and as a call, so the second is dropped. */
    private void goBack() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastBack < 300) return;
        lastBack = now;
        dismiss();
    }

    private boolean gone(int my) { return my != epoch || closed || activity.isFinishing() || activity.isDestroyed(); }

    // ── Listening ──────────────────────────────────────────────────────

    /** The room is on the screen. */
    private void listen() {
        if (closed || waiting != null) return;
        epoch++;
        failures = 0;
        next(epoch);
        about(epoch);
    }

    /** The room or the app has left the screen: the waiting call ends, and nothing is asked. */
    private void pause() {
        epoch++;
        if (waiting != null) waiting.end();
        waiting = null;
        loadingOlder = false;
        main.removeCallbacksAndMessages(null);
    }

    private void next(int my) { next(my, HostedApi.WAIT_SECONDS); }

    private void next(int my, int wait) {
        if (gone(my)) return;
        final HostedApi.Call call = waiting = new HostedApi.Call();
        final HostedCore.Reader from = reader;
        // After trouble the first call comes back at once, so the line about it goes as soon as it is over.
        final int seconds = failures > 0 ? 0 : wait;
        if (!from.loaded()) { top.setText("One moment\u2026"); }
        Community.run(activity, api -> api.messages(slug, from.cursor(), seconds, call), a -> {
            if (gone(my) || from != reader) return;
            boolean first = !reader.loaded();
            failures = 0;
            trouble = "";
            you = a.you;
            paused = a.paused();
            if (!a.roomName.isEmpty() && !a.roomName.equals(name)) { name = a.roomName; title.setText(name); }
            change(reader.apply(a), first || a.reset);
            for (HostedCore.Message m : a.messages) if (draft.is(m)) arrived();   // sent, and only the answer was lost
            if (!first && (about == null || !a.pinned.equals(pinnedId))) about(my);
            state();
            if (reader.items().size() > MOST && atEnd()) change(reader.trim(KEEP), false);
            next(my, a.more ? 0 : HostedApi.WAIT_SECONDS);
        }, p -> {
            if (gone(my) || from != reader) return;
            if (p.passing()) {
                failures++;
                trouble = reader.loaded() ? CommunityText.AGAIN : CommunityText.NO_ANSWER;
                if (!reader.loaded()) top.setText("");
                state();
                main.postDelayed(() -> next(my), HostedCore.pauseMs(failures, p.retryAfter));
                return;
            }
            problem(p, () -> next(my));
        });
    }

    /** A refusal that is about the room or the person: it is said once, and nothing more is asked. */
    private void problem(HostedApi.Problem p, Runnable again) {
        waiting = null;
        if (p.is("not_found")) {
            Community.left(activity, slug);
            dismiss();
            android.widget.Toast.makeText(activity, CommunityText.NOT_IN_ROOM, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        Community.explain(activity, p, true, again, words -> {
            trouble = words;
            if (!reader.loaded()) top.setText("");
            state();
        });
    }

    /** The helper and the pinned post are not in every answer. */
    private void about(int my) {
        Community.run(activity, api -> api.room(slug), r -> {
            if (gone(my)) return;
            HostedCore.Member was = about == null ? null : about.helper;
            about = r;
            if (r.helper != null && (was == null || !was.name.equals(r.helper.name))) requote();
            pinnedId = r.pinned == null ? "" : r.pinned.id;
            if (r.pinned != null) {
                android.text.SpannableString s = new android.text.SpannableString("Pinned   " + r.pinned.body.replaceAll("\\s+", " ").trim());
                s.setSpan(new android.text.style.ForegroundColorSpan(LAVENDER), 0, 6, 0);
                s.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, 6, 0);
                pinned.setText(s);
            }
            pinned.setVisibility(r.pinned == null ? View.GONE : View.VISIBLE);
            box.setHint(CommunityText.hint(r.helper == null || r.helper.blocked ? null : r.helper.name));
            state();
        }, p -> { });   // the call for the posts says what is wrong
    }

    /** The posts were here before the room said who its helper is: quotes of it get their label. */
    private void requote() {
        List<HostedCore.Op> ops = new ArrayList<>();
        for (HostedCore.Item i : reader.items()) if (i.view != null && i.message.reply != null) ops.add(new HostedCore.Op(HostedCore.Op.CHANGE, i, null, false));
        if (!ops.isEmpty()) change(ops, false);
    }

    /** Older posts, while the person scrolls up. The waiting call goes on meanwhile. */
    private void older() {
        if (loadingOlder || olderFailed || !reader.older() || closed) return;
        loadingOlder = true;
        top.setText("Earlier posts\u2026");
        final int my = epoch;
        final HostedCore.Reader from = reader;
        final String before = reader.before();
        Community.run(activity, api -> api.older(slug, before), a -> {
            if (gone(my) || from != reader) return;
            loadingOlder = false;
            change(reader.older(a), false);
            topLine();
            scroll.post(() -> { if (scroll.getScrollY() < scroll.getHeight()) older(); });
        }, p -> {
            if (gone(my) || from != reader) return;
            loadingOlder = false;
            olderFailed = true;
            topLine();
        });
    }

    private void topLine() {
        top.setText(olderFailed ? CommunityText.LATER : !reader.loaded() || reader.older() ? "" : reader.items().isEmpty() ? "No posts yet. Say hello." : "This is the beginning of the room.");
        top.setClickable(olderFailed);
    }

    // ── The line on top ────────────────────────────────────────────────

    private void state() {
        boolean silenced = HostedCore.millis(you.silencedUntil) > System.currentTimeMillis();
        boolean fine = trouble.isEmpty() && !paused && !silenced;
        status.setText(!trouble.isEmpty() ? trouble : paused ? CommunityText.PAUSED : silenced ? CommunityText.silenced(you.silencedUntil, ZoneId.systemDefault()) : CommunityText.EVERYBODY);
        dot.setBackground(round(fine ? GREEN : AMBER, 0, 4));
        notice.setVisibility(you.notices > 0 ? View.VISIBLE : View.GONE);
    }

    /** The page "From the team" was read. */
    static void noticesRead() {
        if (shown == null) return;
        shown.notice.setVisibility(View.GONE);
    }

    private void toPinned() {
        if (about == null || about.pinned == null) return;
        HostedCore.Item i = reader.byId(about.pinned.id);
        if (i != null && i.view != null) { to((View) i.view); return; }
        new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(about.pinned.who()).setMessage(about.pinned.body).setPositiveButton("Close", null).show();
    }

    // ── Posts ──────────────────────────────────────────────────────────

    /** Makes the changes. What the person reads stays where it is; at the end of the list the newest one comes into view. */
    private void change(List<HostedCore.Op> ops, boolean end) {
        final boolean follow = end || atEnd();
        View anchor = null;
        for (HostedCore.Item i : reader.items()) {
            View v = (View) i.view;
            if (v == null || v.getParent() != posts || top(v) + v.getHeight() <= scroll.getScrollY()) continue;
            boolean redrawn = false;
            for (HostedCore.Op op : ops) if (op.item == i && op.kind == HostedCore.Op.CHANGE) redrawn = true;
            if (redrawn) continue;
            anchor = v;
            break;
        }
        final View held = anchor;
        final int was = held == null ? 0 : top(held) - scroll.getScrollY();
        boolean news = false;
        for (HostedCore.Op op : ops) {
            View v = (View) op.item.view;
            switch (op.kind) {
                case HostedCore.Op.REMOVE:
                    posts.removeView(v);
                    if (draft.reply != null && draft.reply.id.equals(op.item.message.id)) reply(null);
                    break;
                case HostedCore.Op.CHANGE: {
                    int at = posts.indexOfChild(v);
                    if (at < 0) break;
                    posts.removeViewAt(at);
                    View now = post(op.item.message);
                    op.item.view = now;
                    posts.addView(now, at, wide());
                    break;
                }
                default: {
                    View now = post(op.item.message);
                    op.item.view = now;
                    int at = op.next == null ? -1 : posts.indexOfChild((View) op.next.view);
                    if (at < 0) posts.addView(now, wide()); else posts.addView(now, at, wide());
                    news |= op.fresh;
                }
            }
        }
        topLine();
        if (news && !follow) fresh.setVisibility(View.VISIBLE);
        if (ops.isEmpty() && !end) { if (follow) read(); return; }
        scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                if (follow) toEnd();
                else if (held != null && held.getParent() == posts) scroll.scrollTo(0, top(held) - was);
                if (scroll.getScrollY() < scroll.getHeight()) scroll.post(CommunityRoom.this::older);   // a short page: the one before comes too
                return true;
            }
        });
    }

    private int top(View post) { return posts.getTop() + post.getTop(); }

    private boolean atEnd() {
        View inside = scroll.getChildAt(0);
        return inside == null || inside.getHeight() - scroll.getHeight() - scroll.getScrollY() < dp(60);
    }

    private void toEnd() {
        View inside = scroll.getChildAt(0);
        scroll.scrollTo(0, Math.max(0, inside.getHeight() - scroll.getHeight()));
        fresh.setVisibility(View.GONE);
        read();
    }

    private void to(View post) { scroll.smoothScrollTo(0, Math.max(0, top(post) - dp(40))); }

    /** The person has the newest post in front. */
    private void read() {
        if (closed || !reader.loaded() || !dialog.isShowing()) return;
        HostedStore.seen(activity, slug, reader.newest());
        CommunityAlerts.opened(activity, slug);
    }

    private View post(HostedCore.Message m) {
        LinearLayout all = new LinearLayout(activity);
        all.setOrientation(LinearLayout.VERTICAL);
        all.setGravity(m.mine ? Gravity.END : Gravity.START);
        LinearLayout bubble = new LinearLayout(activity);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(dp(14), dp(9), dp(14), dp(10));
        if (m.mine) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{HostedPage.PINK, HostedPage.PURPLE});
            g.setCornerRadius(dp(18));
            bubble.setBackground(g);
        } else {
            GradientDrawable g = round(SURFACE, STRONG, 18);
            if (m.ai()) g.setStroke(dp(1), 0xFF7D7A90, dp(4), dp(3));   // an answer of a program does not look like a person's
            bubble.setBackground(g);
        }
        String time = HostedCore.when(m.createdAt, Instant.now(), ZoneId.systemDefault());
        if (!m.mine) {
            FlowRow head = new FlowRow(activity, dp(7));
            TextView who = text(m.who(), 13, m.ai() ? SOFT : LAVENDER, true);
            head.addView(who);
            if (m.team()) head.addView(tag(CommunityText.TEAM, true));
            if (m.ai()) head.addView(tag(CommunityText.NOT_A_PERSON, false));
            if (!m.phone.isEmpty()) head.addView(text(m.phone, 12, MUTED, false));
            head.addView(text(m.left ? CommunityText.LEFT + ", " + time : time, 12, MUTED, false));
            head.setOnClickListener(v -> CommunityPages.person(activity, slug, new HostedCore.Member(m), m));
            bubble.addView(head, small());
        } else {
            TextView t = text(m.phone.isEmpty() ? time : m.phone + ", " + time, 12, 0xB3FFFFFF, false);
            bubble.addView(t, small());
        }
        if (m.reply != null) bubble.addView(quote(m.reply), quoted());
        TextView words = text(m.body, 15.5f, Color.WHITE, false);
        words.setPadding(0, dp(3), 0, 0);
        words.setLineSpacing(0, 1.08f);
        bubble.addView(words, small());
        bubble.setOnClickListener(v -> menu(m));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.setMargins(m.mine ? dp(44) : 0, dp(4), m.mine ? 0 : dp(44), 0);
        all.addView(bubble, bp);
        if (m.hidden) {
            TextView h = text(CommunityText.HIDDEN, 13, AMBER, false);
            h.setGravity(Gravity.END);
            h.setPadding(dp(44), dp(4), dp(4), 0);
            all.addView(h);
        }
        LinearLayout foot = new LinearLayout(activity);
        foot.addView(icon(R.drawable.room_reply, "Reply to " + (m.mine ? "yourself" : m.who()), () -> reply(m)));
        foot.addView(icon(R.drawable.room_more, m.mine ? "Copy or delete this message" : "Report or block, for this message by " + m.who(), () -> menu(m)));
        all.addView(foot, small());
        return all;
    }

    private View icon(int image, String says, Runnable tap) {
        ImageView b = new ImageView(activity);
        b.setImageResource(image);
        b.setColorFilter(SOFT);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setMinimumWidth(dp(44));
        b.setMinimumHeight(dp(40));
        b.setContentDescription(says);
        b.setOnClickListener(v -> tap.run());
        return b;
    }

    private TextView tag(String s, boolean team) {
        TextView t = text(s, 11, team ? Color.WHITE : LAVENDER, true);
        t.setPadding(dp(8), dp(1), dp(8), dp(2));
        if (team) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{HostedPage.PINK, HostedPage.PURPLE});
            g.setCornerRadius(dp(9));
            t.setBackground(g);
        } else t.setBackground(round(0, LAVENDER, 9));
        return t;
    }

    private View quote(HostedCore.Reply r) {
        LinearLayout q = new LinearLayout(activity);
        q.setOrientation(LinearLayout.VERTICAL);
        q.setBackground(round(RAISED, STRONG, 10));
        q.setPadding(dp(10), dp(5), dp(10), dp(6));
        HostedCore.Item i = reader.byId(r.id);
        String who = i != null ? i.message.who() : r.who(about == null ? null : about.helper);
        TextView n = text(who, 12, LAVENDER, true);
        q.addView(n, small());
        TextView w = text(r.body.replaceAll("\\s+", " ").trim(), 13, SOFT, false);
        w.setMaxLines(2);
        w.setEllipsize(TextUtils.TruncateAt.END);
        q.addView(w, small());
        q.setContentDescription("Answers " + who + ": " + r.body);
        q.setOnClickListener(v -> {
            HostedCore.Item at = reader.byId(r.id);
            if (at != null && at.view != null) to((View) at.view);
            else new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(who).setMessage(r.body).setPositiveButton("Close", null).show();
        });
        return q;
    }

    private LinearLayout.LayoutParams quoted() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(3));
        return lp;
    }

    /** What can be done with a post: tapped, or opened with its three dots. */
    private void menu(HostedCore.Message m) {
        List<String> names = new ArrayList<>();
        List<Runnable> does = new ArrayList<>();
        names.add("Copy");
        does.add(() -> HostedPage.copy(activity, "Message", m.body, false));
        names.add("Reply");
        does.add(() -> reply(m));
        if (m.mine) {
            names.add("Delete");
            does.add(() -> HostedPage.ask(activity, CommunityText.DELETE_TITLE, CommunityText.DELETE, "Delete", () -> delete(m)));
        } else {
            HostedCore.Member who = new HostedCore.Member(m);
            names.add("Report");
            does.add(() -> CommunityPages.report(activity, slug, m, who));
            if (!m.team()) {
                names.add("Block " + m.who());
                does.add(() -> CommunityPages.askBlock(activity, slug, who, null));
            }
            names.add("About " + m.who());
            does.add(() -> CommunityPages.person(activity, slug, who, m));
        }
        TextView head = text((m.mine ? "You" : m.who()) + ": " + m.body.replaceAll("\\s+", " ").trim(), 14, MUTED, false);
        head.setSingleLine(true);
        head.setEllipsize(TextUtils.TruncateAt.END);
        head.setPadding(dp(24), dp(18), dp(24), dp(8));
        new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert).setCustomTitle(head)
                .setItems(names.toArray(new String[0]), (d, i) -> does.get(i).run()).show();
    }

    private void delete(HostedCore.Message m) {
        CommunityPages.act(activity, api -> { HostedSteps.deletePost(api, slug, m.id); return true; }, () -> {
            if (!closed) change(reader.deleted(m.id), false);
        });
    }

    /** A page opens over the room: its keyboard goes first, or it would still take the next press of Back for itself. */
    static void quiet() {
        CommunityRoom r = shown;
        if (r == null || r.closed) return;
        r.activity.getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(r.box.getWindowToken(), 0);
        r.box.clearFocus();
    }

    /** Someone was blocked, here or on a page above: what they wrote goes from the screen, also where it is quoted. */
    static void blocked(HostedCore.Member m) {
        CommunityRoom r = shown;
        if (r == null || r.closed) return;
        r.change(r.reader.hide(m.id, m.handle), false);
        r.about(r.epoch);   // it may have been the helper
    }

    /** Someone was unblocked: the room is read again from the start. */
    static void again() {
        CommunityRoom r = shown;
        if (r == null || r.closed) return;
        r.pause();
        r.reader = new HostedCore.Reader();
        r.posts.removeAllViews();
        r.olderFailed = false;
        if (r.scroll.getWindowVisibility() == View.VISIBLE) r.listen();
    }

    // ── Writing ────────────────────────────────────────────────────────

    private void typed() {
        int n = draft.words.length(), most = HostedStore.maxChars(activity);
        counter.setVisibility(n > most - 200 ? View.VISIBLE : View.GONE);
        counter.setText(CommunityText.count(n, most));
        counter.setTextColor(n > most ? HostedPage.RED : MUTED);
        boolean can = !draft.words.trim().isEmpty() && !sending;
        send.setEnabled(can);
        GradientDrawable g = can ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{HostedPage.PINK, HostedPage.PURPLE}) : round(RAISED, 0, 22);
        g.setCornerRadius(dp(22));
        send.setBackground(g);
        send.setTextColor(can ? Color.WHITE : 0xFF77738A);
    }

    private void reply(HostedCore.Message m) {
        draft.reply = m;
        replyRow.setVisibility(m == null ? View.GONE : View.VISIBLE);
        if (m == null) return;
        replying.setText("Replying to " + (m.mine ? "yourself" : m.who()) + ": " + m.body.replaceAll("\\s+", " ").trim());
        if (!dialog.isShowing()) return;
        box.requestFocus();
        android.view.inputmethod.InputMethodManager keys = activity.getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keys != null) keys.showSoftInput(box, 0);
    }

    private void say(String s) {
        error.setText(s);
        error.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** The words stay in the box until the server has them. */
    private void send() {
        String words = draft.words.trim();
        if (sending || words.isEmpty()) return;
        if (paused) { say(CommunityText.PAUSED); return; }
        if (words.length() > HostedStore.maxChars(activity)) { say("This message is too long. Please make it shorter."); return; }
        say("");
        sending = true;
        typed();
        final String once = draft.once(), to = draft.reply == null ? null : draft.reply.id;
        final HostedCore.Reader into = reader;
        Community.run(activity, api -> api.post(slug, words, once, to, you.member), m -> {
            sending = false;
            if (draft.is(m)) arrived();
            typed();
            if (closed) return;
            if (into == reader && reader.loaded()) change(reader.sent(m), true);
            HostedCore.Member helper = about == null ? null : about.helper;
            if (helper != null && helper.blocked && CommunityText.calls(words, helper.name)) say(CommunityText.helperBlocked(helper.name));
        }, p -> {
            sending = false;
            typed();
            if (closed) return;
            if (p.is(HostedApi.Problem.OFFLINE) || p.is(HostedApi.Problem.ANSWER)) { if (draft.words.trim().equals(words)) say(CommunityText.NOT_SENT); return; }
            if (p.is("not_found")) { problem(p, () -> { }); return; }
            Community.explain(activity, p, true, this::send, this::say);
        });
    }

    /** The words of the box are in the room. */
    private void arrived() {
        draft.arrived();
        if (!box.getText().toString().equals(draft.words)) box.setText(draft.words);
        reply(null);
        say("");
    }

    // ── Small things ───────────────────────────────────────────────────

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private LinearLayout.LayoutParams wide() { return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); }

    /** As wide as its words. In a bubble, a child as wide as the bubble would keep the height of a wider one and lose its last line. */
    private static LinearLayout.LayoutParams small() { return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); }

    private GradientDrawable round(int fill, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(1, stroke);
        return g;
    }

    private int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }
}
