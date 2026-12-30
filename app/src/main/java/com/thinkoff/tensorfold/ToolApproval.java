package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Dialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * MCP tool approval: one prompt model and one card renderer for the chat card,
 * the background notification, and the confirm dialog.
 */
final class ToolApproval {
    /**
     * 500 ms matches the clickjacking cooldown used for small permission dialogs:
     * Chromium {@code InputEventActivationProtector} ignores UI events in the first
     * 500 ms after sensitive UI is shown
     * (https://chromium.googlesource.com/chromium/src/+/refs/heads/main/docs/security/security-considerations-for-browser-ui.md),
     * and the WICG HTML permission elements use a 500 ms blocker delay after attach,
     * move, or occlusion (https://wicg.github.io/PEPC/permission-elements.html).
     * A tap inside that window on the first prompt opens the same card again as a confirm.
     */
    static final long MIN_VISIBLE_MS = 500;
    static final String ACTION = "com.thinkoff.tensorfold.TOOL_APPROVAL";
    static final String EXTRA_CHOICE = "choice";
    static final String EXTRA_TOKEN = "token";
    static final String CHOICE_DIRECTORY = "directory";
    static final String CHOICE_DENY = "deny";
    static final String CHOICE_ONCE = "once";
    static final String CHOICE_ALWAYS = "always";
    static final String CHOICE_ALWAYS_TOOL = "always_tool";
    static final String CHOICE_ALWAYS_PROVIDER = "always_provider";
    static final String CHOICE_ALWAYS_ALL = "always_all";
    static final String CHOICE_DENY_TOOL = "deny_tool";
    static final String CHOICE_DENY_PROVIDER = "deny_provider";
    static final String CHOICE_DENY_ALL = "deny_all";
    static final String LABEL_DENY = "Deny";
    static final String LABEL_ONCE = "Allow once";
    static final String LABEL_ALWAYS = "Always allow";
    static final int NOTIFICATION_ID = 7342;
    static final int MAX_SERVER = 120;
    static final int MAX_TOOL = 80;
    static final int MAX_ARGS = 1500;
    private static final String CHANNEL = "mcp_approval";
    private static final String HIDDEN_NOTE = "Some characters were hidden or the text was shortened.";
    private static final int SURFACE = 0xFF1E1E2B;
    private static final int BORDER = 0x29FFFFFF;
    private static final int TEXT = 0xFFD2D0DC;
    private static final int MAX_COMBINING = 2;
    private static final int MAX_BLANK_LINES = 1;

    interface ChoiceSink {
        void onChoice(String choice, long clickAtElapsed);
    }

    static final class Clean {
        final String text;
        final boolean changed;
        Clean(String text, boolean changed) {
            this.text = text;
            this.changed = changed;
        }
    }

    static final class Prompt {
        /** Raw identity used for grant/deny, never shown as-is. */
        final String server;
        final String tool;
        final String args;
        final String shownServer;
        final String shownTool;
        final String shownArgs;
        final boolean displayChanged;

        final boolean project, command;

        Prompt(String server, String tool, String args) {
            this(server, tool, args, false);
        }

        Prompt(String server, String tool, String args, boolean project) {
            this.project = project;
            this.server = server == null ? "" : server;
            this.tool = tool == null ? "" : tool;
            this.args = args == null ? "" : args;
            command = project ? CodingWorkspace.SHELL.equals(tool) : CommandRules.commandTool(this.tool, this.args);
            Clean s = shownServer(this.server);
            Clean t = shownTool(this.tool);
            Clean a = project ? sanitize(this.args, NewTermuxCoding.MAX_ARGS, true) : shownArgs(this.args);
            this.shownServer = s.text;
            this.shownTool = t.text;
            this.shownArgs = a.text;
            this.displayChanged = s.changed || t.changed || a.changed;
        }

        String title() { return "Allow " + shownTool + "?"; }

        String body() {
            StringBuilder b = new StringBuilder();
            b.append(shownServer).append('\n').append(shownTool).append("\n\n").append(shownArgs);
            if (project && CodingWorkspace.SHELL.equals(tool))
                b.append("\n\nThis command can access everything NewTermux can, including files outside the project.");
            if (displayChanged) b.append("\n\n").append(HIDDEN_NOTE);
            return b.toString();
        }
    }

    private ToolApproval() {}

    static String title(String tool) { return new Prompt("", tool, "").title(); }

    static String body(String server, String tool, String args) {
        return new Prompt(server, tool, args).body();
    }

    static String label(String choice) {
        if (CHOICE_DENY.equals(choice)) return LABEL_DENY;
        if (CHOICE_ALWAYS.equals(choice)) return LABEL_ALWAYS;
        return LABEL_ONCE;
    }

    static boolean probablyAccidental(long shownAtElapsed, long clickAtElapsed) {
        return clickAtElapsed - shownAtElapsed < MIN_VISIBLE_MS;
    }

    static Clean shownServer(String server) {
        String display = McpConfig.display(server);
        if (display == null || display.isEmpty()) display = server;
        Clean c = sanitize(display, MAX_SERVER, false);
        if (c.text.isEmpty()) return new Clean("(unknown server)", true);
        return c;
    }

    static Clean shownTool(String tool) {
        Clean c = sanitize(tool, MAX_TOOL, false);
        if (c.text.isEmpty()) return new Clean("(unnamed tool)", true);
        return c;
    }

    static Clean shownArgs(String args) {
        String raw = args == null ? "" : args.trim();
        if (!raw.isEmpty()) {
            try {
                if (raw.startsWith("{")) raw = new JSONObject(raw).toString(2);
                else if (raw.startsWith("[")) raw = new JSONArray(raw).toString(2);
            } catch (Exception ignored) {}
        }
        Clean c = sanitize(raw, MAX_ARGS, true);
        if (c.text.isEmpty()) return new Clean("(no arguments)", args != null && !args.trim().isEmpty());
        return c;
    }

    /**
     * Display sanitizer for untrusted MCP names and arguments: drop controls, bidi
     * overrides, zero-width marks, and combining-mark piles; cap length so the
     * card, notification, and confirm dialog stay readable.
     */
    static Clean sanitize(String raw, int maxChars, boolean multiline) {
        if (raw == null) return new Clean("", true);
        StringBuilder out = new StringBuilder(Math.min(raw.length(), maxChars + 8));
        boolean changed = false;
        int combining = 0;
        int blanks = 0;
        int kept = 0;
        boolean pendingSpace = false;
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\r') { changed = true; continue; }
            if (cp == '\n' || cp == '\u2028' || cp == '\u2029') {
                if (!multiline) { pendingSpace = true; changed = true; continue; }
                if (kept == 0) { changed = true; continue; }
                if (blanks >= MAX_BLANK_LINES) { changed = true; continue; }
                trimTrailingSpaces(out);
                out.append('\n');
                kept++;
                blanks++;
                pendingSpace = false;
                combining = 0;
                continue;
            }
            if (cp == '\t' || cp == ' ' || cp == '\u00A0' || cp == '\u3000') {
                pendingSpace = kept > 0;
                if (cp != ' ') changed = true;
                continue;
            }
            if (drop(cp)) { changed = true; continue; }
            int type = Character.getType(cp);
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK) {
                if (combining >= MAX_COMBINING) { changed = true; continue; }
                combining++;
            } else {
                combining = 0;
            }
            if (pendingSpace) {
                if (kept + 1 > maxChars) {
                    trimTrailingSpaces(out);
                    out.append('\u2026');
                    return new Clean(out.toString(), true);
                }
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
                    out.append(' ');
                    kept++;
                }
                pendingSpace = false;
                blanks = 0;
            }
            if (kept + 1 > maxChars) {
                trimTrailingSpaces(out);
                out.append('\u2026');
                return new Clean(out.toString(), true);
            }
            out.appendCodePoint(cp);
            kept++;
            blanks = 0;
        }
        trimTrailingSpaces(out);
        while (out.length() > 0 && out.charAt(out.length() - 1) == '\n') {
            out.setLength(out.length() - 1);
            changed = true;
        }
        return new Clean(out.toString(), changed);
    }

    private static boolean drop(int cp) {
        if (cp >= 0xD800 && cp <= 0xDFFF) return true;
        if (Character.isISOControl(cp)) return true;
        if (cp == 0x00AD || cp == 0x061C || cp == 0x180E || cp == 0xFEFF) return true;
        if (cp >= 0x200B && cp <= 0x200F) return true;
        if (cp >= 0x202A && cp <= 0x202E) return true;
        if (cp >= 0x2060 && cp <= 0x206F) return true;
        if (cp >= 0xFFF9 && cp <= 0xFFFB) return true;
        int type = Character.getType(cp);
        return type == Character.FORMAT || type == Character.PRIVATE_USE
                || type == Character.SURROGATE;
    }

    private static void trimTrailingSpaces(StringBuilder out) {
        while (out.length() > 0 && out.charAt(out.length() - 1) == ' ') {
            out.setLength(out.length() - 1);
        }
    }

    static boolean notificationsEnabled(Activity a) {
        NotificationManager nm = a.getSystemService(NotificationManager.class);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 33
                && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return true;
    }

    /** Shared approval card for the chat bubble and the cooldown confirmation dialog. */
    static LinearLayout card(Activity a, Prompt prompt, String footnote, ChoiceSink sink) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dimen(a, R.dimen.tool_approval_card_padding_horizontal),
                dimen(a, R.dimen.tool_approval_card_padding_vertical),
                dimen(a, R.dimen.tool_approval_card_padding_horizontal),
                dimen(a, R.dimen.tool_approval_card_padding_vertical));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        bg.setCornerRadius(dimen(a, R.dimen.tool_approval_card_corner_radius));
        bg.setStroke(dimen(a, R.dimen.tool_approval_card_border), BORDER);
        box.setBackground(bg);
        box.setFilterTouchesWhenObscured(true);

        TextView title = new TextView(a);
        title.setText(prompt.title());
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, dimen(a, R.dimen.tool_approval_title_text_size));
        title.setTypeface(null, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(title);

        TextView detail = new TextView(a);
        detail.setText(prompt.body());
        detail.setTextColor(TEXT);
        detail.setTextSize(TypedValue.COMPLEX_UNIT_PX, dimen(a, R.dimen.tool_approval_detail_text_size));
        detail.setTextIsSelectable(true);
        int availableHeight = a.getResources().getDisplayMetrics().heightPixels;
        float maxHeightFraction = a.getResources().getFraction(R.fraction.tool_approval_body_max_height, 1, 1);
        int maxBodyHeight = Math.round(availableHeight * maxHeightFraction);
        detail.setPadding(0, dimen(a, R.dimen.tool_approval_detail_padding_top), 0,
                dimen(a, R.dimen.tool_approval_detail_padding_bottom));
        // Bound the viewport, leaving all lines of the request reachable inside it.
        ScrollView scroll = new ScrollView(a) {
            @Override protected void onMeasure(int width, int height) {
                int limit = Math.min(maxBodyHeight, MeasureSpec.getSize(height));
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(detail);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        box.addView(scroll, scrollLp);

        if (footnote != null && !footnote.isEmpty()) {
            TextView note = new TextView(a);
            note.setText(footnote);
            note.setTextColor(TEXT);
            note.setTextSize(TypedValue.COMPLEX_UNIT_PX, dimen(a, R.dimen.tool_approval_note_text_size));
            note.setPadding(0, 0, 0, dimen(a, R.dimen.tool_approval_note_padding_bottom));
            box.addView(note);
        }

        LinearLayout actions = new LinearLayout(a);
        actions.setOrientation(LinearLayout.VERTICAL);
        LinearLayout denyRow = actionRow(a);
        denyRow.addView(button(a, "Deny once", CHOICE_DENY, sink));
        denyRow.addView(scopeButton(a, prompt, sink, false));
        actions.addView(denyRow);
        LinearLayout allowRow = actionRow(a);
        allowRow.addView(button(a, LABEL_ONCE, CHOICE_ONCE, sink));
        allowRow.addView(scopeButton(a, prompt, sink, true));
        actions.addView(allowRow);
        box.addView(actions);
        return box;
    }

    /** Same card as the chat prompt, in a window without extra dialog chrome. */
    static Dialog confirm(Activity a, Prompt prompt, ChoiceSink sink) {
        LinearLayout view = card(a, prompt,
                "That tap arrived during the 500 ms permission-prompt cooldown. Confirm the choice.",
                sink);
        Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(view);
        dialog.setCancelable(true);
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            int inset = dimen(a, R.dimen.tool_approval_dialog_inset);
            w.getDecorView().setPadding(inset, 0, inset, 0);
            w.getDecorView().setFilterTouchesWhenObscured(true);
        }
        return dialog;
    }

    static boolean post(Activity a, int token, Prompt prompt) {
        if (!notificationsEnabled(a)) return false;
        NotificationManager nm = a.getSystemService(NotificationManager.class);
        if (nm == null) return false;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL, "Tool approval", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Approve or deny a pending tool call");
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(a, CHANNEL) : new Notification.Builder(a);
        b.setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(prompt.title())
                .setContentText(prompt.shownServer)
                .setStyle(new Notification.BigTextStyle().bigText(prompt.project ? "Review this project request in chat." : prompt.body()))
                .setContentIntent(openChat(a, token, null))
                .setAutoCancel(false)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .addAction(0, "Deny once", openChat(a, token, CHOICE_DENY));
        if (!prompt.project) b.addAction(0, LABEL_ONCE, openChat(a, token, CHOICE_ONCE));
        nm.notify(NOTIFICATION_ID, b.build());
        return true;
    }

    static void cancel(Activity a) {
        NotificationManager nm = a.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIFICATION_ID);
    }

    private static LinearLayout actionRow(Activity a) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private static Button button(Activity a, String label, String choice, ChoiceSink sink) {
        Button b = new Button(a);
        b.setText(label);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setFilterTouchesWhenObscured(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        int rowSpacing = dimen(a, R.dimen.tool_approval_action_row_spacing);
        lp.setMargins(0, rowSpacing, dimen(a, R.dimen.tool_approval_action_spacing), rowSpacing);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> sink.onChoice(choice, SystemClock.elapsedRealtime()));
        return b;
    }

    private static Button scopeButton(Activity a, Prompt prompt, ChoiceSink sink, boolean allow) {
        Button b = button(a, allow ? "Always allow ▾" : "Always deny ▾", allow?CHOICE_ALWAYS_TOOL:CHOICE_DENY_TOOL, sink);
        b.setContentDescription(allow ? "Always allow options" : "Always deny options");
        b.setOnClickListener(v -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(a, b);
            menu.getMenu().setQwertyMode(true);
            if (prompt.project && allow && CodingWorkspace.grantable(prompt.tool))
                menu.getMenu().add("Directory rule…").setAlphabeticShortcut('d').setOnMenuItemClickListener(item -> {
                    sink.onChoice(CHOICE_DIRECTORY, SystemClock.elapsedRealtime());
                    return true;
                });
            String[] labels = allow ? new String[]{"Always allow this tool", "Always allow this provider", "Always allow all providers"}
                    : new String[]{"Always deny this tool", "Always deny this provider", "Always deny all providers"};
            String[] choices = allow ? new String[]{CHOICE_ALWAYS_TOOL,CHOICE_ALWAYS_PROVIDER,CHOICE_ALWAYS_ALL}
                    : new String[]{CHOICE_DENY_TOOL,CHOICE_DENY_PROVIDER,CHOICE_DENY_ALL};
            boolean chatOnly = prompt.project || allow && prompt.command;
            for(int i=0;i<(chatOnly ? 1 : labels.length);i++){
                final String choice=choices[i];
                menu.getMenu().add(labels[i] + (chatOnly ? " in this chat" : ""))
                        .setAlphabeticShortcut("tpa".charAt(i)).setOnMenuItemClickListener(item -> {
                    sink.onChoice(choice, SystemClock.elapsedRealtime()); return true;
                });
            }
            menu.show();
        });
        return b;
    }

    private static PendingIntent openChat(Activity a, int token, String choice) {
        Intent i = new Intent(a, ChatActivity.class)
                .setAction(ACTION)
                .putExtra(EXTRA_TOKEN, token)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (choice != null) i.putExtra(EXTRA_CHOICE, choice);
        int req = token * 4 + (CHOICE_DENY.equals(choice) ? 1 : CHOICE_ONCE.equals(choice) ? 2
                : CHOICE_ALWAYS.equals(choice) ? 3 : 0);
        return PendingIntent.getActivity(a, req, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static int dimen(Activity a, int id) {
        return a.getResources().getDimensionPixelSize(id);
    }
}
