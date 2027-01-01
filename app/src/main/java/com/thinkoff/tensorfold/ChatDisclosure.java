package com.thinkoff.tensorfold;

import android.animation.ValueAnimator;
import android.graphics.Typeface;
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
    private static final int PREVIEW_CHARS = 480;
    final LinearLayout panel;
    final TextView body;
    private final Button header;
    private boolean expanded;
    private ValueAnimator drawer;
    private final TextView primary, preview;
    private final View summaryRow;
    private final HorizontalScrollView scroller;
    private final PhosphorText previewPhosphor;
    private final ValueAnimator activity = ValueAnimator.ofFloat(0f, 1f);
    private Supplier<String> content;
    private boolean touched, initialized, working, isTool;
    private String icon = "💭", thoughtText = "";
    private long startedAt, durationMs;

    ChatDisclosure(LinearLayout card, TextView primary, boolean previewPhosphor) {
        this.primary = primary;
        panel = (LinearLayout) LayoutInflater.from(card.getContext())
                .inflate(R.layout.chat_disclosure, card, false);
        View topChild = primary;
        ViewParent parent = primary.getParent();
        while (parent instanceof ViewGroup && parent != card) {
            topChild = (View) parent;
            parent = parent.getParent();
        }
        int index = parent == card ? card.indexOfChild(topChild)
                : card.indexOfChild(topChild) + 1;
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
        this.previewPhosphor = previewPhosphor
                ? new PhosphorText(preview, card.getContext(), ChatFonts.Role.THINKING) : null;
        header.setBackground(null);
        header.setMinWidth(0);
        header.setMinimumWidth(0);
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
        if (summaryRow.getParent() == panel) panel.removeView(summaryRow);
        if (summaryRow.getParent() != modelRow) {
            modelRow.addView(summaryRow, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        styleSummaryLine();
        setChip(icon, expanded);
    }

    /** Later collapsed thought or tool rows take the full bubble width under the model line. */
    void placeOwnLine() {
        if (summaryRow.getParent() != panel) {
            ViewGroup parent = (ViewGroup) summaryRow.getParent();
            if (parent != null) parent.removeView(summaryRow);
            panel.addView(summaryRow, 0, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        styleSummaryLine();
        setChip(icon, expanded);
    }

    boolean sharesModelLine() {
        return summaryRow.getParent() != panel;
    }

    private void styleSummaryLine() {
        header.setMinWidth(0);
        header.setMinHeight(0);
        header.setMinimumWidth(0);
        header.setMinimumHeight(0);
        header.setPadding(0, 0, 0, 0);
        header.setTextSize(14);
        header.setBackground(null);
        preview.setSingleLine(true);
        preview.setEllipsize(null);
    }

    private void applyThoughtLook() {
        ChatFonts.apply(body, body.getContext(), ChatFonts.Role.THINKING);
        if (previewPhosphor == null) ChatFonts.apply(preview, preview.getContext(), ChatFonts.Role.THINKING);
    }

    private void applyToolLook() {
        ChatFonts.apply(body, body.getContext(), ChatFonts.Role.TOOL);
        ChatFonts.apply(preview, preview.getContext(), ChatFonts.Role.TOOL);
    }

    private void setChip(String symbol, boolean open) {
        icon = symbol;
        header.setText(symbol + (open ? " ▾" : " ▸"));
        androidx.core.view.ViewCompat.setStateDescription(header, open ? "Expanded" : "Collapsed");
        CharSequence previewText = preview.getText();
        String previewPart = previewText == null || previewText.length() == 0 ? "" : ", " + previewText;
        String description = (symbol.equals("🔧") ? "Tool call" : "Thinking")
                + " details, tap to " + (open ? "collapse" : "expand")
                + (isTool ? ", " + summary : previewPart);
        summaryRow.setContentDescription(description);
        header.setContentDescription(null);
        androidx.core.view.ViewCompat.setImportantForAccessibility(
                header, androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.setSelected(open);
    }

    private void expand(boolean open) {
        expanded = open;
        if (drawer != null) drawer.cancel();
        scroller.setVisibility(View.VISIBLE);
        if (open && content != null) {
            setDetailText(content.get());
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
        else {
            preview.setText(text);
            if (isTool) ChatFonts.apply(preview, preview.getContext(), ChatFonts.Role.TOOL);
            else ChatFonts.apply(preview, preview.getContext(), ChatFonts.Role.THINKING);
        }
        setChip(icon, expanded);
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
        if (previewPhosphor != null) {
            preview.setAlpha(1f);
            header.setAlpha(1f);
            return;
        }
        float fade = working ? (float) ((1 - Math.cos(Math.PI * phase)) / 2) : 0;
        preview.setAlpha(working ? 0.55f + 0.45f * fade : 1f);
        header.setAlpha(working ? 0.7f + 0.3f * fade : 1f);
    }

    void thought(String text, boolean live, ChatOptions.ThinkingDisplay display) {
        isTool = false;
        applyThoughtLook();
        if (live) primary.setVisibility(View.GONE);
        thoughtText = text;
        setChip("💭", expanded);
        setWorking(live);
        String line = thoughtPreviewLine(text, live);
        setPreview(line, live && !expanded);
        initialize(display == ChatOptions.ThinkingDisplay.EXPANDED);
        renderThought();
    }

    void thoughtInfo(long start, long duration) {
        startedAt = start;
        durationMs = duration;
        renderThought();
    }

    private String thoughtPreviewLine(String text, boolean live) {
        if (text == null || text.isEmpty()) {
            return live ? "Thinking…" : thoughtTimingLine();
        }
        String line = text.replace('\n', ' ').replace('\r', ' ').trim();
        if (line.length() > PREVIEW_CHARS) {
            int start = line.length() - PREVIEW_CHARS;
            if (Character.isLowSurrogate(line.charAt(start)) && start > 0) start++;
            line = "…" + line.substring(start);
        }
        return line;
    }

    private String thoughtTimingLine() {
        if (!working && startedAt == 0 && durationMs == 0) return "Thinking";
        java.text.DateFormat fmt = android.text.format.DateFormat.getTimeFormat(body.getContext());
        long shownDuration = working && startedAt > 0
                ? Math.max(durationMs, System.currentTimeMillis() - startedAt) : durationMs;
        String elapsed = shownDuration < 1000 ? shownDuration + " ms"
                : String.format(java.util.Locale.getDefault(), "%.1f s", shownDuration / 1000.0);
        String started = startedAt == 0 ? "" : "Started " + fmt.format(new java.util.Date(startedAt)) + " · ";
        return started + elapsed;
    }

    private void renderThought() {
        if (isTool) return;
        String detail = thoughtText == null ? "" : thoughtText;
        setDetailText(ChatActivity.styledThought(body.getContext(), detail));
    }

    private void setDetailText(CharSequence rendered) {
        body.setText(rendered);
    }

    private void setDetailText(String plain) {
        CharSequence rendered = isTool ? ChatActivity.styledTool(body.getContext(), plain)
                : ChatActivity.styledThought(body.getContext(), plain);
        setDetailText(rendered);
    }

    private final java.util.SortedMap<Integer, ChatDetails> calls = new java.util.TreeMap<>();
    private String summary = "";
    private String progress = "";
    private boolean raw;

    /** Finished/total for the live status bar. Empty until this disclosure has shown a tool. */
    String progress() { return progress; }

    /** True while a call in this group is queued, waiting for approval, or running. */
    boolean toolLive() { return isTool && working; }

    void setRaw(boolean value) {
        if (calls.isEmpty() || value == raw) return;
        raw = value;
        renderTool();
    }

    private void renderTool() {
        body.setTextIsSelectable(true);
        content = () -> {
            StringBuilder out = new StringBuilder();
            for (ChatDetails item : calls.values()) {
                if (out.length() > 0) out.append("\n\n");
                if (item.total > 1) out.append(item.position).append('/').append(item.total)
                        .append(" · ").append(errorAttention(item.state)).append('\n');
                out.append(item.display(raw));
            }
            return out.toString();
        };
        if (expanded) {
            setDetailText(content.get());
            content = null;
        }
    }

    void tool(ChatDetails details, boolean open, boolean rawTools) {
        isTool = true;
        applyToolLook();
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
        progress = finished + "/" + details.total;
        summary = label + " · " + errorAttention(status);
        setChip("🔧", expanded);
        raw = rawTools;
        setPreview(summary, false);
        renderTool();
        setWorking(pending);
        initialize(open);
        if (expanded && content != null) {
            setDetailText(content.get());
            content = null;
        }
    }

    void loop(String summary, String fullTrace, String excerpt) {
        isTool = false;
        applyThoughtLook();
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
            setDetailText(repeated);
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

    static final String ERROR_MARK = " ⚠️";

    /** After the word error, or at the end when flagged, add ⚠️ so errors stand out. */
    static String errorAttention(String text) {
        return errorAttention(text, false);
    }

    static String errorAttention(String text, boolean trailingIfNoErrorWord) {
        if (text == null || text.isEmpty()) return text;
        if (text.indexOf('\u26A0') >= 0) return text;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)\\berror\\b").matcher(text);
        if (m.find()) {
            StringBuilder out = new StringBuilder();
            int last = 0;
            m.reset();
            while (m.find()) {
                out.append(text, last, m.end()).append(ERROR_MARK);
                last = m.end();
            }
            out.append(text.substring(last));
            return out.toString();
        }
        return trailingIfNoErrorWord ? text + ERROR_MARK : text;
    }
}