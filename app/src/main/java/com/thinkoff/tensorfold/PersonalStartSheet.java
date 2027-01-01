package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The first-run sheet: says up front that everything stays on the phone, then asks two optional questions (a name,
 * what to help with). Every step can be skipped, and Skip in the corner ends it at any point, keeping the answers given
 * so far. Shown once by itself; Settings > About you opens it again. The iPhone's third question, a selfie, is left out:
 * this app has no camera path.
 */
final class PersonalStartSheet {
    private static final String PREFS = "personal";
    private static final String SHOWN = "shown", NAME = "name", HELP = "help";

    private static final int BG = 0xFF08080C, SURFACE = 0xFF15151E, SURFACE_RAISED = 0xFF1E1E2B, BORDER = 0x17FFFFFF;
    private static final int HOTPINK = 0xFFFF69B4, LAVENDER = 0xFFE6B8FF, DEEP_MAGENTA = 0xFFC71585, PURPLE = 0xFF7C28B9;
    private static final int TEXT_SOFT = 0xFFD2D0DC, TEXT_MUTED = 0xFF9894A8;
    private static final int LAST_STEP = 2;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean shown(Context c) {
        return prefs(c).getBoolean(SHOWN, false);
    }

    static String name(Context c) {
        return prefs(c).getString(NAME, "");
    }

    static List<String> help(Context c) {
        String h = prefs(c).getString(HELP, "");
        return h.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(h.split(",")));
    }

    /** The line for the chat's system message, or null when nothing was answered. */
    static String systemLine(Context c) {
        return PersonalStart.systemLine(name(c), help(c));
    }

    private final Activity activity;
    private final Dialog dialog;
    private final Runnable onDone;
    private int step = 0;
    private String name;
    private final List<String> help;
    private final LinearLayout content, dots;
    private final TextView back, next;
    private EditText nameField;

    private PersonalStartSheet(Activity activity, Runnable onDone) {
        this.activity = activity;
        this.onDone = onDone;
        name = name(activity);
        help = help(activity);

        dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
        }
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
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

        // Top: Back (after the first step) and Skip, always there.
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        back = new TextView(activity);
        back.setText("‹ Back");
        back.setTextSize(15);
        back.setTextColor(LAVENDER);
        back.setPadding(dp(8), dp(8), dp(8), dp(8));
        back.setOnClickListener(v -> { if (step > 0) show(step - 1); });
        bar.addView(back);
        View spring = new View(activity);
        bar.addView(spring, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView skip = new TextView(activity);
        skip.setText("Skip");
        skip.setTextSize(15);
        skip.setTypeface(null, Typeface.BOLD);
        skip.setTextColor(LAVENDER);
        skip.setPadding(dp(8), dp(8), dp(8), dp(8));
        skip.setOnClickListener(v -> finish());
        bar.addView(skip);
        root.addView(bar);

        ScrollView scroll = new ScrollView(activity);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(12), dp(24), dp(12));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        dots = new LinearLayout(activity);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dotsLp.bottomMargin = dp(16);
        root.addView(dots, dotsLp);

        next = new TextView(activity);
        next.setTextSize(16);
        next.setTypeface(null, Typeface.BOLD);
        next.setTextColor(Color.WHITE);
        next.setGravity(Gravity.CENTER);
        next.setPadding(0, dp(13), 0, dp(13));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{DEEP_MAGENTA, PURPLE});
        g.setCornerRadius(dp(26));
        next.setBackground(g);
        next.setOnClickListener(v -> next());
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nextLp.setMargins(dp(24), 0, dp(24), dp(20));
        root.addView(next, nextLp);

        dialog.setContentView(root);
        // Closed with Back counts as skipped: it is not shown again by itself; answers given here are not kept.
        dialog.setOnCancelListener(d -> prefs(activity).edit().putBoolean(SHOWN, true).apply());
        show(0);
    }

    /** Opens the sheet; onDone runs when it ends with Skip or the last step's button. */
    static void open(Activity activity, Runnable onDone) {
        new PersonalStartSheet(activity, onDone).dialog.show();
    }

    private void show(int s) {
        if (nameField != null) name = nameField.getText().toString();
        step = s;
        content.removeAllViews();
        nameField = null;
        back.setVisibility(step > 0 ? View.VISIBLE : View.INVISIBLE);
        if (step == 0) {
            TextView icon = text("🔒", 40, Color.WHITE, false);
            icon.setPadding(0, dp(20), 0, dp(8));
            content.addView(icon);
            addLine(text("Hi! Your chats stay here.", 24, Color.WHITE, true), 8);
            addLine(text("Your chats, photos and files stay on this phone unless you send something yourself. No account, no cloud.", 17, LAVENDER, true), 12);
            addLine(text("Two quick questions help it feel like yours. Every one is optional.", 15, TEXT_SOFT, false), 12);
        } else if (step == 1) {
            question("What should I call you?", "Only the model on this phone uses it.");
            nameField = new EditText(activity);
            nameField.setText(name);
            nameField.setSelection(nameField.getText().length());
            nameField.setHint("Your name");
            nameField.setHintTextColor(TEXT_MUTED);
            nameField.setTextColor(Color.WHITE);
            nameField.setTextSize(19);
            nameField.setSingleLine(true);
            nameField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME
                    | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            nameField.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            nameField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PersonalStart.NAME_LIMIT)});
            nameField.setBackground(rounded(SURFACE, 14, BORDER));
            nameField.setPadding(dp(14), dp(12), dp(14), dp(12));
            nameField.setOnEditorActionListener((v, action, e) -> { next(); return true; });
            nameField.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence t, int a, int b, int c) {}
                public void onTextChanged(CharSequence t, int a, int b, int c) {}
                public void afterTextChanged(android.text.Editable e) { updateNext(); }
            });
            addLine(nameField, 14);
            nameField.requestFocus();
            nameField.postDelayed(() -> {
                InputMethodManager im = activity.getSystemService(InputMethodManager.class);
                if (im != null && nameField != null) im.showSoftInput(nameField, InputMethodManager.SHOW_IMPLICIT);
            }, 150);
        } else {
            hideKeyboard();
            question("What would you like help with?", "Pick any.");
            FlowRow chips = new FlowRow(activity, dp(8));
            for (String choice : PersonalStart.HELP_CHOICES) {
                TextView chip = new TextView(activity);
                chip.setText(choice);
                chip.setTextSize(15);
                chip.setTypeface(null, Typeface.BOLD);
                chip.setPadding(dp(16), dp(9), dp(16), dp(9));
                chip.setOnClickListener(v -> {
                    if (help.contains(choice)) help.remove(choice); else help.add(choice);
                    styleChip(chip, help.contains(choice));
                    updateNext();
                });
                styleChip(chip, help.contains(choice));
                chips.addView(chip);
            }
            addLine(chips, 14);
        }
        dots.removeAllViews();
        if (step > 0) {
            for (int i = 1; i <= LAST_STEP; i++) {
                View d = new View(activity);
                d.setBackground(rounded(i <= step ? HOTPINK : SURFACE_RAISED, 4, 0));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(i == step ? 18 : 7), dp(7));
                lp.setMargins(dp(3), 0, dp(3), 0);
                dots.addView(d, lp);
            }
        }
        updateNext();
    }

    private void updateNext() {
        String label;
        if (step == 0) label = "Start";
        else if (step == 1) label = PersonalStart.cleanName(nameField != null ? nameField.getText().toString() : name)
                .isEmpty() ? "Skip this" : "Next";
        else label = help.isEmpty() ? "Skip this and finish" : "Done";
        next.setText(label);
    }

    private void next() {
        if (step >= LAST_STEP) { finish(); return; }
        show(step + 1);
    }

    /** Keeps what was answered (a cleared field clears it) and closes. */
    private void finish() {
        if (nameField != null) name = nameField.getText().toString();
        hideKeyboard();
        prefs(activity).edit()
                .putString(NAME, PersonalStart.cleanName(name))
                .putString(HELP, String.join(",", PersonalStart.cleanHelp(help)))
                .putBoolean(SHOWN, true)
                .apply();
        dialog.dismiss();
        if (onDone != null) onDone.run();
    }

    private void hideKeyboard() {
        InputMethodManager im = activity.getSystemService(InputMethodManager.class);
        View focus = dialog.getCurrentFocus();
        if (im != null && focus != null) im.hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }

    private void question(String title, String note) {
        TextView t = text(title, 24, Color.WHITE, true);
        t.setPadding(0, dp(20), 0, 0);
        content.addView(t);
        addLine(text(note, 13.5f, TEXT_MUTED, false), 6);
    }

    private void styleChip(TextView chip, boolean on) {
        chip.setTextColor(on ? Color.WHITE : TEXT_SOFT);
        if (on) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{DEEP_MAGENTA, PURPLE});
            g.setCornerRadius(dp(20));
            g.setStroke(dp(1), 0x33FFFFFF);
            chip.setBackground(g);
        } else {
            chip.setBackground(rounded(SURFACE, 20, BORDER));
        }
        chip.setSelected(on);
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private void addLine(View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        content.addView(v, lp);
    }

    private Drawable rounded(int fill, int radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }
}
