package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.storage.StorageManager;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** App-owned model cleanup, also opened from Android's per-app Manage space screen. */
public final class StorageCleanupActivity extends Activity {
    private static final String EXTRA_MODEL = "model";
    private static final int SYSTEM_STORAGE_REQUEST = 4071;
    private LinearLayout content;
    private ModelSpec keep;

    static void open(Activity activity, ModelSpec selected) {
        Intent intent = new Intent(activity, StorageCleanupActivity.class);
        if (selected != null) intent.putExtra(EXTRA_MODEL, selected.id);
        activity.startActivity(intent);
    }

    /** Called on first launch after an upgrade when old per-model Qwen4 shard files are present. */
    static void promptLegacyMigration(Activity activity) {
        if (!ModelStore.hasLegacyQwenShards(activity)) return;
        android.content.SharedPreferences prefs = activity.getSharedPreferences("tf.storage", MODE_PRIVATE);
        if (prefs.getBoolean("qwen_store_migration_prompted", false)) return;
        prefs.edit().putBoolean("qwen_store_migration_prompted", true).apply();
        long bytes = ModelStore.legacyQwenBytes(activity);
        new AlertDialog.Builder(activity)
                .setTitle("Organize your Qwen4 storage")
                .setMessage("Qwen4 shard files were found in their previous folders (" + ModelDownloader.formatBytes(bytes)
                        + "). Move them into the managed shared store now? The app verifies each shard before removing its old copy. "
                        + "This can take a few minutes. You can choose Later and move them from Clean up storage.")
                .setPositiveButton("Move now", (d, w) -> runMigration(activity))
                .setNegativeButton("Later", null)
                .setOnCancelListener(d -> { })
                .show();
    }

    private static void runMigration(Activity activity) {
        if (activity.isFinishing()) return;
        if (ModelDownloader.qwenStoreBusy()) {
            new AlertDialog.Builder(activity).setTitle("Qwen4 download in progress")
                    .setMessage("Let the download finish or pause it before moving shard files.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        EngineBridge.reset();
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(activity, 22), dp(activity, 8), dp(activity, 22), dp(activity, 8));
        TextView status = label(activity, "Checking and moving Qwen4 shard files…", 14, 0xffe5e8f0, false);
        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        box.addView(status);
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(-1, dp(activity, 8));
        progressLp.topMargin = dp(activity, 14);
        box.addView(bar, progressLp);
        AlertDialog progress = new AlertDialog.Builder(activity).setTitle("Moving model files")
                .setView(box).setCancelable(false).create();
        progress.show();
        new Thread(() -> {
            try {
                ModelStore.migrateLegacyQwen(activity.getApplicationContext(), (done, total, file) ->
                        activity.runOnUiThread(() -> {
                            if (activity.isFinishing()) return;
                            bar.setProgress(total == 0 ? 1000 : (int) Math.min(1000, 1000L * done / total));
                            status.setText("Verified " + ModelDownloader.formatBytes(done) + " of "
                                    + ModelDownloader.formatBytes(total) + " · " + file);
                        }));
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing()) {
                        progress.dismiss();
                        Toast.makeText(activity, "Qwen4 storage is ready", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing()) {
                        progress.dismiss();
                        new AlertDialog.Builder(activity).setTitle("Storage move paused")
                                .setMessage(e.getMessage() == null ? "The old files are still available. Try again from Clean up storage." : e.getMessage())
                                .setPositiveButton("OK", null).show();
                    }
                });
            }
        }, "tf-model-store-migration").start();
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(0xff11151d);
        getWindow().setNavigationBarColor(0xff11151d);
        String id = getIntent().getStringExtra(EXTRA_MODEL);
        ModelSpec selected = id == null ? null : ModelSpec.byId(id);
        keep = selected == null ? ModelSpec.current(this) : selected;
        render();
    }

    private void render() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets system = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(system.left, system.top, system.right, system.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(24), dp(18), dp(24));
        content.setBackgroundColor(0xff11151d);
        scroll.addView(content);
        setContentView(scroll);

        content.addView(label(this, "Clean up storage", 24, 0xfff4f5f8, true));
        TextView sub = label(this, "Choose what to remove. Shared Qwen4 shards stay while an installed model uses them.",
                14, 0xffaeb6c4, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = dp(6);
        content.addView(sub, subLp);
        addStorageChart();
        TextView mapHelp = label(this, "Each Qwen4 folder keeps its config and index beside model-files.tsv. You can move a shard to another location the app can read, update its physical_path row, and keep the listed SHA-256 and size.",
                12, 0xff909aaa, false);
        LinearLayout.LayoutParams mapLp = new LinearLayout.LayoutParams(-1, -2);
        mapLp.topMargin = dp(9);
        content.addView(mapHelp, mapLp);

        if (ModelStore.hasLegacyQwenShards(this)) {
            long bytes = ModelStore.legacyQwenBytes(this);
            addCard("Move old Qwen4 shard files", ModelDownloader.formatBytes(bytes)
                            + " to organize. The app verifies each file and then removes the old copy.", "Review move",
                    () -> new AlertDialog.Builder(this).setTitle("Move Qwen4 files?")
                            .setMessage("The move keeps the same model files and frees no extra space. Continue?")
                            .setPositiveButton("Move", (d, w) -> runMigration(this))
                            .setNegativeButton("Cancel", null).show());
        }

        if (ModelDownloader.qwenStoreBusy()) {
            TextView busy = label(this, "Qwen4 storage is in use by a download. Cleanup actions are paused until it finishes.",
                    13, 0xffffc978, false);
            LinearLayout.LayoutParams busyLp = new LinearLayout.LayoutParams(-1, -2);
            busyLp.topMargin = dp(16);
            content.addView(busy, busyLp);
        } else {
            addPackedCards();
            addVariantCard();
            long orphanBytes = ModelStore.orphanBytes(this);
            if (orphanBytes > 0) {
                addCard("Remove unused stored shards", ModelDownloader.formatBytes(orphanBytes)
                                + " is no longer referenced by a Qwen4 model map. This can include shards left after a model update.",
                        "Review", () -> confirm("Remove unused stored shards?", "Free "
                                + ModelDownloader.formatBytes(ModelStore.orphanBytes(this)) + " without touching mapped model files.", () -> {
                            long freed = ModelStore.deleteOrphans(this);
                            Toast.makeText(this, "Freed " + ModelDownloader.formatBytes(freed), Toast.LENGTH_LONG).show();
                            render();
                        }));
            }
        }

        addCard("Open Android storage manager", "Review other apps and device files in Android Settings.", "Open Settings", () -> {
            try {
                Intent intent = new Intent(StorageManager.ACTION_MANAGE_STORAGE);
                startActivityForResult(intent, SYSTEM_STORAGE_REQUEST);
            } catch (Exception e) {
                Toast.makeText(this, "Android storage manager is unavailable on this device", Toast.LENGTH_LONG).show();
            }
        });

        if (content.getChildCount() <= 3) {
            TextView none = label(this, "No removable model files were found.", 14, 0xffaeb6c4, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(20);
            content.addView(none, lp);
        }
        Button done = new Button(this);
        done.setText("Done");
        done.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(-1, -2);
        doneLp.topMargin = dp(18);
        content.addView(done, doneLp);
    }

    private void addStorageChart() {
        long total = ModelStore.storageTotal(this);
        long free = ModelStore.storageFree(this);
        long app = Math.min(total, ModelStore.appModelBytes(this));
        long other = Math.max(0L, total - free - app);
        LinearLayout card = cardContainer();
        card.addView(label(this, "Storage use", 16, 0xfff4f5f8, true));
        StorageBar chart = new StorageBar(this, app, other, free, total);
        chart.setContentDescription("Storage use: model files " + ModelDownloader.formatBytes(app)
                + ", other used " + ModelDownloader.formatBytes(other) + ", free " + ModelDownloader.formatBytes(free));
        LinearLayout.LayoutParams chartLp = new LinearLayout.LayoutParams(-1, dp(16));
        chartLp.topMargin = dp(14);
        card.addView(chart, chartLp);
        addLegend(card, 0xff8f7cff, "Model files", app);
        addLegend(card, 0xff667386, "Other used", other);
        addLegend(card, 0xff36c998, "Free", free);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(18);
        content.addView(card, lp);
    }

    private void addLegend(LinearLayout card, int color, String name, long bytes) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        GradientDrawable mark = new GradientDrawable();
        mark.setColor(color);
        mark.setCornerRadius(dp(4));
        dot.setBackground(mark);
        row.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        TextView text = label(this, name, 13, 0xffb8c0cd, false);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, -2, 1);
        textLp.leftMargin = dp(8);
        row.addView(text, textLp);
        row.addView(label(this, ModelDownloader.formatBytes(bytes), 13, 0xfff4f5f8, true));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.topMargin = dp(8);
        card.addView(row, rowLp);
    }

    private void addPackedCards() {
        for (ModelSpec spec : new ModelSpec[]{ModelSpec.QWEN4, ModelSpec.QWEN4_ADDED}) {
            File dir = spec.dir(this);
            if (dir == null) continue;
            File packed = new File(dir, "experts_q2.bin");
            File partial = new File(dir, "experts_q2.bin.tmp");
            long bytes = (packed.isFile() ? packed.length() : 0) + (partial.isFile() ? partial.length() : 0);
            if (bytes <= 0) continue;
            addCard("Clear packed experts · " + spec.label, ModelDownloader.formatBytes(bytes)
                            + " recoverable. Model files stay installed; packed experts can be rebuilt.", "Clear",
                    () -> confirm("Clear packed experts for " + spec.label + "?", "Free "
                            + ModelDownloader.formatBytes(bytes) + ". The model will rebuild this file when needed.", () -> {
                        long freed = 0;
                        for (File f : new File[]{packed, partial}) if (f.isFile()) {
                            long n = f.length();
                            if (f.delete()) freed += n;
                        }
                        EngineBridge.reset();
                        Toast.makeText(this, "Freed " + ModelDownloader.formatBytes(freed), Toast.LENGTH_LONG).show();
                        render();
                    }));
        }
    }

    private void addVariantCard() {
        List<ModelSpec> qwen = new ArrayList<>();
        qwen.add(ModelSpec.QWEN4);
        if (ModelList.addedManifest(this) != null || ModelStore.hasLegacyQwenShards(this)
                && new File(getExternalFilesDir(null), "model-listed").isDirectory()) qwen.add(ModelSpec.QWEN4_ADDED);
        for (ModelSpec remove : qwen) {
            if (remove == keep) continue;
            long bytes = ModelDownloader.variantOnlyBytes(this, keep, remove);
            if (bytes <= 0) continue;
            addCard("Remove unused " + remove.label + " weights", ModelDownloader.formatBytes(bytes)
                            + " recoverable. Files used by " + keep.label + " remain.", "Remove",
                    () -> confirm("Remove " + remove.label + " weights?", "Files are matched by SHA-256 and size. "
                            + remove.label + " will need its unique shard files downloaded again.", () -> {
                        long freed = ModelDownloader.deleteVariantOnlyFiles(this, keep, remove);
                        Toast.makeText(this, "Freed " + ModelDownloader.formatBytes(freed), Toast.LENGTH_LONG).show();
                        render();
                    }));
        }
    }

    private void addCard(String title, String detail, String actionLabel, Runnable action) {
        LinearLayout card = cardContainer();
        card.addView(label(this, title, 15, 0xfff4f5f8, true));
        TextView body = label(this, detail, 13, 0xffb8c0cd, false);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, -2);
        bodyLp.topMargin = dp(7);
        card.addView(body, bodyLp);
        Button button = new Button(this);
        button.setText(actionLabel);
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams buttonLp = new LinearLayout.LayoutParams(-2, -2);
        buttonLp.gravity = Gravity.END;
        buttonLp.topMargin = dp(8);
        card.addView(button, buttonLp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        content.addView(card, lp);
    }

    private LinearLayout cardContainer() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xff1c2330);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), 0xff333d4c);
        card.setBackground(bg);
        return card;
    }

    private void confirm(String title, String message, Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setPositiveButton("Clear", (d, w) -> action.run())
                .setNegativeButton("Cancel", null).show();
    }

    private static TextView label(Activity activity, String text, float size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(size);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }

    private int dp(int value) { return dp(this, value); }
    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static final class StorageBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long[] values;
        private final long total;
        private final int[] colors = {0xff8f7cff, 0xff667386, 0xff36c998};

        StorageBar(Activity context, long app, long other, long free, long total) {
            super(context);
            this.values = new long[]{app, other, free};
            this.total = Math.max(1, total);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float radius = getHeight() / 2f;
            paint.setColor(0xff252d39);
            canvas.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), radius, radius, paint);
            float x = 0;
            for (int i = 0; i < values.length; i++) {
                float width = getWidth() * (Math.max(0, values[i]) / (float) total);
                if (values[i] > 0 && width < dp(3)) width = dp(3);
                width = Math.min(width, getWidth() - x);
                paint.setColor(colors[i]);
                canvas.drawRect(x, 0, x + width, getHeight(), paint);
                x += width;
                if (x >= getWidth()) break;
            }
        }

        private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }
    }
}
