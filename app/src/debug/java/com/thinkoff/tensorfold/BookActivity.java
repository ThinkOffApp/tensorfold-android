package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A finished picture book. Opening a book or coming back from the background never starts audio. */
public final class BookActivity extends Activity {
    private static final int IMPORT = 15275;
    private static final String BOOK = "book";
    private static final int FILL = LinearLayout.LayoutParams.MATCH_PARENT, WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private BookAudio audio;
    private StoryBook.Source source;
    private StoryBook book;
    private BookPlayback play;
    private String savedId;
    private boolean voice, sound, settingVoice, saving;
    /** The phone's own voice is ready for the pages without a recording. */
    private boolean phoneVoice;
    /** Said once for each book: a page has no recording, and the phone no voice for it. */
    private boolean saidSilent;
    private int load;
    private ImageView picture;
    private TextView title, text, number;
    private ScrollView scroll;
    private Button back, toggle, next, speak, sounds, save, shelf, record;
    private Runnable advance, watchdog;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        FrontMemory.install(getApplication(), false);   // Android may open this screen without the chat
        audio = new BookAudio(this, this::pause);
        layout();
        String id = state == null ? getIntent().getStringExtra(BOOK) : state.getString("book");
        open(id, state == null ? 0 : state.getInt("page"));
        if (state != null) {
            // Turned, or brought back by Android after it closed the whole app: a story it cut off then goes on.
            if (StoryActivity.cutOff(this)) newStory();
            return;
        }
        if (id != null) StoryService.seen(this, id);
        else if (StoryActivity.waits(this)) newStory();
    }

    static Intent intent(Context context, String book) {
        return new Intent(context, BookActivity.class).putExtra(BOOK, book)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String id = intent.getStringExtra(BOOK);
        if (id == null) return;
        StoryService.seen(this, id);
        open(id, 0);
    }

    private void newStory() { startActivity(new Intent(this, StoryActivity.class)); }

    private int dp(int value) { return BookLook.dp(this, value); }

    private LinearLayout row(boolean horizontal) { return BookLook.row(this, horizontal); }

    private TextView label(int size, boolean bold) { return BookLook.label(this, size, bold); }

    private Button button(String text, boolean main, Runnable action) { return BookLook.button(this, text, main, action); }

    private void part(LinearLayout row, View child, float weight) { BookLook.part(row, child, weight); }

    private void layout() {
        LinearLayout root = row(false);
        BookLook.page(this, root);

        LinearLayout toolbar = row(true);
        part(toolbar, button("Close", false, this::finish), 1);
        part(toolbar, shelf = button("My books", false, this::library), 1.4f);
        part(toolbar, button("New story", false, this::newStory), 1.4f);
        part(toolbar, save = button("Save", false, this::saveBook), 1);
        root.addView(toolbar, FILL, WRAP);
        title = label(21, true);
        title.setPadding(dp(4), dp(6), dp(4), dp(8));
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        root.addView(title, FILL, WRAP);

        boolean wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        LinearLayout page = row(wide);
        picture = new ImageView(this);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setOnClickListener(v -> go(true));
        page.addView(picture, new LinearLayout.LayoutParams(wide ? 0 : FILL, wide ? FILL : 0, wide ? 1f : 1.9f));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        text = label(20, false);
        text.setPadding(dp(12), dp(10), dp(12), dp(10));
        text.setLineSpacing(dp(2), 1.1f);
        text.setOnClickListener(v -> go(true));
        scroll.addView(text, new ScrollView.LayoutParams(FILL, WRAP));
        page.addView(scroll, new LinearLayout.LayoutParams(wide ? 0 : FILL, wide ? FILL : 0, 1));
        root.addView(page, new LinearLayout.LayoutParams(FILL, 0, 1));

        LinearLayout options = row(true);
        part(options, speak = button("Voice off", false, this::toggleVoice), 1.3f);
        part(options, number = label(15, true), 1);
        part(options, sounds = button("Sound off", false, this::toggleSound), 1.3f);
        root.addView(options, FILL, WRAP);
        LinearLayout more = row(true);
        part(more, record = button("Record a voice for this book", false, this::record), 1);
        root.addView(more, FILL, WRAP);
        LinearLayout controls = row(true);
        part(controls, back = button("Back", false, () -> go(false)), 1);
        part(controls, toggle = button("Play", true, this::togglePlayback), 1.4f);
        part(controls, next = button("Next", false, () -> go(true)), 1);
        root.addView(controls, FILL, WRAP);
        setContentView(root);
        controls();
    }

    private void open(String id, int start) {
        pause();
        int request = ++load;
        play = null;
        source = null;
        book = null;
        picture.setTag(null);
        voice = sound = settingVoice = phoneVoice = saidSilent = false;
        savedId = id;
        picture.setImageDrawable(null);
        title.setText("Dreamworld");
        text.setText("Opening book…");
        controls();
        files.execute(() -> {
            try {
                StoryBook.Source src = id == null ? name -> getAssets().open("dreamworld/" + name)
                        : StoryBook.source(getFilesDir(), id);
                StoryBook story = StoryBook.load(src);
                ui.post(() -> {
                    if (load != request || isDestroyed()) return;
                    book = story;
                    source = src;
                    title.setText(story.title);
                    play = new BookPlayback(book.pages.size(), start);
                    voice = book.recordedPages() > 0;   // heard only after Play
                    display();
                    if (voice && !recorded()) openPhoneVoice(false);   // for the other pages
                });
            } catch (IOException e) {
                ui.post(() -> {
                    if (load != request || isDestroyed()) return;
                    text.setText("Couldn’t open this book. Choose another from My books.");
                });
            }
        });
    }

    private void controls() {
        boolean ready = play != null;
        save.setEnabled(ready && savedId == null && !saving);
        save.setText(saving ? "Saving…" : savedId == null ? "Save" : "Saved");
        shelf.setEnabled(!saving);
        toggle.setEnabled(ready);
        back.setEnabled(ready && play.index() > 0);
        next.setEnabled(ready && !play.ended());
        speak.setEnabled(ready && !settingVoice);
        sounds.setEnabled(ready);
        speak.setText(settingVoice ? "Preparing…" : voice ? "Voice on" : "Voice off");
        sounds.setText(sound ? "Sound on" : "Sound off");
        record.setVisibility(ready && savedId != null && StoryVoice.wanted(book) && !StoryService.running()
                && VoiceModels.offered(this) ? View.VISIBLE : View.GONE);
        number.setText(ready ? (play.index() + 1) + " / " + play.count : "");
        toggle.setText(!ready ? "Wait" : play.ended() ? "Replay" : play.playing() ? "Pause" : "Play");
        next.setText(ready && play.index() + 1 == play.count ? "End" : "Next");
        for (Button b : new Button[]{save, shelf, back, toggle, next, speak, sounds}) b.setAlpha(b.isEnabled() ? 1f : .52f);
        if (ready && play.playing()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void go(boolean forward) {
        if (play == null || forward && play.ended()) return;
        if (forward) play.next(); else play.previous();
        display();
    }

    private void togglePlayback() {
        if (play.playing()) pause();
        else {
            play.play();
            display();
        }
    }

    private void stopPage() {
        if (advance != null) ui.removeCallbacks(advance);
        if (watchdog != null) ui.removeCallbacks(watchdog);
        advance = watchdog = null;
        audio.stopVoice();
    }

    private void pause() {
        if (play == null) return;
        if (play.playing()) play.pause();
        stopPage();
        audio.stop();
        controls();
    }

    /** Every page, with or without the title: the phone's own voice is not needed. */
    private boolean recorded() { return book.recordedPages() == book.pages.size(); }

    /** One button for a book that was finished before the voice was on this phone, or that misses it on some pages. */
    private void record() {
        if (!VoiceModels.ready(this)) {
            VoiceModelPicker.show(this);
            return;
        }
        pause();
        String id = savedId;
        files.execute(() -> {
            StoryVoice.Reading reading = null;
            boolean whole = false;
            try {
                reading = StoryVoice.saved(getFilesDir(), id);
                reading.recorded();   // what a killed app has left needs no new recording
                whole = !StoryVoice.wanted(StoryBook.load(StoryBook.source(getFilesDir(), id)));
            } catch (IOException ignored) { }
            StoryVoice.Reading found = reading;
            boolean made = whole;   // since this screen opened the book
            ui.post(() -> {
                if (isDestroyed() || isFinishing() || !id.equals(savedId)) return;
                if (found == null) {
                    toast("Couldn’t open this book.");
                    return;
                }
                if (made) {
                    open(id, 0);
                    return;
                }
                StoryService.record(this, found);
                newStory();   // that screen shows how far it is
            });
        });
    }

    private void toggleVoice() {
        if (voice || recorded()) {
            voice = !voice;
            restartIfPlaying();
            return;
        }
        openPhoneVoice(true);
    }

    /** {@code turnOn}: the person asked for the voice. Otherwise only the pages without a recording need it, and nothing changes for the others. */
    private void openPhoneVoice(boolean turnOn) {
        settingVoice = true;
        controls();
        StoryBook expected = book;
        audio.openVoice(book.language, ready -> {
            if (book != expected || isDestroyed()) return;
            settingVoice = false;
            phoneVoice = ready;
            if (!turnOn) {
                controls();
                return;
            }
            voice = ready || book.recordedPages() > 0;
            if (!voice) toast("No installed offline voice for this language. You can still read along.");
            restartIfPlaying();
        });
    }

    private void toggleSound() {
        sound = !sound;
        controls();
        if (!sound) {
            audio.stopSound();
            if (!voice) audio.stop();
        } else if (play.playing()) {
            startLoop(play, play.revision(), book.pages.get(play.index()));
        }
    }

    private void startLoop(BookPlayback current, long revision, StoryBook.Page page) {
        if (!sound || page.sound == null || audio.has(page.sound)) return;
        if (!audio.focus()) {
            sound = false;
            controls();
            toast("Audio is busy.");
            return;
        }
        StoryBook.Source src = source;
        files.execute(() -> {
            byte[] data = null;
            try { data = BookAudio.read(src, page.sound); } catch (IOException ignored) { }
            byte[] loop = data;
            ui.post(() -> {
                if (isDestroyed() || play != current || !sound || !current.playing()
                        || revision != current.revision() || audio.has(page.sound)) return;
                if (loop == null) toast("This page’s sound is unavailable.");
                else audio.loop(page.sound, loop, () -> toast("Couldn’t play the sound."));
            });
        });
    }

    private void restartIfPlaying() {
        if (play.playing()) {
            play.play();
            display();
        } else controls();
    }

    private void display() {
        stopPage();
        controls();
        BookPlayback current = play;
        long revision = current.revision();
        StoryBook.Page page = book.pages.get(current.index());
        text.setText(page.narration);
        scroll.scrollTo(0, 0);
        picture.setContentDescription("Page " + (current.index() + 1) + " of " + current.count + ". Tap to continue.");
        if (!current.playing()) audio.stop();
        audio.under(voice && page.voice != null);
        if (!sound || !audio.has(page.sound)) audio.stopSound();
        if (current.ended() && page.image.equals(picture.getTag())) return;
        if (current.playing() && (voice || sound) && !audio.focus()) {
            pause();
            toast("Audio is busy. Tap Play to try again.");
            return;
        }
        StoryBook.Source src = source;
        boolean needArt = !page.image.equals(picture.getTag());
        if (needArt) {
            picture.setImageDrawable(null);
            picture.setTag(null);
        }
        files.execute(() -> {
            Bitmap bmp = needArt ? decode(src, page.image) : null;
            ui.post(() -> {
                if (isDestroyed() || play != current || current.index() >= current.count
                        || book.pages.get(current.index()) != page) return;
                if (bmp != null) {
                    picture.setImageBitmap(bmp);
                    picture.setTag(page.image);
                }
                if (revision != current.revision()) return;
                if (needArt && bmp == null) toast("This page’s picture couldn’t be opened.");
                if (!current.playing()) return;
                startLoop(current, revision, page);
                narrate(current, revision, page);
            });
        });
    }

    private Bitmap decode(StoryBook.Source src, String image) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            try (InputStream input = src.open(image)) { BitmapFactory.decodeStream(input, null, opts); }
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = 1;
            while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1536) opts.inSampleSize *= 2;
            try (InputStream input = src.open(image)) { return BitmapFactory.decodeStream(input, null, opts); }
        } catch (IOException e) {
            return null;
        }
    }

    /** On the first page the recorded title comes before the page. */
    private void narrate(BookPlayback current, long revision, StoryBook.Page page) {
        String caption = page.narration;
        advance = () -> {
            if (current == play && current.complete(revision)) display();
        };
        long duration = BookPlayback.readingMs(caption);
        if (!voice) {
            ui.postDelayed(advance, duration);
            return;
        }
        Runnable turn = advance;
        watchdog = () -> {
            if (current != play || current.revision() != revision) return;
            voice = false;
            pause();
            toast("The voice stopped. Tap Play to read without narration.");
        };
        ui.postDelayed(watchdog, duration * 3 + 8000);
        Runnable done = () -> {
            ui.removeCallbacks(watchdog);
            ui.postDelayed(turn, 650);
        };
        Runnable phone = () -> {
            if (!phoneVoice) {   // a page that was not recorded, in a book whose other pages are
                if (!settingVoice && !saidSilent) {
                    saidSilent = true;
                    toast("This page has no recording, and this phone has no offline voice for it. You can read along.");
                }
                ui.removeCallbacks(watchdog);
                ui.postDelayed(turn, duration);
                return;
            }
            audio.speak(caption, done, () -> {
                ui.removeCallbacks(watchdog);
                phoneVoice = false;
                voice = book.recordedPages() > 0;   // the recordings go on
                saidSilent = true;
                controls();
                toast("Voice unavailable. Continuing with text.");
                ui.postDelayed(turn, duration);
            });
        };
        Runnable read = () -> tell(current, revision, page.voice, done, phone);
        if (current.index() == 0 && book.titleVoice != null) tell(current, revision, book.titleVoice, read, read);
        else read.run();
    }

    /** Plays one recording. {@code without}: there is none, or it can't be played. */
    private void tell(BookPlayback current, long revision, String recording, Runnable then, Runnable without) {
        if (recording == null) {
            without.run();
            return;
        }
        StoryBook.Source src = source;
        files.execute(() -> {
            byte[] data = null;
            try { data = BookAudio.readVoice(src, recording); } catch (IOException ignored) { }
            byte[] wav = data;
            ui.post(() -> {
                if (isDestroyed() || play != current || !current.playing() || revision != current.revision()) return;
                if (wav == null) without.run();
                else audio.play(wav, then, without);
            });
        });
    }

    private void saveBook() {
        saving = true;
        controls();
        StoryBook story = book;
        StoryBook.Source src = source;
        files.execute(() -> {
            String id = null;
            try { id = story.save(getFilesDir(), src); } catch (IOException ignored) { }
            String saved = id;
            ui.post(() -> {
                if (isDestroyed()) return;
                saving = false;
                if (story == book) savedId = saved;
                controls();
                toast(saved == null ? "Couldn’t save this book." : "Saved in My books.");
            });
        });
    }

    private void library() {
        pause();
        files.execute(() -> {
            List<StoryBook> all = StoryBook.list(getFilesDir());
            String[] rows = new String[all.size() + 1];
            rows[0] = "Open sample book";
            for (int i = 0; i < all.size(); i++) rows[i + 1] = all.get(i).title;
            ui.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                AlertDialog dialog = new AlertDialog.Builder(this).setTitle("My books")
                        .setItems(rows, (d, index) -> open(index == 0 ? null : all.get(index - 1).id, 0))
                        .setPositiveButton("Import folder", (d, w) -> {
                            try {
                                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), IMPORT);
                            } catch (android.content.ActivityNotFoundException e) {
                                toast("No folder picker available.");
                            }
                        })
                        .setNegativeButton("Close", null).show();
                dialog.getListView().setOnItemLongClickListener((parent, view, index, item) -> {
                    if (index == 0) return false;
                    dialog.dismiss();
                    remove(all.get(index - 1));
                    return true;
                });
            });
        });
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != IMPORT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        pause();
        saving = true;
        controls();
        files.execute(() -> {
            String result = null;
            try { result = BookFolder.importBook(this, data.getData()); }
            catch (IOException | RuntimeException ignored) { }
            String id = result;
            ui.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                saving = false;
                controls();
                if (id == null) toast("Choose a folder with book.json and all its pictures and sounds.");
                else open(id, 0);
            });
        });
    }

    private void remove(StoryBook saved) {
        new AlertDialog.Builder(this).setTitle("Delete “" + saved.title + "”?")
                .setMessage("This removes the saved book, pictures and sounds from this phone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> files.execute(() -> {
                    try {
                        StoryBook.delete(getFilesDir(), saved.id);
                        ui.post(() -> {
                            if (!isDestroyed() && saved.id.equals(savedId)) open(null, 0);
                        });
                    } catch (IOException e) {
                        ui.post(() -> toast("Couldn’t remove the book."));
                    }
                })).show();
    }

    private void toast(String message) {
        if (!isDestroyed() && !isFinishing()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("book", savedId);
        out.putInt("page", play == null ? 0 : play.index());
    }

    @Override protected void onResume() {
        super.onResume();
        controls();   // the story voice may have come, or its work may have ended
    }

    @Override protected void onPause() {
        pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        load++;
        audio.close();
        files.shutdown();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
