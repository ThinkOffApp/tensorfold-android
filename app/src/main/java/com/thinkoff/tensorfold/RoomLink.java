package com.thinkoff.tensorfold;

import android.app.Activity;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.ClickableSpan;
import android.text.style.MetricAffectingSpan;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

/** A web address in a room message; it opens in the browser only when the person taps it (or picks it in TalkBack). */
final class RoomLink extends ClickableSpan {
    private final Activity activity;
    private final String url;

    RoomLink(Activity activity, String url) {
        this.activity = activity;
        this.url = url;
    }

    @Override public void onClick(View v) { if (RoomAttach.web(url)) RoomAttach.view(activity, url); }

    /**
     * Only looks at the touches and lets the text have them all: Android's LinkMovementMethod would take away selecting
     * and copying. A long press, a scroll and a tap that ends a selection are not for the link.
     */
    static void tappable(TextView text, int color) {
        text.setLinkTextColor(color);
        text.setCustomSelectionActionModeCallback(new CopyLink(text));
        final int slop = ViewConfiguration.get(text.getContext()).getScaledTouchSlop();
        text.setOnTouchListener(new View.OnTouchListener() {
            private RoomLink down;
            private float x, y;

            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        down = text.hasSelection() ? null : at(text, e);
                        x = e.getX();
                        y = e.getY();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(e.getX() - x) > slop || Math.abs(e.getY() - y) > slop) down = null;
                        break;
                    case MotionEvent.ACTION_UP:
                        RoomLink link = down;
                        down = null;
                        if (link != null && link.same(at(text, e))
                                && e.getEventTime() - e.getDownTime() < ViewConfiguration.getLongPressTimeout()) link.onClick(text);
                        break;
                    default:   // a second finger, or the list scrolls
                        down = null;
                }
                return false;
            }
        });
    }

    /** Qwen's answer is drawn anew with each word, also between the finger's down and up. */
    private boolean same(RoomLink other) { return other != null && url.equals(other.url); }

    /** The link whose letters are under the finger, not only the nearest one. */
    private static RoomLink at(TextView t, MotionEvent e) {
        Layout l = t.getLayout();
        if (l == null || !(t.getText() instanceof Spanned)) return null;
        float x = e.getX() - t.getTotalPaddingLeft() + t.getScrollX(), y = e.getY() - t.getTotalPaddingTop() + t.getScrollY();
        if (y < 0 || y >= l.getHeight()) return null;
        int line = l.getLineForVertical((int) y);
        if (x < l.getLineLeft(line) || x > l.getLineRight(line)) return null;
        int i = l.getOffsetForHorizontal(line, x);
        if (i > l.getLineStart(line) && x < l.getPrimaryHorizontal(i)) i--;
        RoomLink[] links = ((Spanned) t.getText()).getSpans(i, i + 1, RoomLink.class);
        return links.length == 0 ? null : links[0];
    }

    /** "Copy link" next to "Copy" when a link is selected: the address behind [text](address) is not on the screen. */
    private static final class CopyLink implements ActionMode.Callback {
        private static final int ID = 0x4C4B, BEHIND_COPY = 5;
        private final TextView text;

        CopyLink(TextView text) { this.text = text; }

        @Override public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            menu.add(Menu.NONE, ID, BEHIND_COPY, "Copy link").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            return true;
        }

        @Override public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            MenuItem item = menu.findItem(ID);
            if (item != null) item.setVisible(!selected().isEmpty());
            return true;
        }

        @Override public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            if (item.getItemId() != ID) return false;
            String links = selected();
            try {
                if (!links.isEmpty()) text.getContext().getSystemService(android.content.ClipboardManager.class)
                        .setPrimaryClip(android.content.ClipData.newPlainText("link", links));
            } catch (RuntimeException tooLong) {
                android.widget.Toast.makeText(text.getContext(), "Too much to copy.", android.widget.Toast.LENGTH_SHORT).show();
            }
            mode.finish();
            return true;
        }

        @Override public void onDestroyActionMode(ActionMode mode) { }

        /** The addresses that the selection touches, one on a line. */
        private String selected() {
            int a = text.getSelectionStart(), b = text.getSelectionEnd();
            if (a < 0 || b < 0 || a == b || !(text.getText() instanceof Spanned)) return "";
            Spanned s = (Spanned) text.getText();
            int from = Math.min(a, b), to = Math.max(a, b);
            java.util.LinkedHashSet<String> urls = new java.util.LinkedHashSet<>();
            for (RoomLink link : s.getSpans(from, to, RoomLink.class)) {
                if (s.getSpanStart(link) < to && s.getSpanEnd(link) > from) urls.add(link.url);
            }
            return String.join("\n", urls);
        }
    }

    /**
     * The same looks, but only on this screen. Android copies its own styles along with the words, and white bold words
     * are not to be seen in another app's white text field.
     */
    static CharSequence plainToCopy(Spanned styled) {
        SpannableString s = new SpannableString(styled.toString());
        for (CharacterStyle c : styled.getSpans(0, styled.length(), CharacterStyle.class)) {
            s.setSpan(c instanceof RoomLink ? c : new Look(c), styled.getSpanStart(c), styled.getSpanEnd(c), styled.getSpanFlags(c));
        }
        return s;
    }

    private static final class Look extends MetricAffectingSpan {
        private final CharacterStyle style;

        Look(CharacterStyle style) { this.style = style; }

        @Override public void updateDrawState(TextPaint p) { style.updateDrawState(p); }

        @Override public void updateMeasureState(TextPaint p) {
            if (style instanceof MetricAffectingSpan) ((MetricAffectingSpan) style).updateMeasureState(p);
        }
    }
}
