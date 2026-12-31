package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The paper, ink and buttons that the book and the New story screen share. */
final class BookLook {
    static final int PAPER = 0xfffcf6e8, INK = 0xff1a3143, TEAL = 0xff176c68, PALE = 0xffe6eddf;

    private BookLook() {}

    static int dp(Context c, int value) { return Math.round(value * c.getResources().getDisplayMetrics().density); }

    static LinearLayout row(Context c, boolean horizontal) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER);
        return row;
    }

    static TextView label(Context c, int size, boolean bold) {
        TextView t = new TextView(c);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(INK);
        t.setTextSize(size);
        t.setTypeface(Typeface.SERIF, bold ? Typeface.BOLD : Typeface.NORMAL);
        return t;
    }

    static GradientDrawable round(Context c, int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(c, radius));
        return bg;
    }

    static Button button(Context c, String text, boolean main, Runnable action) {
        Button b = new Button(c);
        b.setAllCaps(false);
        b.setText(text);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(dp(c, 48));
        b.setTextSize(15);
        b.setTextColor(main ? PAPER : INK);
        b.setPadding(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 4));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33568279), round(c, main ? TEAL : PALE, 24), null));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    static void part(LinearLayout row, View child, float weight) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        int gap = dp(row.getContext(), 3);
        params.setMargins(gap, gap, gap, gap);
        row.addView(child, params);
    }

    /** Paper up to the edges of the screen, and the content inside the system bars and above the keyboard. */
    static void page(Activity screen, View root) {
        root.setBackgroundColor(PAPER);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int p = dp(screen, 10);
            v.setPadding(p + insets.getSystemWindowInsetLeft(), p + insets.getSystemWindowInsetTop(),
                    p + insets.getSystemWindowInsetRight(), p + insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        screen.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        screen.getWindow().setStatusBarColor(PAPER);
        screen.getWindow().setNavigationBarColor(PAPER);
    }
}
