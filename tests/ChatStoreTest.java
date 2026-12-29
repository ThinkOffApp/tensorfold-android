package com.thinkoff.tensorfold;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;

/** Chats are kept one file each, listed newest first, reopened and deleted; the old single chat moves in once. */
public final class ChatStoreTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }
    private static JSONArray bubbles(String q) throws Exception {
        return new JSONArray().put(new JSONObject().put("role", "user").put("text", q))
                .put(new JSONObject().put("role", "assistant").put("text", "ok"));
    }
    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("tf-chatstore").toFile();
        // An old install: one chat in chat.json.
        JSONObject legacy = new JSONObject().put("version", 1).put("history", new JSONArray())
                .put("bubbles", bubbles("What did I plant in May?")).put("canvas", false);
        Files.write(new File(dir, "chat.json").toPath(), legacy.toString().getBytes(StandardCharsets.UTF_8));
        JSONObject cur = ChatStore.loadCurrent(dir);
        check(cur != null && cur.getJSONArray("bubbles").length() == 2, "legacy chat not restored");
        check(!new File(dir, "chat.json").exists(), "legacy file left behind");
        String legacyId = ChatStore.current(dir);
        check(legacyId != null, "legacy chat not current");

        ChatStore.setCurrent(dir, null);   // New chat
        Thread.sleep(5);
        String id2 = ChatStore.newId();
        ChatStore.save(dir, id2, new JSONArray(), bubbles("Second chat question"), false, null,
                new JSONArray(), 0, 0, "", "");
        check(id2.equals(ChatStore.current(dir)), "new chat not current");
        java.util.List<ChatStore.Summary> list = ChatStore.list(dir);
        check(list.size() == 2, "list size " + list.size());
        check(list.get(0).id.equals(id2), "newest first");
        check(list.get(1).title.equals("What did I plant in May?"), "title " + list.get(1).title);
        check(ChatStore.load(dir, legacyId) != null, "old chat not reopenable");
        check(ChatStore.load(dir, "../x") == null, "bad id accepted");

        // Canvas opened for a drawing is not Canvas turned on by the user: "What do cats eat?" gets words after a restart.
        JSONArray drew = bubbles("draw a cat");
        drew.getJSONObject(1).put("page", true).put("sketch", "a cat");
        ChatStore.save(dir, id2, new JSONArray(), drew, true, true, "<svg/>");
        check(ChatStore.drawingOnly(ChatStore.load(dir, id2), "RULES"), "a drawing's Canvas, saved");
        ChatStore.save(dir, id2, new JSONArray(), drew, true, false, "<svg/>");
        check(!ChatStore.drawingOnly(ChatStore.load(dir, id2), "RULES"), "the user's Canvas with a drawing, saved");
        ChatStore.save(dir, id2, new JSONArray(), drew, false, true, null);
        check(!ChatStore.drawingOnly(ChatStore.load(dir, id2), "RULES"), "Canvas closed");
        // Chats from before that was saved.
        JSONObject old = new JSONObject().put("canvas", true).put("history", new JSONArray()).put("bubbles", drew);
        check(ChatStore.drawingOnly(old, "RULES"), "old chat with a drawing");
        check(!ChatStore.drawingOnly(new JSONObject(old.toString()).put("bubbles", bubbles("hello")), "RULES"), "old chat, no drawing");
        check(!ChatStore.drawingOnly(new JSONObject(old.toString()).put("history",
                new JSONArray().put(new JSONObject().put("role", "system").put("content", "RULES and more"))), "RULES"), "began with Canvas on");
        JSONObject paged = new JSONObject(old.toString());
        paged.getJSONArray("bubbles").put(new JSONObject().put("role", "assistant").put("text", "x").put("page", true));
        check(!ChatStore.drawingOnly(paged, "RULES"), "old chat with a page and a drawing");

        ChatStore.delete(dir, id2);
        check(ChatStore.current(dir) == null, "deleted chat still current");
        check(ChatStore.list(dir).size() == 1, "delete");
        System.out.println("ChatStoreTest ok");
    }
}
