package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/** Under a room message: its reactions, the two small buttons for reacting and replying, and the six emojis while open. */
final class RoomFoot extends LinearLayout {
    private static final int LAVENDER = 0xFFE6B8FF, SOFT = 0xFFD2D0DC, MUTED = 0xFF9894A8, SURFACE = 0xFF1E1E2B, LINE = 0x29FFFFFF,
            MINE = 0x59C71585, MINE_LINE = 0xFFFF69B4;

    interface Host {
        void react(RoomFoot foot, String emoji);
        void reply(RoomFoot foot);
        /** The emojis of this message were asked for, or are to go. */
        void pick(RoomFoot foot);
    }

    /** As the server last sent it. */
    RoomTalkCore.Message message;
    /** The top of the message this belongs to. */
    final View first;
    private final Activity activity;
    private final RoomReactions reactions;
    private final Host host;
    private final boolean own;
    private final Flow line;
    private final View react, reply;
    private LinearLayout picker;
    private String drawn;

    RoomFoot(Activity activity, RoomTalkCore.Message message, View first, boolean own, RoomReactions reactions, Host host) {
        super(activity);
        this.activity = activity;
        this.message = message;
        this.first = first;
        this.own = own;
        this.reactions = reactions;
        this.host = host;
        setOrientation(VERTICAL);
        setGravity(own ? Gravity.END : Gravity.START);
        line = new Flow(activity, own);
        react = button(R.drawable.room_react, "React to " + who() + "'s message", v -> host.pick(this));
        reply = button(R.drawable.room_reply, "Reply to " + who(), v -> host.reply(this));
        line.addView(react);
        line.addView(reply);
        addView(line, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        refresh();
    }

    String who() { return name(message.fromName.isEmpty() ? message.sender : message.fromName); }

    static String name(String handle) {
        String n = handle.replaceFirst("^@", "");
        return n.isEmpty() ? "Someone" : n;
    }

    /** True when the reactions on the screen are not the ones to show: refresh draws them. */
    boolean stale() { return !key().equals(drawn); }

    private String key() {
        StringBuilder k = new StringBuilder();
        for (Map.Entry<String, List<String>> r : reactions.shown(message.id).entrySet()) {
            k.append(r.getKey()).append(r.getValue().size()).append(reactions.mine(message.id, r.getKey()) ? '+' : ' ');
        }
        return k.toString();
    }

    void refresh() {
        drawn = key();
        // The two buttons stay as they are: a finger may be on one just now.
        for (int i = line.getChildCount() - 1; i >= 0; i--) if (line.getChildAt(i) != react && line.getChildAt(i) != reply) line.removeViewAt(i);
        int at = own ? 0 : line.getChildCount();
        for (Map.Entry<String, List<String>> r : reactions.shown(message.id).entrySet()) line.addView(pill(r.getKey(), r.getValue().size()), at++);
        if (picker != null) for (int i = 0; i < picker.getChildCount(); i++) mark(picker.getChildAt(i), RoomReactions.EMOJIS[i]);
    }

    boolean open() { return picker != null; }

    void open(boolean show) {
        if (show == open()) return;
        if (!show) {
            removeView(picker);
            picker = null;
            return;
        }
        picker = new LinearLayout(activity);
        picker.setBackground(box(SURFACE, LINE, dp(22)));
        for (String emoji : RoomReactions.EMOJIS) {
            TextView e = new TextView(activity);
            e.setText(emoji);
            e.setTextSize(20);
            e.setTextColor(Color.WHITE);
            e.setGravity(Gravity.CENTER);
            e.setOnClickListener(v -> host.react(this, emoji));
            mark(e, emoji);
            picker.addView(e, new LayoutParams(dp(44), dp(44)));
        }
        addView(picker, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void mark(View e, String emoji) {
        boolean mine = reactions.mine(message.id, emoji);
        e.setBackground(mine ? box(MINE, MINE_LINE, dp(22)) : null);
        e.setContentDescription(mine ? "Remove your " + emoji : "React with " + emoji);
    }

    private View pill(String emoji, int count) {
        boolean mine = reactions.mine(message.id, emoji);
        TextView p = new TextView(activity);
        p.setText(emoji + " " + count);
        p.setTextSize(13);
        p.setTextColor(mine ? Color.WHITE : SOFT);
        p.setGravity(Gravity.CENTER);
        p.setMinHeight(dp(40));
        p.setMinWidth(dp(48));
        // The pill is drawn smaller than what a finger can hit.
        p.setBackground(new InsetDrawable(box(mine ? MINE : SURFACE, mine ? MINE_LINE : LINE, dp(15)), dp(2), dp(5), dp(2), dp(5)));
        p.setPadding(dp(11), 0, dp(11), 0);
        p.setContentDescription(emoji + " " + count + (mine ? ", with yours. Tap to remove yours." : ". Tap to add yours."));
        p.setOnClickListener(v -> host.react(this, emoji));
        p.setOnLongClickListener(v -> {
            StringBuilder names = new StringBuilder();
            boolean me = false;
            for (String h : reactions.shown(message.id).getOrDefault(emoji, java.util.Collections.emptyList())) {
                if (!reactions.isMe(h)) names.append(names.length() == 0 ? "" : "\n").append(name(h));
                else me = true;
            }
            if (me) names.insert(0, names.length() == 0 ? "You" : "You\n");
            new AlertDialog.Builder(activity).setTitle(emoji).setMessage(names).setPositiveButton("Close", null).show();
            return true;
        });
        return p;
    }

    private View button(int icon, String says, OnClickListener tapped) {
        ImageView b = new ImageView(activity);
        b.setImageResource(icon);
        b.setColorFilter(MUTED);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setMinimumWidth(dp(40));
        b.setMinimumHeight(dp(40));
        b.setContentDescription(says);
        b.setOnClickListener(tapped);
        return b;
    }

    /** The message that another one answers: its name and one or two lines. */
    static View quote(Activity activity, String who, RoomTalkCore.Reply reply, Runnable tapped) {
        float density = activity.getResources().getDisplayMetrics().density;
        LinearLayout q = new LinearLayout(activity);
        q.setOrientation(VERTICAL);
        q.setBackground(box(SURFACE, LINE, (int) (10 * density)));
        q.setPadding((int) (10 * density), (int) (5 * density), (int) (10 * density), (int) (6 * density));
        q.addView(text(activity, who, 12, LAVENDER, 1));
        q.addView(text(activity, reply.line(), 13, SOFT, 2));
        q.setContentDescription("Answers " + who + ": " + reply.line());
        q.setOnClickListener(v -> tapped.run());
        return q;
    }

    static TextView text(Activity activity, String words, int size, int color, int lines) {
        TextView t = new TextView(activity);
        t.setText(words);
        t.setTextSize(size);
        t.setTextColor(color);
        if (color == LAVENDER) t.setTypeface(null, Typeface.BOLD);
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private static GradientDrawable box(int fill, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        g.setStroke(1, stroke);
        return g;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** One line that goes on below when the reactions are many. */
    private static final class Flow extends ViewGroup {
        private final boolean end;

        Flow(Activity activity, boolean end) {
            super(activity);
            this.end = end;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            for (int i = 0; i < getChildCount(); i++) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
            setMeasuredDimension(width, lay(width, false));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { lay(r - l, true); }

        private int lay(int width, boolean place) {
            int y = 0;
            for (int i = 0; i < getChildCount(); ) {
                int used = 0, high = 0, to = i;
                for (; to < getChildCount(); to++) {
                    View c = getChildAt(to);
                    if (to > i && used + c.getMeasuredWidth() > width) break;
                    used += c.getMeasuredWidth();
                    high = Math.max(high, c.getMeasuredHeight());
                }
                int x = end ? width - used : 0;
                for (; i < to; i++) {
                    View c = getChildAt(i);
                    if (place) c.layout(x, y, x + c.getMeasuredWidth(), y + c.getMeasuredHeight());
                    x += c.getMeasuredWidth();
                }
                y += high;
            }
            return y;
        }
    }
}
