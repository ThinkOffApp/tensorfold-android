package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;

public final class DocumentStoreTest {
    private static int n;
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        n++;
    }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("doc-test").toFile();
        DocumentStore c = DocumentStore.create(root, "Travel 🗺", Arrays.asList("1.txt", "a.md"),
                Arrays.asList("Lake \"Blue\"\n🦆", "## A 2nd file"));
        try {
            check(DocumentStore.list(root).size() == 1, "listed");
            DocumentStore saved = DocumentStore.open(root, c.folder.getName());
            check(saved != null && saved.count == 2 && saved.name.equals(c.name), "metadata");
            check(DocumentStore.open(root, "../other") == null, "traversal rejected");
            byte[] prefix = saved.messages(null, null);
            String p = new String(prefix, StandardCharsets.UTF_8);
            check(p.indexOf("1.txt") < p.indexOf("a.md") && p.contains("🦆"), "ordered UTF-8");
            check(Arrays.equals(prefix, c.messages(null, null)), "stable across reopen");
            JSONArray previous = new JSONArray()
                    .put(new JSONObject().put("role", "user").put("content", "What did I pack?"))
                    .put(new JSONObject().put("role", "assistant").put("content", "Unclear."));
            for (String question : new String[]{"  What is the lake called?", "\n 123?", "\tÄiti kysyi… "}) {
                byte[] full = c.messages(previous, question);
                check(Arrays.equals(Arrays.copyOf(full, prefix.length - 1), Arrays.copyOf(prefix, prefix.length - 1)), "same bytes");
                JSONArray sent = new JSONArray(new String(full, StandardCharsets.UTF_8));
                check(sent.length() == 4 && sent.getJSONObject(3).getString("content").equals(question.trim()), "trimmed, appended question");
                check(sent.getJSONObject(0).toString().equals(new JSONArray(p).getJSONObject(0).toString()), "exact system message");
            }
            check(!c.ready(), "new collection unread");
            Files.write(c.pending().toPath(), new byte[]{1, 2, 3});
            c.publish(c.state("manifest", true));
            check(saved.ready() && c.state("manifest", true).length() == 3 && !c.pending().exists(), "publish state");
            Files.write(c.pending().toPath(), new byte[0]);
            try {
                c.publish(c.state("manifest", true));
                throw new AssertionError("published empty state");
            } catch (IOException expected) {
                check(c.state("manifest", true).length() == 3, "prior reading survives");
            }
            check(!c.state("different weights", true).exists(), "manifest changed");
            check(!c.state("manifest", false).exists(), "mode changed");
            check(DocumentStore.problem(DocumentStore.MAX_PREFIX, true) == null, "exact prefix fits");
            check(DocumentStore.problem(DocumentStore.MAX_PREFIX + 1, true).contains("16K"), "over limit");
            check(DocumentStore.problem(15616, false) == null && DocumentStore.problem(15617, false) != null, "reserve 768 for answer");
            check(DocumentStore.problem(-1, false) != null, "count failed");
            check(DocumentStore.progress(100, 400, 5000).contains("15 s"), "ETA");
            check(DocumentStore.progress(0, 100, 0).contains("Loading"), "startup without fake percentage");
            check(DocumentStore.progress(100, 100, 5000).contains("Saving"), "finished tokens");
            try {
                DocumentStore.create(root, "empty", Collections.singletonList("scan.pdf"), Collections.singletonList(" "));
                throw new AssertionError("accepted empty PDF");
            } catch (IOException expected) {
                check(DocumentStore.list(root).size() == 1, "no partial collection");
            }
        } finally {
            c.delete();
            check(DocumentStore.list(root).isEmpty(), "delete text and saved state");
            new File(root, "collections").delete();
            root.delete();
        }
        System.out.println("DocumentStoreTest: " + n + " checks passed");
    }
}
