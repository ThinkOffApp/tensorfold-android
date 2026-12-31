package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.IllformedLocaleException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A finished book, playable from bundled assets or a private folder without regenerating the media. */
final class StoryBook {
    interface Source { InputStream open(String name) throws IOException; }

    private static final String MANIFEST = "book.json";
    private static final String ID = "[A-Za-z0-9_-]{43}";
    private static final String IMAGE = "(?i)[a-z0-9_-]+\\.(png|webp|jpg)";
    private static final String SOUND = "(?i)[a-z0-9_-]+\\.(wav|ogg|mp3)";

    static final class Page {
        final String narration, image, sound;
        /** The recorded narration, or null: then the phone's own voice reads. */
        final String voice;

        private Page(JSONObject page) throws IOException {
            narration = text(page, "narration", 3000);
            image = text(page, "image", 120);
            sound = page.isNull("sound") ? null : text(page, "sound", 120);
            voice = page.isNull("voice") ? null : text(page, "voice", 120);
            if (!image.matches(IMAGE) || (sound != null && !sound.matches(SOUND)) || (voice != null && !voice.matches(SOUND))) {
                throw new IOException("Invalid picture or sound name.");
            }
        }
    }

    final String id, title, language;
    /** The recorded title, or null. */
    final String titleVoice;
    final List<Page> pages;
    private final byte[] manifest;

    private StoryBook(String id, byte[] bytes) throws IOException {
        this.id = id;
        manifest = bytes;
        try {
            JSONObject json = new JSONObject(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
            title = text(json, "title", 160);
            language = text(json, "language", 48);
            if (new Locale.Builder().setLanguageTag(language).build().getLanguage().isEmpty()) {
                throw new IOException("Missing narration language.");
            }
            titleVoice = json.isNull("titleVoice") ? null : text(json, "titleVoice", 120);
            if (titleVoice != null && !titleVoice.matches(SOUND)) throw new IOException("Invalid voice name.");
            JSONArray items = json.getJSONArray("pages");
            if (items.length() < 1 || items.length() > 24) throw new IOException("A book needs 1 to 24 pages.");
            List<Page> parsed = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) parsed.add(new Page(items.getJSONObject(i)));
            pages = Collections.unmodifiableList(parsed);
        } catch (JSONException | IllformedLocaleException e) {
            throw new IOException("Couldn’t read this book.", e);
        }
    }

    /** The recording of a page, or of the title for 0. Null when there is none. */
    String voice(int n) { return n == 0 ? titleVoice : pages.get(n - 1).voice; }

    /** How many of the pages and the title are recorded. */
    int recorded() {
        int count = 0;
        for (int n = 0; n <= pages.size(); n++) if (voice(n) != null) count++;
        return count;
    }

    /** The same without the title. */
    int recordedPages() { return recorded() - (titleVoice == null ? 0 : 1); }

    static String voiceName(int n) { return "voice" + n + ".wav"; }

    private static String text(JSONObject obj, String key, int limit) throws IOException {
        Object value = obj.opt(key);
        if (!(value instanceof String)) throw new IOException("Expected text for " + key + ".");
        String s = (String) value;
        if (s.length() > limit || s.trim().isEmpty() || s.indexOf('\0') >= 0) throw new IOException("Invalid " + key + ".");
        return s;
    }

    static StoryBook load(Source source) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        copy(source, MANIFEST, data, 256 * 1024);
        return new StoryBook(source instanceof Saved ? ((Saved) source).id : null, data.toByteArray());
    }

    private static int copy(Source source, String name, OutputStream out, int limit) throws IOException {
        int size = 0;
        try (InputStream input = source.open(name)) {
            if (input == null) throw new IOException("Missing book file.");
            byte[] buf = new byte[16384];
            for (int n; (n = input.read(buf)) != -1;) {
                size += n;
                if (size > limit) throw new IOException("Book too large.");
                out.write(buf, 0, n);
            }
        }
        if (size == 0) throw new IOException("Empty book file.");
        return size;
    }

    private static File shelf(File filesDir) throws IOException {
        File root = new File(filesDir, "books");
        if (Files.isSymbolicLink(root.toPath())) throw new IOException("Invalid bookshelf.");
        return root;
    }

    static File folder(File filesDir, String id) throws IOException {
        if (id == null || !id.matches(ID)) throw new IOException("Invalid book ID.");
        File dir = new File(shelf(filesDir), id);
        if (Files.isSymbolicLink(dir.toPath())) throw new IOException("Invalid book folder.");
        return dir;
    }

    private static final class Saved implements Source {
        final String id;
        final File dir;

        Saved(File filesDir, String id) throws IOException {
            this.id = id;
            dir = folder(filesDir, id);
            if (!dir.isDirectory()) throw new IOException("Book no longer available.");
        }

        @Override public InputStream open(String name) throws IOException {
            if (name == null || !(MANIFEST.equals(name) || name.matches(IMAGE) || name.matches(SOUND))) {
                throw new IOException("Invalid book file.");
            }
            File file = new File(dir, name);
            if (Files.isSymbolicLink(file.toPath()) || !file.isFile()) throw new IOException("Missing book file.");
            return new FileInputStream(file);
        }
    }

    static Source source(File filesDir, String id) throws IOException { return new Saved(filesDir, id); }

    static List<StoryBook> list(File filesDir) {
        List<StoryBook> books = new ArrayList<>();
        File[] dirs;
        try {
            dirs = shelf(filesDir).listFiles(f -> f.getName().matches(ID));
        } catch (IOException e) {
            return books;
        }
        if (dirs == null) return books;
        java.util.Arrays.sort(dirs, Comparator.comparingLong(File::lastModified).reversed());
        for (File dir : dirs) {
            try {
                books.add(load(source(filesDir, dir.getName())));
            } catch (IOException ignored) {
                // One damaged book must not hide the rest of the shelf.
            }
        }
        return books;
    }

    /** The main app is the only writer. A process kill leaves an invisible staging folder for the next save. */
    String save(File filesDir, Source source) throws IOException {
        synchronized (StoryBook.class) {
            File root = shelf(filesDir);
            File stage = new File(root, ".saving");
            remove(stage);
            if (!stage.mkdirs()) throw new IOException("Couldn’t create book folder.");
            try {
                Files.write(new File(stage, MANIFEST).toPath(), manifest);
                Set<String> names = new LinkedHashSet<>();
                if (titleVoice != null) names.add(titleVoice);
                for (Page page : pages) {
                    names.add(page.image);
                    if (page.sound != null) names.add(page.sound);
                    if (page.voice != null) names.add(page.voice);
                }
                // Hash each distinct file separately so the boundaries between sound and picture matter.
                MessageDigest key = sha256();
                key.update(sha256().digest(manifest));
                int left = 128 * 1024 * 1024;
                for (String name : names) {
                    MessageDigest hash = sha256();
                    try (OutputStream out = new DigestOutputStream(new FileOutputStream(new File(stage, name)), hash)) {
                        left -= copy(source, name, out, Math.min(left, 32 * 1024 * 1024));
                    }
                    key.update(hash.digest());
                }
                String savedId = Base64.getUrlEncoder().withoutPadding().encodeToString(key.digest());
                File dest = folder(filesDir, savedId);
                if (!dest.isDirectory()) Files.move(stage.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE);
                return savedId;
            } finally {
                remove(stage);
            }
        }
    }

    /**
     * Where the recording of a page of a saved book goes, and of its title for 0. An imported book may use that name for
     * something else, so then it is the next free one: "voice1_2.wav".
     */
    static File voiceFile(File filesDir, String id, int n) throws IOException {
        StoryBook book = load(source(filesDir, id));
        Set<String> taken = new java.util.HashSet<>();
        for (int i = 0; i <= book.pages.size(); i++) {
            if (i != n && book.voice(i) != null) taken.add(book.voice(i));   // its own recording stays where it is
            if (i > 0 && book.pages.get(i - 1).sound != null) taken.add(book.pages.get(i - 1).sound);
        }
        String name = voiceName(n);
        for (int i = 2; taken.contains(name); i++) name = "voice" + n + "_" + i + ".wav";
        return new File(folder(filesDir, id), name);
    }

    /**
     * Writes the recordings that lie in the folder of a saved book into its book.json. The folder keeps its name, so the book
     * stays the same one on the shelf. A kill leaves the old book.json or the new one.
     */
    static synchronized void addVoices(File filesDir, String id) throws IOException {
        File dir = folder(filesDir, id), tmp = new File(dir, MANIFEST + ".tmp");
        StoryBook book = load(source(filesDir, id));
        try {
            JSONObject json = new JSONObject(new String(book.manifest, StandardCharsets.UTF_8));
            boolean changed = false;
            for (int n = 0; n <= book.pages.size(); n++) {
                if (book.voice(n) != null) continue;
                File file = voiceFile(filesDir, id, n);
                if (!file.isFile() || file.length() == 0) continue;
                if (n == 0) json.put("titleVoice", file.getName());
                else json.getJSONArray("pages").getJSONObject(n - 1).put("voice", file.getName());
                changed = true;
            }
            if (!changed) return;
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            Files.move(tmp.toPath(), new File(dir, MANIFEST).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (JSONException e) {
            throw new IOException("Couldn’t read this book.", e);
        } finally {
            tmp.delete();
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static synchronized void delete(File filesDir, String id) throws IOException { remove(folder(filesDir, id)); }

    private static void remove(File dir) throws IOException {
        if (!Files.isSymbolicLink(dir.toPath())) {
            File[] files = dir.listFiles();
            if (files != null) for (File file : files) Files.deleteIfExists(file.toPath());
        }
        Files.deleteIfExists(dir.toPath());
    }
}
