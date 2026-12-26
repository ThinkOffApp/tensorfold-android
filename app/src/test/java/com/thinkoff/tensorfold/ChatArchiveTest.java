package com.thinkoff.tensorfold;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public final class ChatArchiveTest {
    private static JSONObject chat() throws Exception {
        JSONArray history = new JSONArray().put(new JSONObject().put("role", "user").put("content", "hello"));
        JSONArray bubbles = new JSONArray().put(new JSONObject().put("role", "user").put("text", "hello"));
        return new JSONObject().put("id", "123").put("history", history).put("bubbles", bubbles);
    }

    @Test public void roundTripsTranscriptAndOptionalKv() throws Exception {
        File dir = Files.createTempDirectory("tf-chat-archive").toFile();
        File kv = new File(dir, "source.kv");
        byte[] expected = new byte[]{0, 1, 2, 3, 10, -1};
        Files.write(kv.toPath(), expected);
        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        ChatArchive.write(archive, chat(), "qwen4-test", "revision-1", kv);

        ChatArchive.Imported imported = ChatArchive.read(new ByteArrayInputStream(archive.toByteArray()), dir);
        assertEquals("qwen4-test", imported.modelId);
        assertEquals("revision-1", imported.modelRevision);
        assertEquals(EngineBridge.KV_FORMAT_VERSION, imported.kvFormat);
        assertEquals("hello", imported.chat.getJSONArray("history").getJSONObject(0).getString("content"));
        assertTrue(imported.kv.isFile());
        assertArrayEquals(expected, Files.readAllBytes(imported.kv.toPath()));
        imported.kv.delete();
    }

    @Test public void transcriptArchiveWithoutKvIsValid() throws Exception {
        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        ChatArchive.write(archive, chat(), "", "", null);
        File dir = Files.createTempDirectory("tf-chat-archive").toFile();
        ChatArchive.Imported imported = ChatArchive.read(new ByteArrayInputStream(archive.toByteArray()), dir);
        assertEquals("hello", imported.chat.getJSONArray("bubbles").getJSONObject(0).getString("text"));
        assertTrue(imported.kv == null);
        assertEquals(0, dir.list().length);
    }

    @Test public void malformedManifestDeletesExtractedKv() throws Exception {
        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(archive)) {
            zip.putNextEntry(new ZipEntry("active-kv.bin"));
            zip.write(new byte[]{1, 2, 3});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("manifest.json"));
            zip.write("not-json".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        File dir = Files.createTempDirectory("tf-chat-archive").toFile();
        try {
            ChatArchive.read(new ByteArrayInputStream(archive.toByteArray()), dir);
            fail("malformed manifest accepted");
        } catch (org.json.JSONException expected) {
            assertEquals("temporary KV leaked", 0, dir.list().length);
        }
    }
}
