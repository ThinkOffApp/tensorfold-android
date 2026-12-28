package com.thinkoff.tensorfold;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Supplier;

/** One expandable disclosure per thought or tool turn, updated in request order. */
final class ChatDisclosure {
    final LinearLayout panel;
    final TextView body;
    private final Button header;
    private boolean expanded;
    private ValueAnimator drawer;
    private final TextView primary, preview;
    private final View summaryRow;
    private final HorizontalScrollView scroller;
    private final PhosphorText phosphor, previewPhosphor;
    private final GradientDrawable chipShape = new GradientDrawable();
    private final ValueAnimator activity = ValueAnimator.ofFloat(0f, 1f);
    private Supplier<String> content;
    private boolean touched, initialized, working, isTool;
    private String icon = "💭", thoughtText = "";
    private long startedAt, durationMs;

    ChatDisclosure(LinearLayout card, TextView primary, boolean animate) {
        this.primary = primary;
        panel = (LinearLayout) LayoutInflater.from(card.getContext())
                .inflate(R.layout.chat_disclosure, card, false);
        View topChild = primary;
        ViewParent parent = primary.getParent();
        while (parent instanceof ViewGroup && parent != card) {
            topChild = (View) parent;
            parent = parent.getParent();
        }
        int index = parent == card ? card.indexOfChild(topChild) : card.getChildCount();
        ViewGroup oldParent = (ViewGroup) primary.getParent();
        oldParent.removeView(primary);
        card.addView(panel, Math.max(0, index));
        header = panel.findViewById(R.id.detail_toggle);
        summaryRow = panel.findViewById(R.id.summary_row);
        scroller = panel.findViewById(R.id.summary_scroller);
        preview = panel.findViewById(R.id.summary_preview);
        body = panel.findViewById(R.id.detail_body);
        panel.addView(primary, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        primary.setVisibility(View.VISIBLE);
        phosphor = animate ? new PhosphorText(body) : null;
        previewPhosphor = animate ? new PhosphorText(preview) : null;
        header.setBackground(new RippleDrawable(ColorStateList.valueOf(0x407D65A8), chipShape, null));
        summaryRow.setOnClickListener(v -> header.performClick());
        preview.setOnClickListener(v -> header.performClick());
        header.setOnClickListener(v -> {
            touched = true;
            expand(!expanded);
        });
        body.setOnClickListener(v -> {
            if (expanded && !body.hasSelection()) {
                touched = true;
                expand(false);
            }
        });
        activity.setDuration(1200);
        activity.setRepeatMode(ValueAnimator.REVERSE);
        activity.setRepeatCount(ValueAnimator.INFINITE);
        activity.addUpdateListener(a -> paintActivity((float) a.getAnimatedValue()));
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { syncActivity(); }
            @Override public void onViewDetachedFromWindow(View v) { activity.cancel(); paintActivity(0f); }
        });
        paintActivity(0f);
        setChip("💭", false);
    }

    void placeBesideModel(LinearLayout modelRow) {
        panel.removeView(summaryRow);
        float density = header.getResources().getDisplayMetrics().density;
        int size = Math.round(28 * density);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Math.round(40 * density), size);
        params.setMarginStart(Math.round(6 * density));
        header.setMinWidth(0);
        header.setMinHeight(0);
        header.setMinimumWidth(0);
        header.setMinimumHeight(0);
        header.setPadding(0, 0, 0, 0);
        header.setTextSize(13);
        header.setLayoutParams(params);
        scroller.getLayoutParams().height = size;
        modelRow.addView(summaryRow, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        setChip(icon, expanded);
    }

    private void setChip(String symbol, boolean open) {
        icon = symbol;
        header.setText(symbol + (open ? " ▾" : " ▸"));
        androidx.core.view.ViewCompat.setStateDescription(header, open ? "Expanded" : "Collapsed");
        header.setContentDescription((symbol.equals("🔧") ? "Tool call" : "Thinking")
                + " details, tap to " + (open ? "collapse" : "expand")
                + (isTool ? ", " + summary : ""));
        header.setSelected(open);
    }

    private void expand(boolean open) {
        expanded = open;
        if (drawer != null) drawer.cancel();
        // The scrolling preview is a compact substitute for the detail, not a
        // second copy of it. Keep the disclosure control, but remove the
        // redundant preview as soon as the full content is opened.
        scroller.setVisibility(View.VISIBLE);
        if (open && content != null) {
            body.setText(content.get());
            content = null;
        }
        setChip(icon, open);
        if (!touched || panel.getWidth() == 0 || !ValueAnimator.areAnimatorsEnabled()) {
            finishDrawer();
            return;
        }
        int from = body.getVisibility() == View.GONE ? 0 : body.getHeight();
        body.setVisibility(View.VISIBLE);
        body.measure(View.MeasureSpec.makeMeasureSpec(panel.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int to = open ? body.getMeasuredHeight() : 0;
        body.getLayoutParams().height = from;
        drawer = ValueAnimator.ofInt(from, to);
        drawer.setDuration(160);
        drawer.addUpdateListener(frame -> {
            body.getLayoutParams().height = (int) frame.getAnimatedValue();
            body.requestLayout();
        });
        drawer.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (animation == drawer) finishDrawer();
            }
        });
        drawer.start();
    }

    private void finishDrawer() {
        drawer = null;
        body.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
        body.setVisibility(expanded ? View.VISIBLE : View.GONE);
        body.requestLayout();
    }

    private void initialize(boolean open) {
        if (!initialized) {
            initialized = true;
            expand(open);
        }
    }

    private void setPreview(String text, boolean follow) {
        if (previewPhosphor != null) previewPhosphor.show(text);
        else preview.setText(text);
        if (follow) scroller.post(() -> scroller.fullScroll(View.FOCUS_RIGHT));
    }

    private void setWorking(boolean active) {
        working = active;
        syncActivity();
    }

    private void syncActivity() {
        if (working && panel.isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled()) {
            if (!activity.isStarted()) activity.start();
        } else {
            activity.cancel();
            paintActivity(0f);
        }
    }

    private void paintActivity(float phase) {
        float fade = working ? (float) ((1 - Math.cos(Math.PI * phase)) / 2) : 0;
        int alpha = Math.round(0x24 + (0x65 - 0x24) * fade);
        chipShape.setColor((alpha << 24) | 0x9C7BE8);
        chipShape.setCornerRadius(header.getResources().getDisplayMetrics().density * 16);
        chipShape.setStroke(Math.round(header.getResources().getDisplayMetrics().density),
                (Math.round((0x28 + 0x58 * fade)) << 24) | 0xD8C9F2);
        header.invalidate();
    }

    void thought(String text, boolean live, ChatOptions.ThinkingDisplay display) {
        isTool = false;
        if (live) primary.setVisibility(View.GONE);
        thoughtText = text;
        setChip("💭", expanded);
        setWorking(live);
        initialize(display == ChatOptions.ThinkingDisplay.EXPANDED);
        renderThought();
    }

    void thoughtInfo(long start, long duration) {
        startedAt = start;
        durationMs = duration;
        renderThought();
    }

    private void renderThought() {
        if (isTool) return;
        setPreview(thoughtInfo(), false);
        String detail = thoughtText == null ? "" : thoughtText;
        CharSequence rendered = styledThought(detail);
        if (phosphor != null && expanded) phosphor.show(rendered);
        else body.setText(rendered);
    }

    /** Thinking remains a separate trace, but its expanded view uses the same readable markdown treatment as replies. */
    private CharSequence styledThought(String text) {
        return ChatActivity.styled(text);
    }

    private String thoughtInfo() {
        java.text.DateFormat fmt = android.text.format.DateFormat.getTimeFormat(body.getContext());
        long shownDuration = working && startedAt > 0
                ? Math.max(durationMs, System.currentTimeMillis() - startedAt) : durationMs;
        String elapsed = shownDuration < 1000 ? shownDuration + " ms"
                : String.format(java.util.Locale.getDefault(), "%.1f s", shownDuration / 1000.0);
        String started = startedAt == 0 ? "" : "Started " + fmt.format(new java.util.Date(startedAt)) + " · ";
        return started + elapsed;
    }

    private final java.util.SortedMap<Integer,ChatDetails> calls = new java.util.TreeMap<>();
    private String summary = "";
    private boolean raw;

    void setRaw(boolean value) {
        if (calls.isEmpty() || value == raw) return;
        raw = value;
        renderTool();
    }

    private void renderTool() {
        // Pretty and raw views both stay copyable; raw controls formatting only.
        body.setTextIsSelectable(true);
        content = () -> {
            StringBuilder out = new StringBuilder();
            for (ChatDetails item : calls.values()) {
                if (out.length() > 0) out.append("\n\n");
                if (item.total > 1) out.append(item.position).append('/').append(item.total)
                        .append(" · ").append(item.state).append('\n');
                out.append(item.display(raw));
            }
            return out.toString();
        };
        if (expanded) {
            body.setText(content.get());
            content = null;
        }
    }

    void tool(ChatDetails details, boolean open, boolean rawTools) {
        isTool = true;
        calls.put(details.position, details);
        int finished = 0;
        boolean pending = false;
        String status = "done";
        for (ChatDetails item : calls.values()) {
            switch (item.state) {
                case "running": case "approval": pending = true; status = item.state; break;
                case "queued": break;
                case "done": finished++; break;
                case "error": finished++; status = "error"; break;
                case "skipped": case "stopped": status = "stopped"; break;
            }
        }
        if (!pending && finished < details.total && status.equals("done"))
            status = calls.size() < details.total ? "incomplete" : "queued";
        String label = details.total == 1 ? details.name.substring(details.name.indexOf("__") < 0
                ? 0 : details.name.indexOf("__") + 2) : "tools";
        summary = finished + "/" + details.total + " · " + label + " · " + status;
        setChip("🔧", expanded);
        body.setTypeface(Typeface.MONOSPACE);
        raw = rawTools;
        setPreview(summary, false);
        renderTool();
        setWorking(pending);
        initialize(open);
        if (expanded && content != null) {
            body.setText(content.get());
            content = null;
        }
    }

    void loop(String summary, String fullTrace, String excerpt) {
        setChip("💭", expanded);
        setWorking(false);
        boolean repeatedLoop = summary != null && summary.toLowerCase(java.util.Locale.ROOT).contains("repeat");
        StringBuilder detail = new StringBuilder();
        if (fullTrace != null && !fullTrace.isEmpty()) detail.append("Stopped reasoning\n").append(fullTrace).append("\n\n");
        if (summary != null && !summary.isEmpty()) detail.append(summary);
        if (excerpt != null && !excerpt.isEmpty()) detail.append("\n\n")
                .append(repeatedLoop ? "Repeated sequence\n" : "Stopped excerpt\n").append(excerpt);
        String repeated = detail.toString();
        setPreview("Thinking stopped · " + summary, false);
        content = () -> repeated;
        if (expanded) {
            body.setText(styledThought(repeated));
            content = null;
        }
    }

    void hideDetails() {
        summaryRow.setVisibility(View.GONE);
        scroller.setVisibility(View.GONE);
        expanded = false;
        if (drawer != null) drawer.cancel();
        finishDrawer();
        setWorking(false);
    }
}
