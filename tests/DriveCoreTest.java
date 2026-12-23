package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

/** DriveCore: the same cases and texts as the iPhone's DriveCoreTests. */
public class DriveCoreTest {
    static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) {
        check(DriveCore.SCOPE.equals("https://www.googleapis.com/auth/drive.readonly"), "drive read-only scope");
        check(DriveCore.handles("drive_search") && DriveCore.handles("drive_read") && !DriveCore.handles("calendar_read"), "handles");
        check(DriveCore.query("  budget 2027 ").equals("budget 2027") && DriveCore.query(null).isEmpty(), "query trimmed");
        check(DriveCore.query("x".repeat(300)).length() == 200, "query cut to 200");
        check("1AbC-d_E".equals(DriveCore.fileId(" 1AbC-d_E ")) && "1AbCx1".equals(DriveCore.fileId("1Ab/../C?x=1")) && DriveCore.fileId(" / ") == null, "ids");

        String base = "trashed = false and mimeType != 'application/vnd.google-apps.folder'";
        check(DriveCore.listQuery("").equals(base), "newest files query");
        check(DriveCore.listQuery("Ann's plan").equals("fullText contains 'Ann\\'s plan' and " + base), "quote escaped");
        check(DriveCore.listQuery("a\\' or name contains '").equals("fullText contains 'a\\\\\\' or name contains \\'' and " + base), "cannot break out");
        check("modifiedTime desc".equals(DriveCore.orderBy("")) && DriveCore.orderBy("x") == null, "sort only without words");

        check("text/plain".equals(DriveCore.exportAs("application/vnd.google-apps.document")), "doc as text");
        check("text/csv".equals(DriveCore.exportAs("application/vnd.google-apps.spreadsheet")), "sheet as csv");
        check("".equals(DriveCore.exportAs("text/plain")) && "".equals(DriveCore.exportAs("text/markdown")), "text downloaded");
        check(DriveCore.exportAs("application/pdf") == null && DriveCore.exportAs("application/vnd.google-apps.presentation") == null, "others not");
        check(DriveCore.typeName("application/vnd.google-apps.spreadsheet").equals("Google Sheet") && DriveCore.typeName("image/png").equals("image"), "types");

        byte[] small = "﻿Hello\r\nworld\r\n".getBytes(StandardCharsets.UTF_8);
        DriveCore.Text s = DriveCore.capText(small, small.length, DriveCore.MAX_TEXT_BYTES);
        check(s.text.equals("Hello\nworld") && !s.cut, "bom and line ends");
        check(DriveCore.MAX_MODEL_CHARS == 6000, "the model reads 6,000 characters");
        byte[] six = "a".repeat(6001).getBytes(StandardCharsets.UTF_8);
        DriveCore.Text exact = DriveCore.capText(six, 6000, DriveCore.MAX_TEXT_BYTES);
        check(!exact.cut && exact.text.length() == 6000, "6,000 exactly is whole");
        DriveCore.Text longer = DriveCore.capText(six, six.length, DriveCore.MAX_TEXT_BYTES);
        check(longer.cut && longer.text.length() == 6000, "6,001 is cut to 6,000");
        byte[] big = "a".repeat(DriveCore.MAX_TEXT_BYTES + 1).getBytes(StandardCharsets.UTF_8);
        DriveCore.Text over = DriveCore.capText(big, big.length, DriveCore.MAX_TEXT_BYTES);
        check(over.cut && over.text.length() == 6000, "a download stopped at 200 KB is cut, 6,000 characters");
        byte[] emoji = ("a".repeat(5999) + "\uD83D\uDE00b").getBytes(StandardCharsets.UTF_8);
        DriveCore.Text em = DriveCore.capText(emoji, emoji.length, DriveCore.MAX_TEXT_BYTES);
        check(em.cut && em.text.equals("a".repeat(5999)), "never half an emoji");
        byte[] umlauts = "ä".repeat(10).getBytes(StandardCharsets.UTF_8);
        DriveCore.Text u = DriveCore.capText(umlauts, umlauts.length, 5);
        check(u.text.equals("ää") && u.cut, "never inside a character: " + u.text);
        check(DriveCore.MAX_TEXT_BYTES == 204_800, "200 KB");

        DriveCore.File f1 = DriveCore.file("1abc", "Budget 2027", "application/vnd.google-apps.spreadsheet", "2026-12-01T09:12:33.000Z");
        DriveCore.File f2 = DriveCore.file("2def", "Trip notes.txt", "text/plain", "2026-11-30T20:00:00.000Z");
        check(DriveCore.file("", "x", "text/plain", "") == null, "no id, left out");
        String search = DriveCore.formatSearch("budget", Arrays.asList(f1, f2));
        check(search.equals("Google Drive search \"budget\" (2 files):\n"
                + "1. [id=1abc] Name: Budget 2027 | Type: Google Sheet | Modified: 2026-12-01\n"
                + "2. [id=2def] Name: Trip notes.txt | Type: text file | Modified: 2026-11-30\n"
                + "Call drive_read with an id to read a file's text."), "search text as iPhone: " + search);
        check(DriveCore.formatSearch("", Arrays.asList(f1, f2)).startsWith("Newest Google Drive files (2 files):"), "newest");
        check(DriveCore.formatSearch("x", Collections.emptyList()).equals("No Google Drive files matched \"x\".")
                && DriveCore.formatSearch("", Collections.emptyList()).equals("No Google Drive files found."), "none");
        check(DriveCore.formatRead(f1, new DriveCore.Text("a,b\n1,2", false))
                .equals("Drive file [id=1abc]\nName: Budget 2027\nType: Google Sheet (first sheet, as CSV)\nModified: 2026-12-01\n\na,b\n1,2"), "read text as iPhone");
        check(DriveCore.formatRead(f2, new DriveCore.Text("", true))
                .endsWith("(the file is empty)\n(first part of a longer file)"), "empty and cut");
        DriveCore.File pdf = DriveCore.file("3", "Scan", "application/pdf", "2026-01-01");
        check(DriveCore.cannotRead(pdf).equals("Not done: \"Scan\" is a PDF, which can't be read as text "
                + "(drive_read reads Google Docs, Google Sheets and plain text files). Tell the user."), "can't be read as text");
        check(DriveCore.shownSearch(1, "").equals("📄 Drive: 1 file") && DriveCore.shownRead("Scan", false).equals("📄 Can't read as text: Scan"), "shown");
        check(DriveCore.TOOL_LINES.startsWith("\ndrive_search: q") && DriveCore.TOOL_LINES.contains("\ndrive_read: id"), "tool lines");
        check(GoogleText.names(java.util.Arrays.asList("Gmail", "Google Calendar", "Google Drive")).equals("Gmail, Google Calendar and Google Drive"), "names of three");
        check(GoogleText.names(java.util.Arrays.asList("Gmail", "Google Drive")).equals("Gmail and Google Drive"), "names of two");
        check(GoogleText.names(java.util.Collections.singletonList("Google Calendar")).equals("Google Calendar"), "name of one");
        check(GoogleText.granted(java.util.Arrays.asList("a", "b", "c"), java.util.Arrays.asList("c", "a", "x")).equals(java.util.Arrays.asList("a", "c")), "granted keeps asked order");
        check(GoogleText.granted(java.util.Arrays.asList("a", "b"), null).equals(java.util.Arrays.asList("a", "b")), "granted without a list");
        check(GoogleText.granted(java.util.Arrays.asList("a", "b"), java.util.Collections.singletonList("x")).isEmpty(), "granted none");
        System.out.println("DriveCoreTest: " + n + " checks passed");
    }
}
