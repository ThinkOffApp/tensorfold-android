package com.thinkoff.tensorfold;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The community on top of the Rooms page: the invitation, which is fixed text and asks nobody anything, or the rooms of
 * the community that this person is in, each with its last post. Main thread only.
 */
final class CommunityCard {
    /** A look at a room not long ago. In memory only. */
    private static final class Peek {
        final String line;
        final long seq, at = SystemClock.elapsedRealtime();
        final int notices;

        Peek(HostedCore.Answer a) {
            HostedCore.Message m = null;
            for (HostedCore.Message x : a.messages) if (!x.deleted && (m == null || x.seq > m.seq)) m = x;
            line = m == null ? "No posts yet" : (m.mine ? "You" : m.who()) + ": " + m.body.replaceAll("\\s+", " ").trim();
            seq = m == null ? 0 : m.seq;
            notices = a.you.notices;
        }
    }

    private static final Map<String, Peek> PEEKS = new HashMap<>();
    private static final long FRESH_MS = 20_000;

    private final Activity activity;
    private final LinearLayout into;
    /** The person's own Rooms are on this page too: the invitation is lower then, so they do not move out of sight. */
    final boolean small;
    private int shown;

    CommunityCard(Activity activity, LinearLayout into, boolean small) {
        this.activity = activity;
        this.into = into;
        this.small = small;
    }

    /** Draws it as it is now, and asks the server only for somebody who is in the community. */
    void show() {
        if (activity.isDestroyed()) return;
        final int my = ++shown;
        into.removeAllViews();
        if (!Community.on()) return;
        List<HostedStore.Place> rooms = HostedStore.rooms(activity);
        if (HostedStore.suspended(activity)) {
            head();
            into.addView(HostedPage.row(activity, CommunityText.NAME, CommunityText.CLOSED_ROW, () -> CommunityPages.team(activity)), wide(6));
        } else if (rooms.isEmpty()) {
            into.addView(invitation(), wide(4));
        } else {
            head();
            for (HostedStore.Place p : rooms) room(p, my);
        }
    }

    /** After a room was looked at or something changed in it: the next look asks again. */
    static void stale() { PEEKS.clear(); }

    private void head() {
        TextView t = HostedPage.text(activity, "Community", 13, HostedPage.MUTED, true);
        t.setPadding(dp(6), dp(4), dp(6), dp(2));
        into.addView(t);
    }

    private View invitation() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(small ? 12 : 18), dp(18), dp(small ? 10 : 14));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF35122F, 0xFF15151E, 0xFF15151E});
        g.setCornerRadius(dp(16));
        g.setStroke(1, 0x66C71585);
        card.setBackground(g);
        if (!small) {
            ImageView icon = new ImageView(activity);
            icon.setImageResource(R.drawable.community_bubbles);
            icon.setColorFilter(HostedPage.LAVENDER);
            card.addView(icon, new LinearLayout.LayoutParams(dp(34), dp(28)));
        }
        TextView title = HostedPage.text(activity, CommunityText.CARD_TITLE, small ? 17 : 20, Color.WHITE, true);
        card.addView(title);
        card.addView(HostedPage.text(activity, CommunityText.CARD, small ? 14 : 15, HostedPage.SOFT, false));
        LinearLayout.LayoutParams lp = wide(8);
        card.addView(HostedPage.go(activity, CommunityText.CARD_BUTTON, () -> CommunityPages.open(activity)), lp);
        TextView under = HostedPage.text(activity, CommunityText.CARD_UNDER, 13, HostedPage.MUTED, false);
        under.setGravity(Gravity.CENTER_HORIZONTAL);
        under.setPadding(0, dp(8), 0, dp(2));
        card.addView(under, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private void room(HostedStore.Place p, int my) {
        LinearLayout item = new LinearLayout(activity);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(dp(16), dp(10), dp(16), dp(10));
        item.setBackground(HostedPage.box(activity, HostedPage.SURFACE));
        item.setOnClickListener(v -> CommunityRoom.open(activity, p.slug, p.name));
        LinearLayout top = new LinearLayout(activity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = HostedPage.text(activity, p.name, 17, Color.WHITE, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView fresh = HostedPage.text(activity, "new", 13, HostedPage.LAVENDER, true);
        fresh.setPadding(dp(10), 0, 0, 0);
        top.addView(fresh);
        item.addView(top);
        TextView line = HostedPage.text(activity, "", 14, HostedPage.MUTED, false);
        line.setSingleLine(true);
        line.setEllipsize(TextUtils.TruncateAt.END);
        line.setPadding(0, 0, 0, dp(4));
        item.addView(line);
        TextView wrote = HostedPage.text(activity, CommunityText.WROTE, 14, HostedPage.LAVENDER, true);
        wrote.setMinHeight(dp(44));
        wrote.setGravity(Gravity.CENTER_VERTICAL);
        wrote.setOnClickListener(v -> CommunityPages.team(activity));
        item.addView(wrote);
        into.addView(item, wide(6));
        Runnable draw = () -> {
            Peek k = PEEKS.get(p.slug);
            if (k != null) line.setText(k.line);
            fresh.setVisibility(k != null && HostedCore.unread(k.seq, HostedStore.seen(activity, p.slug)) ? View.VISIBLE : View.GONE);
            wrote.setVisibility(k != null && k.notices > 0 ? View.VISIBLE : View.GONE);
        };
        draw.run();
        Peek known = PEEKS.get(p.slug);
        if (known != null && SystemClock.elapsedRealtime() - known.at < FRESH_MS) return;
        if (known == null) line.setText("One moment\u2026");
        Community.run(activity, api -> api.newest(p.slug), a -> {
            PEEKS.put(p.slug, new Peek(a));
            if (my == shown) draw.run();
        }, no -> {
            if (my != shown || activity.isDestroyed()) return;
            if (no.is("not_found")) { Community.left(activity, p.slug); return; }
            if (no.is("key") || no.is("signed_out") || no.is("suspended")) {
                // Nothing opens by itself over the Rooms page: the card says it, and a tap leads on.
                if (no.is("key") && HostedStore.deleting(activity)) Community.deleted(activity);
                else if (!no.is("suspended")) HostedStore.signedOut(activity);
                show();
                return;
            }
            if (known == null) line.setText(CommunityText.says(no, true, java.time.ZoneId.systemDefault()));
        });
    }

    private LinearLayout.LayoutParams wide(int above) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(above), 0, dp(6));
        return lp;
    }

    private int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }
}
