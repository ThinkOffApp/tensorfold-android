package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * The model selector: one card per model, smallest first, with what it is good for, its size and whether it is on
 * this phone. It only tells the caller what was tapped; switching, downloading and deleting stay in ChatActivity.
 */
final class ModelPicker {
    interface Listener {
        void chosen(ModelSpec model);

        void delete();
    }

    private static final int CARD = 0xFF16161F, LINE = 0xFF2A2A38, PINK = 0xFFC71585, PURPLE = 0xFF7B2CBF,
            MUTED = 0xFF9A9AAE, SOFT = 0xFFD5D5E2, LAVENDER = 0xFFE0B0FF, GREEN = 0xFF4ADE80;

    private ModelPicker() {
    }

    static void show(Activity a, List<ModelSpec> models, ModelSpec current, boolean canDelete, Listener listener) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(a, 16), dp(a, 18), dp(a, 16), dp(a, 14));
        GradientDrawable sheet = new GradientDrawable();
        sheet.setColor(0xFF0B0B12);
        sheet.setCornerRadius(dp(a, 22));
        sheet.setStroke(dp(a, 1), LINE);
        body.setBackground(sheet);

        body.addView(text(a, "Choose a model", 19, Color.WHITE, true));
        TextView lead = text(a, lead(a, models) + " Shared files count once in storage. Each card shows the files available to that model.", 12.5f, MUTED, false);
        lead.setPadding(0, dp(a, 4), 0, dp(a, 10));
        body.addView(lead);
        long free = ModelStore.storageFree(a);
        String usage = "Model storage " + ModelStorage.gb(ModelStore.appModelBytes(a))
                + (free > 0 ? " · " + ModelStorage.gb(free) + " free" : "");
        TextView storage = text(a, usage, 12.5f, LAVENDER, true);
        storage.setPadding(0, 0, 0, dp(a, 10));
        body.addView(storage);
        for (ModelSpec m : models) body.addView(card(a, m, m == current, v -> {
            d.dismiss();
            if (m != current) listener.chosen(m);
        }));

        LinearLayout foot = new LinearLayout(a);
        foot.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        if (canDelete) foot.addView(link(a, "Delete a model", v -> {
            d.dismiss();
            listener.delete();
        }));
        foot.addView(link(a, "Close", v -> d.dismiss()));
        body.addView(foot);

        ScrollView scroll = new ScrollView(a);
        scroll.addView(body);
        d.setContentView(scroll);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screen = a.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(screen - dp(a, 24), dp(a, 520)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }

    private static String lead(Activity a, List<ModelSpec> models) {
        List<DeviceSupport.Level> levels = new java.util.ArrayList<>();
        for (ModelSpec m : models) levels.add(DeviceSupport.check(a, m).level);
        return DeviceSupport.listLead(levels);
    }

    private static View card(Activity a, ModelSpec m, boolean current, View.OnClickListener tap) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                current ? new int[]{0x66C71585, 0x667B2CBF} : new int[]{CARD, CARD});
        bg.setCornerRadius(dp(a, 16));
        bg.setStroke(dp(a, 1), current ? PINK : LINE);
        c.setBackground(bg);
        c.setOnClickListener(tap);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(a, 9);
        c.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(a, m.label, 15.5f, Color.WHITE, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        long total = 0;
        boolean here = false;
        String state;
        try {
            ModelDownloader.Manifest manifest = ModelDownloader.loadManifest(a, m);
            total = manifest.totalBytes;
            ModelStore.Inventory files = ModelStore.inventory(m.dir(a), manifest);
            here = files.complete && (!m.isQwen4() || DraftHeadBuilder.present(m.dir(a)));
            state = here ? (current ? "In use" : "On this phone") : files.present > 0
                    ? ModelStorage.gb(files.present) + " · incomplete" : "Download";
        } catch (Exception unavailable) {
            state = "Check files";
        }
        top.addView(text(a, state, 12, current ? Color.WHITE : here ? GREEN : LAVENDER, true));
        c.addView(top);
        if (!m.goodFor.isEmpty()) {
            TextView good = text(a, m.goodFor, 13, SOFT, false);
            good.setPadding(0, dp(a, 3), 0, dp(a, 3));
            c.addView(good);
        }
        String size = total > 0 ? String.format(Locale.US, "%.1f GB · ", total / 1e9) : "";
        c.addView(text(a, size + m.summary + (m.engineReady ? "" : " · test only"), 11.5f, MUTED, false));
        c.setContentDescription(m.label + ", " + state);
        return c;
    }

    private static TextView text(Activity a, String s, float size, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private static TextView link(Activity a, String s, View.OnClickListener tap) {
        TextView t = text(a, s, 14, LAVENDER, true);
        t.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
        t.setOnClickListener(tap);
        return t;
    }

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }
}
