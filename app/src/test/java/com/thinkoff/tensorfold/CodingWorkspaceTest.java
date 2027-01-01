package com.thinkoff.tensorfold;

import java.io.File;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class CodingWorkspaceTest {
    private static CodingWorkspace open() throws Exception {
        return CodingWorkspace.restore(new JSONObject().put("provider", "newtermux")
                .put("workspace_root", "/project").put("identity", "1:2").put("cwd", "/project"));
    }

    @Test public void toolDecisionsExpireAndCanBeRevokedIndependently() throws Exception {
        CodingWorkspace ws = open();
        ws.remember(CodingWorkspace.SHELL, true);
        ws.remember("get_info", false);
        assertEquals(Boolean.TRUE, ws.decision(CodingWorkspace.SHELL));
        assertEquals(Boolean.FALSE, ws.decision("get_info"));
        assertNull(ws.decision("read_file"));
        assertEquals(0, CodingWorkspace.restore(ws.location()).permissions().length);
        ws.revoke(0);
        assertNull(ws.decision(CodingWorkspace.SHELL));
        assertEquals(Boolean.FALSE, ws.decision("get_info"));
    }

    @Test public void isolationAndContextThroughDirectoryChanges() throws Exception {
        CodingWorkspace ws = open();
        JSONArray history = new JSONArray().put(new JSONObject().put("role", "system").put("content", "Help."))
                .put(new JSONObject().put("role", "user").put("content", "Fix it."));
        JSONObject moved = new JSONObject().put("ok", true).put("cwd", "/project/lib");
        ws.accept("exec_shell_command", moved);
        assertEquals("/project", ws.cwd());
        ws.accept("set_working_directory", moved);
        ws.accept("set_working_directory", new JSONObject().put("ok", false).put("cwd", "/project"));
        assertEquals("/project/lib", ws.cwd());
        JSONArray request = ws.forRequest(history, "");
        assertTrue(request.getJSONObject(0).getString("content").contains("/project/lib"));
        assertEquals("Help.", history.getJSONObject(0).getString("content"));
        assertEquals("/project", open().cwd());
        assertNull(CodingWorkspace.restore(ws.location().put("cwd", "/project2")));
        assertNull(CodingWorkspace.restore(ws.location().put("cwd", "/project/../other")));
        JSONObject dir = new JSONObject().put("directory", "/project/lib").put("identity", "1:3");
        ws.grant("edit_file", dir, "src/**/*.kt");
        assertEquals(1, ws.rules("edit_file").length());
        assertEquals(0, ws.rules("write_file").length());
        assertThrows(IllegalArgumentException.class, () -> ws.grant("exec_shell_command", dir, "**"));
        assertThrows(IllegalArgumentException.class, () -> ws.grant("read_file", dir, "../*"));
        File store = Files.createTempDirectory("chat-store").toFile();
        ChatStore.save(store, "12345", history, history, false, null, request, 8192, 2048, "model", "id", ws);
        JSONObject saved = ChatStore.load(store, "12345");
        CodingWorkspace restored = CodingWorkspace.restore(saved.getJSONObject("workspace"));
        assertEquals(ws.cwd(), restored.cwd());
        assertEquals(0, restored.permissions().length);
        String id = ChatStore.importChat(store, saved, null, "id", "rev", 0);
        assertFalse(ChatStore.load(store, id).has("workspace"));
    }

    @Test public void qualifiedDiscoveryAndSchemaReplayAreChatLocal() throws Exception {
        JSONArray catalog = new JSONArray(new String(Files.readAllBytes(
                new File("src/main/assets/coding/tools.json").toPath()), java.nio.charset.StandardCharsets.UTF_8));
        McpSettings.Selected base = McpSettingsTest.suite(McpConfig.BUILTIN_SPEC,
                "list_servers", "list_tools", "search_tools", "app_build_info");
        McpSettings.Selected coder = CodingTools.attach(null, base, catalog);
        JSONArray initial = McpSettings.planLabTools(coder, 16000, new JSONArray()).labTools;
        assertEquals(3, initial.length());
        assertFalse(initial.toString().contains("edit_file"));
        assertTrue(CodingTools.registry(coder).contains("## Demand-loaded tool registry"));
        assertEquals("", CodingTools.names(base));
        String names = CodingTools.names(coder);
        for (int i=0; i<catalog.length(); i++)
            assertTrue(names.contains(catalog.getJSONObject(i).getString("name")));
        assertFalse(names.contains("old_text"));
        assertEquals("localfrontier__list_servers", initial.getJSONObject(0).getJSONObject("function").getString("name"));
        assertNull(McpSettings.resolveBinding(base, "write_file"));
        assertTrue(McpSettings.resolveBinding(coder, "edit_file").coding);
        assertEquals(16, catalog.length());
        String response = CodingTools.discover(coder, "search_tools", "{\"name\":\"apply_patch\"}");
        JSONArray chain = new JSONArray().put(new JSONObject().put("role", "user").put("content", "repair"));
        McpToolChain.appendResult(chain, "localfrontier__search_tools",
                new JSONObject().put("name", "apply_patch"), "", response);
        assertEquals(initial.toString(), McpSettings.planLabTools(coder, 16000, chain, true).labTools.toString());
        assertEquals(4, McpSettings.planLabTools(coder, 16000, chain).labTools.length());
        McpSettings.Binding external = McpSettingsTest.suite("https://example.invalid", "edit_file").bindings.get(0);
        external.callName = "other__edit_file";
        coder.bindings.add(external);
        assertEquals(names, CodingTools.names(coder));
        assertTrue(names.contains("`localfrontier__`"));
        assertFalse(names.contains("localfrontier__edit_file"));
        assertFalse(CodingTools.registry(coder).contains("|localfrontier__"));
        assertNull(McpSettings.resolveBinding(coder, "edit_file"));
        assertTrue(McpSettings.resolveBinding(coder, "localfrontier__edit_file").coding);
        assertFalse(McpSettings.resolveBinding(coder, "other__edit_file").coding);
    }
}
