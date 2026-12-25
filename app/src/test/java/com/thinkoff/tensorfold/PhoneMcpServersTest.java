package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;

public class PhoneMcpServersTest {
    @Test public void installPinsUpstreamServers() {
        String script = PhoneMcpServers.installScript();
        Assert.assertTrue(script.contains(PhoneMcpServers.MCP_SOCKET_COMMIT));
        Assert.assertTrue(script.contains("termux-mcp==" + PhoneMcpServers.TERMUX_MCP_VERSION));
        Assert.assertTrue(script.contains("@yhuangsh/adbmcp@" + PhoneMcpServers.ADBMCP_VERSION));
        Assert.assertTrue(script.contains("https://github.com/cinit/mcp-socket.git"));
        Assert.assertTrue(script.contains("python-cryptography"));
        Assert.assertTrue(script.contains("mcp>=1.28.0,<2"));
        Assert.assertTrue(script.contains("android-tools"));
        Assert.assertTrue(script.contains(PhoneMcpServers.ADBMCP_JS));
        Assert.assertTrue(script.contains("node --check"));
        Assert.assertFalse(script.contains("--help"));
        Assert.assertFalse(script.contains("0.0.0.0"));
        String zword = PhoneMcpServers.installZwordScript();
        Assert.assertTrue(zword.contains(PhoneMcpServers.ZWORD_COMMIT));
        Assert.assertTrue(zword.contains("https://github.com/brianreborn/zword.git"));
        Assert.assertTrue(zword.contains("--bin zword-mcp"));
    }

    @Test public void startsBindLoopbackHttp() {
        String socket = PhoneMcpServers.startSocketScript();
        Assert.assertTrue(socket.contains("--host 127.0.0.1 --port 8000"));
        Assert.assertTrue(socket.contains("--allow-private-network"));
        Assert.assertTrue(socket.contains("streamable-http"));
        String termux = PhoneMcpServers.startTermuxScript();
        Assert.assertTrue(termux.contains("TERMUX_MCP_AUTH=on"));
        Assert.assertTrue(termux.contains("termux-native-mcp"));
        String adb = PhoneMcpServers.startAdbScript("ab".repeat(32));
        Assert.assertTrue(adb.contains("node \"" + PhoneMcpServers.ADBMCP_JS + "\" --http --host 127.0.0.1 --port 3331"));
        Assert.assertTrue(adb.contains("ADBMCP_HTTP_TOKEN="));
        Assert.assertFalse(adb.contains("0.0.0.0"));
        String zword = PhoneMcpServers.startZwordScript("cd".repeat(32));
        Assert.assertTrue(zword.contains("--listen 127.0.0.1:8765"));
        Assert.assertTrue(zword.contains("--http-token-file"));
        Assert.assertTrue(zword.contains("Documents/LocalFrontier") || zword.contains("storage/documents/LocalFrontier"));
        Assert.assertFalse(zword.contains("0.0.0.0"));
    }

    @Test public void rejectsUnsafeAdbToken() {
        try {
            PhoneMcpServers.startAdbScript("nope; rm -rf /");
            Assert.fail("expected rejection");
        } catch (IllegalArgumentException expected) {
            Assert.assertTrue(expected.getMessage().contains("token"));
        }
    }

    @Test public void parsesTermuxTokenLine() {
        Assert.assertEquals("abc12345token", PhoneMcpServers.parseToken("token: abc12345token\n"));
    }

    @Test public void urlsStayOnLoopback() {
        Assert.assertEquals("http://127.0.0.1:8000/mcp", PhoneMcpServers.SOCKET_URL);
        Assert.assertEquals("http://127.0.0.1:3331/mcp", PhoneMcpServers.ADB_URL);
        Assert.assertEquals("http://127.0.0.1:8081/mcp", PhoneMcpServers.TERMUX_URL);
        Assert.assertEquals("http://127.0.0.1:8765/mcp", PhoneMcpServers.ZWORD_URL);
    }
}
