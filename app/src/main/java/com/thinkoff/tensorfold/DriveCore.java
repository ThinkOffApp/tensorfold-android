package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Google Drive, read-only: find the user's files and read Google Docs, Google Sheets and plain text files as text.
 * The parts that need no Android, tested in tests/DriveCoreTest.java; the same tool names, arguments, limits and
 * model-facing text as the iPhone's DriveCore.swift. The calls are DriveApi; the connection is GoogleDrive.java.
 *
 * Scope: drive.readonly. It is the narrowest one that lets the model find and read the user's own documents:
 * drive.file sees only files this app created or the user picked in a Google picker (there is none here), and
 * drive.metadata.readonly gives names but no contents. drive.readonly is a RESTRICTED scope, like gmail.readonly:
 * a public release needs Google's verification and the yearly security assessment (CASA).
 */
final class DriveCore {
    private DriveCore() {}

    static final String SCOPE = "https://www.googleapis.com/auth/drive.readonly";
    static final String TITLE = "Google Drive";
    static final String ICON = "📄";
    static final String API = "https://www.googleapis.com/drive/v3";
    static final int MAX_FILES = 5;
    static final int LONGEST_QUERY = 200;
    /** drive_read downloads at most this much (UTF-8 bytes; the download stops just after it). */
    static final int MAX_TEXT_BYTES = 200 * 1024;
    /**
     * Of that, the model reads at most this many characters (UTF-16 units, as on the iPhone): a phone model's
     * context is a few thousand tokens, so a whole 200 KB text would not fit in it.
     */
    static final int MAX_MODEL_CHARS = 6000;

    static final String DOC = "application/vnd.google-apps.document";
    static final String SHEET = "application/vnd.google-apps.spreadsheet";
    static final String FOLDER = "application/vnd.google-apps.folder";

    /** The tool lines the model reads while Google Drive is connected (as DriveCore.toolLines on the iPhone). */
    static final String TOOL_LINES = "\ndrive_search: q (words to find in the user's Google Drive files; empty for the newest; read-only)\n"
            + "drive_read: id (read one file's text by its id from drive_search; read-only)";

    static boolean handles(String tool) {
        return "drive_search".equals(tool) || "drive_read".equals(tool);
    }

    /** drive_search's words, trimmed, at most LONGEST_QUERY. "" lists the newest files. */
    static String query(String raw) {
        String t = raw == null ? "" : raw.trim();
        return t.length() > LONGEST_QUERY ? t.substring(0, LONGEST_QUERY) : t;
    }

    /** A file id from drive_search: letters, digits, '_' and '-', at most 128. Null if none. */
    static String fileId(String raw) {
        if (raw == null) return null;
        String t = raw.replaceAll("[^A-Za-z0-9_-]", "");
        if (t.isEmpty()) return null;
        return t.length() > 128 ? t.substring(0, 128) : t;
    }

    /**
     * Drive's own query for files.list: the words as full text (names and contents), never folders or the bin.
     * The words are quoted for Drive, so they cannot change the query.
     */
    static String listQuery(String words) {
        String base = "trashed = false and mimeType != '" + FOLDER + "'";
        if (words.isEmpty()) return base;
        return "fullText contains '" + words.replace("\\", "\\\\").replace("'", "\\'") + "' and " + base;
    }

    /** Drive refuses a sort with full-text words (they come by relevance): the newest first only without them. */
    static String orderBy(String words) {
        return words.isEmpty() ? "modifiedTime desc" : null;
    }

    static final class File {
        final String id, name, mimeType, modified;

        File(String id, String name, String mimeType, String modified) {
            this.id = id;
            this.name = name;
            this.mimeType = mimeType;
            this.modified = modified;
        }
    }

    /** A file from Drive's fields, or null without an id. modifiedTime becomes its date. */
    static File file(String id, String name, String mimeType, String modifiedTime) {
        if (id == null || id.isEmpty()) return null;
        String n = GmailCore.compact(name, 120);
        String m = modifiedTime == null ? "" : modifiedTime.length() > 10 ? modifiedTime.substring(0, 10) : modifiedTime;
        return new File(id, n.isEmpty() ? "(no name)" : n, mimeType == null ? "" : mimeType, m);
    }

    /** How drive_read gets the text: Google's export as this type, "" for a plain download, null if it can't. */
    static String exportAs(String mimeType) {
        if (DOC.equals(mimeType)) return "text/plain";
        if (SHEET.equals(mimeType)) return "text/csv";
        return mimeType != null && mimeType.startsWith("text/") ? "" : null;
    }

    /** The type in words. */
    static String typeName(String mime) {
        String m = mime == null ? "" : mime;
        switch (m) {
            case DOC: return "Google Doc";
            case SHEET: return "Google Sheet";
            case "application/vnd.google-apps.presentation": return "Google Slides";
            case "application/vnd.google-apps.form": return "Google Form";
            case "application/vnd.google-apps.drawing": return "Google Drawing";
            case "application/vnd.google-apps.shortcut": return "shortcut";
            case FOLDER: return "folder";
            case "application/pdf": return "PDF";
            case "text/plain": return "text file";
            case "text/csv": return "CSV file";
            case "text/markdown": case "text/x-markdown": return "Markdown file";
            case "application/vnd.openxmlformats-officedocument.wordprocessingml.document": case "application/msword": return "Word document";
            case "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": case "application/vnd.ms-excel": return "Excel file";
            case "application/vnd.openxmlformats-officedocument.presentationml.presentation": return "PowerPoint file";
            default:
                if (m.startsWith("image/")) return "image";
                if (m.startsWith("video/")) return "video";
                if (m.startsWith("audio/")) return "audio";
                if (m.startsWith("text/")) return "text file";
                return m.isEmpty() ? "file" : GmailCore.compact(m, 60);
        }
    }

    static final class Text {
        final String text;
        /** There was more than MAX_TEXT_BYTES. */
        final boolean cut;

        Text(String text, boolean cut) {
            this.text = text;
            this.cut = cut;
        }
    }

    /**
     * The text of the first n bytes of a download, at most limit bytes of it, never cut inside a character: the byte
     * order mark dropped (Docs exports start with one), line ends as "\n", then at most MAX_MODEL_CHARS characters.
     */
    static Text capText(byte[] bytes, int n, int limit) {
        int end = n;
        boolean cut = n > limit;
        if (cut) {
            end = limit;
            // bytes[end] is the first byte left out: back up while it is the middle of a character.
            while (end > 0 && (bytes[end] & 0xC0) == 0x80) end--;
        }
        String t = new String(bytes, 0, end, StandardCharsets.UTF_8);
        if (t.startsWith("\uFEFF")) t = t.substring(1);
        t = t.replace("\r\n", "\n").replace('\r', '\n');
        int a = 0, b = t.length();
        while (a < b && " \t\n".indexOf(t.charAt(a)) >= 0) a++;
        while (b > a && " \t\n".indexOf(t.charAt(b - 1)) >= 0) b--;
        t = t.substring(a, b);
        if (t.length() <= MAX_MODEL_CHARS) return new Text(t, cut);
        int keep = MAX_MODEL_CHARS;
        // Never half of a surrogate pair (an emoji).
        if (Character.isHighSurrogate(t.charAt(keep - 1))) keep--;
        String first = t.substring(0, keep);
        int e = first.length();
        while (e > 0 && " \t\n".indexOf(first.charAt(e - 1)) >= 0) e--;
        a = 0;
        while (a < e && " \t\n".indexOf(first.charAt(a)) >= 0) a++;
        return new Text(first.substring(a, e), true);
    }

    static String formatSearch(String query, List<File> files) {
        if (files.isEmpty()) return query.isEmpty() ? "No Google Drive files found." : "No Google Drive files matched \"" + query + "\".";
        String count = files.size() + (files.size() == 1 ? " file" : " files");
        StringBuilder b = new StringBuilder(query.isEmpty() ? "Newest Google Drive files (" + count + "):"
                : "Google Drive search \"" + query + "\" (" + count + "):");
        int i = 1;
        for (File f : files) {
            b.append('\n').append(i++).append(". [id=").append(f.id).append("] Name: ").append(f.name)
                    .append(" | Type: ").append(typeName(f.mimeType)).append(" | Modified: ").append(f.modified);
        }
        return b.append("\nCall drive_read with an id to read a file's text.").toString();
    }

    static String formatRead(File f, Text t) {
        String type = SHEET.equals(f.mimeType) ? "Google Sheet (first sheet, as CSV)" : typeName(f.mimeType);
        return "Drive file [id=" + f.id + "]\nName: " + f.name + "\nType: " + type + "\nModified: " + f.modified + "\n\n"
                + (t.text.isEmpty() ? "(the file is empty)" : t.text)
                + (t.cut ? "\n(first part of a longer file)" : "");
    }

    /** drive_read on a file that is not a Doc, a Sheet or plain text. */
    static String cannotRead(File f) {
        return "Not done: \"" + f.name + "\" is a " + typeName(f.mimeType) + ", which can't be read as text "
                + "(drive_read reads Google Docs, Google Sheets and plain text files). Tell the user.";
    }

    static String shownSearch(int count, String query) {
        return ICON + " Drive: " + count + (count == 1 ? " file" : " files")
                + (query.isEmpty() ? "" : " for \"" + GmailCore.compact(query, 60) + "\"");
    }

    static String shownRead(String name, boolean readable) {
        return (readable ? ICON + " Read file: " : ICON + " Can't read as text: ") + GmailCore.compact(name, 80);
    }
}
