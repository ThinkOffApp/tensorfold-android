package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

/** One wish in, one book out. StoryService does the work, so this screen may be turned or closed at any moment. */
public final class StoryActivity extends Activity {
    private static final int WISH = 1;   // with an id Android keeps the text when the phone is turned
    private static final int FILL = LinearLayout.LayoutParams.MATCH_PARENT, WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private final Runnable changed = this::render;
    private final java.util.Map<String, StoryDownloads.Snapshot> dlState = new java.util.HashMap<>();
    private final java.util.Set<String> dlDone = new java.util.HashSet<>();
    private String lastDownloadsKey = null;
    private final DownloadService.Observer dlObserver = new DownloadService.Observer() {
        @Override public void onProgress(String modelId, long done, long total, String phase) {
            if (!isTrackedModel(modelId)) return;
            runOnUiThread(() -> {
                StoryDownloads.Snapshot prev = dlState.get(modelId);
                StoryDownloads.State st = (prev != null && prev.state == StoryDownloads.State.WAITING)
                        ? StoryDownloads.State.WAITING : StoryDownloads.State.DOWNLOADING;
                dlState.put(modelId, new StoryDownloads.Snapshot(st, done, total, phase));
                renderDownloads();
            });
        }

        @Override public void onWaiting(String modelId, boolean waiting, String phase) {
            if (!isTrackedModel(modelId)) return;
            runOnUiThread(() -> {
                StoryDownloads.Snapshot prev = dlState.get(modelId);
                long done = prev != null ? prev.doneBytes : 0L;
                long total = prev != null ? prev.totalBytes : 0L;
                dlState.put(modelId, waiting
                        ? StoryDownloads.Snapshot.waiting(done, total, phase)
                        : StoryDownloads.Snapshot.downloading(done, total, phase));
                renderDownloads();
            });
        }

        @Override public void onComplete(String modelId) {
            if (!isTrackedModel(modelId)) return;
            runOnUiThread(() -> {
                dlState.remove(modelId);
                dlDone.add(modelId);
                renderDownloads();
            });
        }

        @Override public void onPaused(String modelId, long done, long total) {
            if (!isTrackedModel(modelId)) return;
            runOnUiThread(() -> {
                dlState.put(modelId, StoryDownloads.Snapshot.paused(done, total));
                renderDownloads();
            });
        }

        @Override public void onError(String modelId, String message) {
            if (!isTrackedModel(modelId)) return;
            runOnUiThread(() -> {
                StoryDownloads.Snapshot prev = dlState.get(modelId);
                long done = prev != null ? prev.doneBytes : 0L;
                long total = prev != null ? prev.totalBytes : 0L;
                dlState.put(modelId, StoryDownloads.Snapshot.error(done, total, message));
                renderDownloads();
            });
        }
    };
    private StoryDraft draft;
    private String said;
    private EditText wish;
    private TextView title, line, message, about;
    private ProgressBar bar;
    private LinearLayout asking, downloads, working, resting;
    private Button stop;

    static Intent intent(Context c) {
        return new Intent(c, StoryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    /** A book is being made, was finished with nobody looking, or was left when the app was closed. */
    static boolean waits(Context c) {
        return StoryService.running() || StoryService.finished() || cutOff(c);
    }

    /** The app was closed while it worked, and nothing goes on yet. */
    static boolean cutOff(Context c) {
        return !StoryService.running() && !StoryService.finished() && new StoryDraft(c.getFilesDir()).running();
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        FrontMemory.install(getApplication(), false);
        draft = new StoryDraft(getFilesDir());
        said = state == null ? null : state.getString("said");
        layout();
    }

    private LinearLayout group(LinearLayout parent) {
        LinearLayout group = BookLook.row(this, false);
        parent.addView(group, FILL, WRAP);
        return group;
    }

    private void add(LinearLayout group, View child, int above) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(FILL, WRAP);
        params.topMargin = BookLook.dp(this, above);
        group.addView(child, params);
    }

    private TextView note(String text) {
        TextView t = BookLook.label(this, 15, false);
        t.setText(text);
        return t;
    }

    private void layout() {
        LinearLayout root = BookLook.row(this, false);
        BookLook.page(this, root);
        LinearLayout toolbar = BookLook.row(this, true);
        BookLook.part(toolbar, BookLook.button(this, "Close", false, this::finish), 1);
        BookLook.part(toolbar, new Space(this), 2.4f);
        root.addView(toolbar, FILL, WRAP);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(FILL, 0, 1));
        LinearLayout page = BookLook.row(this, false);
        int side = BookLook.dp(this, 10);
        page.setPadding(side, side, side, side);
        scroll.addView(page, new ScrollView.LayoutParams(FILL, WRAP));

        title = BookLook.label(this, 21, true);
        page.addView(title, FILL, WRAP);
        message = BookLook.label(this, 17, false);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(page, message, 14);

        asking = group(page);
        wish = new EditText(this);
        wish.setId(WISH);
        wish.setHint("A bedtime story of two cats on a rainy camping trip");
        wish.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        wish.setMinLines(3);
        wish.setGravity(Gravity.TOP | Gravity.START);
        wish.setTextColor(BookLook.INK);
        wish.setHintTextColor(0xff5f7079);
        wish.setTextSize(18);
        wish.setBackground(BookLook.round(this, BookLook.PALE, 16));
        int inside = BookLook.dp(this, 14);
        wish.setPadding(inside, inside, inside, inside);
        add(asking, wish, 14);
        add(asking, BookLook.button(this, "Make my book", true, this::make), 14);
        downloads = group(asking);
        add(asking, note("A book takes about half an hour. Start it when you put your phone on the charger, for example at night.\n\nSix pages with pictures and, if the sound model is on this phone, quiet sounds. "
                + (VoiceModels.offered(this) ? "With the story voice on this phone, an English book is also read aloud by a recorded voice. " : "")
                + "Everything is made on this phone."), 14);

        working = group(page);
        line = BookLook.label(this, 20, true);
        line.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(working, line, 24);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(BookLook.TEAL));
        bar.setIndeterminateTintList(ColorStateList.valueOf(BookLook.TEAL));
        add(working, bar, 14);
        add(working, about = note(""), 14);
        add(working, stop = BookLook.button(this, "Stop", false, StoryService::stop), 24);

        resting = group(page);
        add(resting, BookLook.button(this, "Continue", true, () -> begin(null)), 24);
        add(resting, BookLook.button(this, "Discard", false, this::discard), 10);
        setContentView(root);
    }

    @Override protected void onStart() {
        super.onStart();
        StoryService.show(changed);
        DownloadService.observe(dlObserver);
        // This goes on by itself.
        if (cutOff(this) && draft.resume()) begin(null);
        else render();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!StoryService.running()) renderDownloads();
    }

    @Override protected void onStop() {
        DownloadService.unobserve(dlObserver);
        StoryService.hide(changed);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("said", said);
    }

    private void make() {
        String text = wish.getText().toString().trim();
        said = StoryRules.wish(text);
        if (said != null) {
            render();
            return;
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(wish.getWindowToken(), 0);
        begin(text);
    }

    private void begin(String text) {
        said = null;
        StoryService.start(this, text);
        render();
    }

    private void discard() {
        new AlertDialog.Builder(this).setTitle("Discard this book?")
                .setMessage("This removes the finished pictures and sounds of this unfinished book.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Discard", (d, w) -> {
                    if (StoryService.running()) return;
                    draft.delete();
                    said = null;
                    wish.setText("");
                    render();
                }).show();
    }

    /** From onStart() and on every change of the service, while this screen is visible. */
    private void render() {
        StoryMaker.Result last = StoryService.takeResult(this);
        if (last != null && last.book != null) {
            if (last.note != null) Toast.makeText(this, last.note, Toast.LENGTH_LONG).show();
            startActivity(BookActivity.intent(this, last.book));
            finish();
            return;
        }
        if (last != null) said = last.error == null ? last.note : last.error;
        boolean busy = StoryService.running();
        // Without a plan nothing is lost: the wish is there to be changed.
        boolean begun = !busy && draft.exists() && (draft.plan() != null || draft.saving());
        asking.setVisibility(busy || begun ? View.GONE : View.VISIBLE);
        working.setVisibility(busy ? View.VISIBLE : View.GONE);
        resting.setVisibility(begun ? View.VISIBLE : View.GONE);
        boolean voice = busy && StoryService.recording();
        title.setText(voice ? "Story voice" : "New story");
        if (busy) {
            about.setText(voice ? "The title and each page are recorded on this phone, one after the other. Keep it on the charger. You can leave the app and switch the screen off. Pages that are finished keep their voice."
                    : "A book takes about half an hour. Keep your phone on the charger. You can leave the app and switch the screen off. If the phone closes the app, open Dreamworld again and it goes on.");
            line.setText(StoryService.text());
            bar.setIndeterminate(StoryService.total() == 0);
            bar.setMax(Math.max(1, StoryService.total()));
            bar.setProgress(StoryService.done());
            stop.setEnabled(!StoryService.stopping());
            stop.setAlpha(stop.isEnabled() ? 1f : .52f);
        } else if (!begun && wish.length() == 0 && draft.wish() != null) {
            wish.setText(draft.wish());
        }
        String shown = said != null ? said : begun ? draft.pictures() + " of " + StoryPlan.PAGES + " pictures are ready."
                : "What should the book be about?";
        message.setText(shown);
        message.setVisibility(busy ? View.GONE : View.VISIBLE);
        if (!busy && !begun) renderDownloads();
    }

    private boolean kleinReady() {
        ModelSpec spec = StoryDownloads.PICTURE_MODEL.spec;
        try {
            return (dlDone.contains(spec.id) || !ModelDownloader.isRunning(spec))
                    && ImageModels.ready(spec.dir(this), ModelDownloader.bundledManifest(this, spec));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean soundReady() {
        for (AudioModels.Model m : AudioModels.all()) {
            try {
                if ((dlDone.contains(m.spec.id) || !ModelDownloader.isRunning(m.spec))
                        && AudioModels.ready(m.spec.dir(this), ModelDownloader.bundledManifest(this, m.spec))) {
                    return true;
                }
            } catch (Exception ignored) {
                // Check next sound pack.
            }
        }
        return false;
    }

    private long manifestBytes(ModelSpec spec) {
        try {
            return ModelDownloader.bundledManifest(this, spec).totalBytes;
        } catch (Exception e) {
            return 0L;
        }
    }

    private boolean isTrackedModel(String modelId) {
        return StoryDownloads.PICTURE_MODEL.id.equals(modelId)
                || StoryDownloads.SOUND_MODEL.id.equals(modelId)
                || VoiceModels.CARAMEL.id.equals(modelId);
    }

    /** Whether every file of a Qwen4 is on this phone: the app's own or the one from the model list. */
    private boolean qwenReady() {
        for (ModelSpec spec : new ModelSpec[]{ModelSpec.QWEN4, ModelSpec.QWEN4_ADDED}) {
            java.io.File dir = spec.dir(this);
            if (dir == null || !dir.isDirectory() || ModelDownloader.isRunning(spec)) continue;
            try {
                ModelCheck.Report sizes = ModelCheck.sizes(dir, ModelDownloader.loadManifest(this, spec).files);
                if (sizes.count(ModelCheck.State.MISSING) + sizes.count(ModelCheck.State.WRONG_SIZE) == 0) return true;
            } catch (Exception ignored) {
                // No file list: not this one.
            }
        }
        return false;
    }

    /** That a book needs Qwen4 too, or null when it is here. */
    private String qwenNote() {
        if (qwenReady()) return null;
        long total = 0;
        try {
            total = ModelDownloader.loadManifest(this, ModelSpec.QWEN4).totalBytes;
        } catch (Exception ignored) {
            // The list in the app always has it.
        }
        return StoryDownloads.chatModelNote(total, ModelSpec.QWEN4.bytesOnPhone(this) > 0 || ModelDownloader.isRunning(ModelSpec.QWEN4),
                DeviceSupport.check(this, ModelSpec.QWEN4).level == DeviceSupport.Level.TOO_OLD);
    }

    private void renderDownloads() {
        if (downloads == null) return;
        ModelSpec klein = StoryDownloads.PICTURE_MODEL.spec;
        ModelSpec sound = StoryDownloads.SOUND_MODEL.spec;
        boolean kReady = kleinReady();
        boolean sReady = soundReady();
        if (kReady) dlState.remove(klein.id);
        if (sReady) dlState.remove(sound.id);

        StoryDownloads.Snapshot kSnap = StoryDownloads.resolve(
                dlState.get(klein.id), ModelDownloader.isRunning(klein),
                StoryDownloads.bytesInDir(klein.dir(this)), manifestBytes(klein));
        StoryDownloads.Snapshot sSnap = StoryDownloads.resolve(
                dlState.get(sound.id), ModelDownloader.isRunning(sound),
                StoryDownloads.bytesInDir(sound.dir(this)), manifestBytes(sound));

        ModelSpec voice = VoiceModels.CARAMEL;
        boolean voiceMissing = VoiceModels.offered(this)
                && !(dlDone.contains(voice.id) ? VoiceModels.complete(this) : VoiceModels.ready(this));
        if (!voiceMissing) dlState.remove(voice.id);
        StoryDownloads.Snapshot vSnap = StoryDownloads.resolve(
                dlState.get(voice.id), ModelDownloader.isRunning(voice),
                StoryDownloads.bytesInDir(voice.dir(this)), manifestBytes(voice));

        java.util.List<StoryDownloads.Row> rows = StoryDownloads.missingRows(kReady, kSnap, sReady, sSnap, voiceMissing, vSnap);
        String qwen = qwenNote();
        StringBuilder key = new StringBuilder().append(qwen).append('\n');
        for (StoryDownloads.Row item : rows) {
            key.append(item.spec.id).append('|').append(item.summary()).append('|').append(item.buttonLabel()).append('\n');
        }
        String nextKey = key.toString();
        if (nextKey.equals(lastDownloadsKey)) return;
        lastDownloadsKey = nextKey;

        downloads.removeAllViews();
        downloads.setVisibility(rows.isEmpty() && qwen == null ? View.GONE : View.VISIBLE);
        if (qwen != null) add(downloads, note(qwen), 14);
        for (StoryDownloads.Row item : rows) {
            LinearLayout row = BookLook.row(this, true);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = BookLook.label(this, 15, false);
            label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            label.setText(item.summary());
            label.setPadding(BookLook.dp(this, 4), 0, BookLook.dp(this, 10), 0);
            Button btn = BookLook.button(this, item.buttonLabel(), false, () -> onDownloadRowClick(item));
            BookLook.part(row, label, 1.7f);
            BookLook.part(row, btn, 1f);
            add(downloads, row, 10);
        }
    }

    private void onDownloadRowClick(StoryDownloads.Row item) {
        if (ModelDownloader.isRunning(item.spec)) {
            DownloadService.pause(this, item.spec);
            return;
        }
        if (item.needsTermsPrompt() && item.audioModel != null) {
            showAudioTerms(item.audioModel);
            return;
        }
        startModelDownload(item.spec);
    }

    private void showAudioTerms(AudioModels.Model model) {
        TextView terms = new TextView(this);
        int pad = BookLook.dp(this, 20);
        terms.setPadding(pad, pad, pad, pad);
        terms.setText(StoryDownloads.termsText(model));
        Linkify.addLinks(terms, Linkify.WEB_URLS);
        terms.setMovementMethod(LinkMovementMethod.getInstance());
        ScrollView scroll = new ScrollView(this);
        scroll.addView(terms);
        new AlertDialog.Builder(this)
                .setTitle(model.spec.label)
                .setView(scroll)
                .setPositiveButton("Agree and download", (d, w) -> startModelDownload(model.spec))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startModelDownload(ModelSpec spec) { MediaSupport.before(this, spec, () -> download(spec)); }

    private void download(ModelSpec spec) {
        long disk = StoryDownloads.bytesInDir(spec.dir(this));
        long total = manifestBytes(spec);
        dlDone.remove(spec.id);
        dlState.put(spec.id, StoryDownloads.Snapshot.downloading(disk, total, ""));
        renderDownloads();
        try {
            DownloadService.start(this, spec);
            Toast.makeText(this, "Check notifications for download progress.", Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            dlState.put(spec.id, StoryDownloads.Snapshot.error(disk, total, "Couldn’t start the download."));
            renderDownloads();
        }
    }
}
