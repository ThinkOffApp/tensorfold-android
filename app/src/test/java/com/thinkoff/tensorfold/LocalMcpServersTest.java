package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;

public class LocalMcpServersTest {
    @Test public void adbFailureKeepsBothStreamsAndRedactsTheToken() throws Exception {
        String token = "ab".repeat(32);
        String stdout = "adb connect 127.0.0.1:PORT" + "x".repeat(500);
        String message = LocalMcpServers.adbFailure(new org.json.JSONObject().put("errmsg", "bridge")
                .put("stdout", stdout).put("stderr", "warning " + token), token);
        Assert.assertTrue(message.contains(stdout));
        Assert.assertTrue(message.contains("warning"));
        Assert.assertTrue(message.contains("bridge"));
        Assert.assertFalse(message.contains(token));
    }

    @Test public void installPinsUpstreamServers() {
        String script = LocalMcpServers.installScript();
        Assert.assertTrue(script.contains(LocalMcpServers.MCP_SOCKET_COMMIT));
        Assert.assertTrue(script.contains("termux-mcp==" + LocalMcpServers.TERMUX_MCP_VERSION));
        Assert.assertTrue(script.contains("@yhuangsh/adbmcp@" + LocalMcpServers.ADBMCP_VERSION));
        Assert.assertTrue(script.contains("https://github.com/cinit/mcp-socket.git"));
        Assert.assertTrue(script.contains("python-cryptography"));
        Assert.assertTrue(script.contains("mcp>=1.28.0,<2"));
        Assert.assertTrue(script.contains("android-tools"));
        Assert.assertTrue(script.contains("termux-api"));
        Assert.assertTrue(script.contains("command -v termux-download"));
        Assert.assertTrue(script.contains(LocalMcpServers.ADBMCP_JS));
        Assert.assertTrue(script.contains("node --check"));
        Assert.assertFalse(script.contains("--help"));
        Assert.assertFalse(script.contains("0.0.0.0"));
        String zword = LocalMcpServers.installZwordScript();
        Assert.assertTrue(zword.contains(LocalMcpServers.ZWORD_COMMIT));
        Assert.assertTrue(zword.contains("https://github.com/brianreborn/zword.git"));
        Assert.assertTrue(zword.contains("--bin zword-mcp"));
    }

    @Test public void startsBindLoopbackHttp() {
        String socket = LocalMcpServers.startSocketScript();
        Assert.assertTrue(socket.contains("--host 127.0.0.1 --port " + LocalMcpServers.SOCKET_PORT));
        Assert.assertTrue(socket.contains("--allow-private-network"));
        Assert.assertTrue(socket.contains("streamable-http"));
        String termux = LocalMcpServers.startTermuxScript();
        Assert.assertTrue(termux.contains("TERMUX_MCP_AUTH=on"));
        Assert.assertTrue(termux.contains("export TERMUX_NATIVE_MCP_HOST=127.0.0.1\n"));
        Assert.assertTrue(termux.contains("export TERMUX_NATIVE_MCP_PORT=" + LocalMcpServers.TERMUX_PORT + "\n"));
        Assert.assertTrue(termux.contains("wait_http " + LocalMcpServers.TERMUX_PORT + " "));
        Assert.assertTrue(termux.contains("termux-native-mcp"));
        String adb = LocalMcpServers.startAdbScript("ab".repeat(32));
        Assert.assertTrue(adb.contains("node \"" + LocalMcpServers.ADBMCP_JS + "\" --http --host 127.0.0.1 --port " + LocalMcpServers.ADB_PORT));
        Assert.assertTrue(adb.contains("ADBMCP_HTTP_TOKEN="));
        Assert.assertFalse(adb.contains("0.0.0.0"));
        String zword = LocalMcpServers.startZwordScript("cd".repeat(32));
        Assert.assertTrue(zword.contains("--listen 127.0.0.1:" + LocalMcpServers.ZWORD_PORT));
        Assert.assertTrue(zword.contains("--listen 127[.]0[.]0[.]1:8765"));
        Assert.assertTrue(zword.contains("--http-token-file"));
        Assert.assertTrue(zword.contains("Documents/LocalFrontier") || zword.contains("storage/documents/LocalFrontier"));
        Assert.assertFalse(zword.contains("0.0.0.0"));
    }

    @Test public void adbPairingConnectsAndStartsForTheSelectedDevice() {
        String pair = LocalMcpServers.adbPairScript("37123", "482619", "55555");
        Assert.assertTrue(pair.contains("adb pair '127.0.0.1:37123' '482619'"));
        Assert.assertTrue(pair.contains("adb connect '127.0.0.1:55555'"));
        Assert.assertTrue(pair.contains("$1==\"127.0.0.1:55555\" && $2==\"device\""));
        String start = LocalMcpServers.startAdbScript("ab".repeat(32), "127.0.0.1:55555");
        Assert.assertTrue(start.contains("serial='127.0.0.1:55555'"));
        Assert.assertTrue(start.contains("export ADBMCP_ALLOWED_DEVICES=\"$serial\""));
    }

    @Test public void adbPairingRejectsInvalidPortsAndCodes() {
        for (String[] input : new String[][]{
                {"0", "482619", "55555"}, {"65536", "482619", "55555"},
                {"37123", "48261;9", "55555"}, {"37123", "482619", "65536"}
        }) {
            try {
                LocalMcpServers.adbPairScript(input[0], input[1], input[2]);
                Assert.fail("expected invalid pairing details to be rejected");
            } catch (IllegalArgumentException expected) {
                // Pairing inputs are embedded only after strict numeric validation.
            }
        }
    }

    @Test public void developerSettingsOpensAdjacentToThePairingForm() {
        Assert.assertEquals(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT,
                LocalMcpServers.developerSettingsLaunchFlags());
    }

    @Test public void rejectsUnsafeAdbToken() {
        try {
            LocalMcpServers.startAdbScript("nope; rm -rf /");
            Assert.fail("expected rejection");
        } catch (IllegalArgumentException expected) {
            Assert.assertTrue(expected.getMessage().contains("token"));
        }
    }

    @Test public void parsesTermuxTokenLine() {
        Assert.assertEquals("abc12345token", LocalMcpServers.parseToken("token: abc12345token\n"));
    }

    @Test public void urlsStayOnLoopback() {
        Assert.assertEquals("http://127.0.0.1:8766/mcp", LocalMcpServers.SOCKET_URL);
        Assert.assertEquals("http://127.0.0.1:8767/mcp", LocalMcpServers.ADB_URL);
        Assert.assertEquals("http://127.0.0.1:8768/mcp", LocalMcpServers.TERMUX_URL);
        Assert.assertEquals("http://127.0.0.1:8769/mcp", LocalMcpServers.ZWORD_URL);
    }
}
