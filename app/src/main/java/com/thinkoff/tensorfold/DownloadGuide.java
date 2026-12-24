package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * How to use the app, on the download card while the model downloads: six short steps, one at a time (a tester,
 * 22 Dec 2026, in place of the game, which is now a link on the last step). The first step says what leaves the phone
 * and must stay true: no analytics or account in the app; it goes online for the models and the model list, and for
 * what the person asks for or turns on (web search, stock prices, the bridges). "Get updates" opens the sign-up form on
 * localfrontier.app in the browser; the app itself never asks for an address.
 */
final class DownloadGuide {
    static final String UPDATES_URL = "https://localfrontier.app/#alert";

    static final String[][] STEPS = {
            {"Your chats stay on this phone",
                    "Nothing you type or say is sent to us. No account, no ads, no tracking. The app goes online to download "
                            + "models and check the model list, and for things you ask for or turn on, like web search."},
            {"Type or talk",
                    "When the model is ready, type a question, or tap Mic and speak. It answers when you stop talking."},
            {"Ask for something you can use",
                    "Tap Canvas and ask for a game, a page or a simulation. It opens in the app, ready to try."},
            {"Pick your model",
                    "Tap the model's name at the top. Small models download sooner. Bigger ones know more."},
            {"Check what matters",
                    "It works without internet, and it sometimes gets facts wrong. You can add web search in Settings, "
                            + "with your own key."},
            {"Hear about new versions",
                    "Leave your email on localfrontier.app. It opens in your browser, the app never asks for it."},
    };

    private DownloadGuide() {}

    static View build(Activity a, int accent, int muted, Runnable playGame) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1E1E2B);
        bg.setCornerRadius(dp(a, 16));
        bg.setStroke(dp(a, 1), 0x40E6B8FF);
        box.setBackground(bg);
        box.setPadding(dp(a, 16), dp(a, 14), dp(a, 16), dp(a, 8));

        TextView count = text(a, 12f, muted, false);
        box.addView(count);
        TextView title = text(a, 16f, Color.WHITE, true);
        title.setPadding(0, dp(a, 2), 0, dp(a, 4));
        box.addView(title);
        TextView body = text(a, 14f, 0xFFDCD6E8, false);
        body.setLineSpacing(0, 1.15f);
        body.setMinLines(4);   // the buttons stay in place from step to step
        body.setGravity(Gravity.TOP);
        box.addView(body);

        // Only on the last step.
        LinearLayout last = new LinearLayout(a);
        last.setGravity(Gravity.CENTER_VERTICAL);
        last.setPadding(0, dp(a, 10), 0, 0);
        TextView updates = text(a, 14f, Color.WHITE, true);
        updates.setText("Get updates");
        updates.setGravity(Gravity.CENTER);
        updates.setMinHeight(dp(a, 44));
        updates.setPadding(dp(a, 20), 0, dp(a, 20), 0);
        GradientDrawable pill = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFFFF3FB4, 0xFF9B5CFF});
        pill.setCornerRadius(dp(a, 22));
        updates.setBackground(pill);
        updates.setOnClickListener(v -> {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(UPDATES_URL)));
            } catch (Exception e) {
                Toast.makeText(a, "localfrontier.app", Toast.LENGTH_LONG).show();
            }
        });
        last.addView(updates);
        TextView game = button(a, "Play a game", accent);
        game.setOnClickListener(v -> playGame.run());
        last.addView(game);
        box.addView(last);

        LinearLayout nav = new LinearLayout(a);
        TextView back = button(a, "Back", muted);
        nav.addView(back);
        nav.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView next = button(a, "Next", accent);
        nav.addView(next);
        box.addView(nav);

        int[] at = {0};
        Runnable show = () -> {
            boolean end = at[0] == STEPS.length - 1;
            count.setText("How to use the app · " + (at[0] + 1) + " of " + STEPS.length);
            title.setText(STEPS[at[0]][0]);
            body.setText(STEPS[at[0]][1]);
            body.setMinLines(end ? 2 : 4);
            last.setVisibility(end ? View.VISIBLE : View.GONE);
            back.setVisibility(at[0] == 0 ? View.INVISIBLE : View.VISIBLE);
            next.setText(end ? "Start over" : "Next");
        };
        back.setOnClickListener(v -> { if (at[0] > 0) at[0]--; show.run(); });
        next.setOnClickListener(v -> { at[0] = (at[0] + 1) % STEPS.length; show.run(); });
        show.run();
        return box;
    }

    private static TextView button(Activity a, String label, int color) {
        TextView t = text(a, 14f, color, true);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(a, 44));
        t.setMinWidth(dp(a, 56));
        t.setPadding(dp(a, 12), 0, dp(a, 12), 0);
        return t;
    }

    private static TextView text(Activity a, float size, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }
}
