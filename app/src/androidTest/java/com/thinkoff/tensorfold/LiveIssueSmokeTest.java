package com.thinkoff.tensorfold;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Live S26+ checks for open GitHub issues (#22, #24, #25). Opt in with {@code -e live true}.
 * Approval cards auto-tap {@code Allow once} after {@code -e approvalMs} (default {@code 3000},
 * well past {@link ToolApproval#MIN_VISIBLE_MS}) so the dialog is briefly visible without
 * tripping the accidental-tap confirm. Set higher to watch longer; {@code 0} still waits out
 * the cooldown before tapping.
 */
@RunWith(AndroidJUnit4.class)
public final class LiveIssueSmokeTest {
    private static final String APP = "com.thinkoff.tensorfold.lab";
    private static final String ACTIVITY = "com.thinkoff.tensorfold.ChatActivity";
    private static final String EXTRA_DO_SUBMIT = "com.thinkoff.tensorfold.extra.DO_SUBMIT";

    private Instrumentation instrumentation;
    private UiDevice device;
    private Bundle args;

    @Before public void launchChat() throws Exception {
        args = InstrumentationRegistry.getArguments();
        assumeTrue("Pass -e live true", "true".equals(args.getString("live")));
        instrumentation = InstrumentationRegistry.getInstrumentation();
        device = UiDevice.getInstance(instrumentation);
        device.executeShellCommand("wm dismiss-keyguard");
        device.wakeUp();
        device.executeShellCommand("am start -n " + APP + "/" + ACTIVITY);
        KeyguardManager keyguard = instrumentation.getTargetContext().getSystemService(KeyguardManager.class);
        assertTrue("Unlock the phone before live issue tests",
                keyguard == null || !keyguard.isKeyguardLocked());
        assertTrue(device.wait(Until.hasObject(By.descStartsWith("Model:")), 30_000));
    }

    @Test public void issue24_restoreChat_doesNotShowMultiDayThoughtDurations() throws Exception {
        String chatId = args.getString("chatId", "1798463286690");
        File chats = new File(instrumentation.getTargetContext().getFilesDir(), "chats");
        assumeTrue("Chat " + chatId + " missing on device", new File(chats, chatId + ".json").isFile());
        // Do not am start -S: that kills the instrumented process. Point current.txt then relaunch.
        device.executeShellCommand("run-as " + APP + " sh -c 'printf %s " + chatId + " > files/current.txt'");
        device.executeShellCommand("am start -n " + APP + "/" + ACTIVITY);
        assertTrue(device.wait(Until.hasObject(By.descStartsWith("Model:")), 30_000));
        // Open from the chat list if restore did not already show this thread.
        UiObject2 saved = device.wait(Until.findObject(By.desc("Saved chats")), 3_000);
        if (saved != null) {
            saved.click();
            UiObject2 row = device.wait(Until.findObject(By.textContains("Disassemble main")), 5_000);
            if (row != null) row.click();
            else device.pressBack();
        }
        Thread.sleep(2_000);
        String dump = AccessibilitySnapshot.capture(instrumentation.getUiAutomation()).describe();
        Pattern insane = Pattern.compile("\\b[1-9]\\d{4,}\\.\\d+ s\\b");
        assertFalse("Restored chat shows implausible thought duration (#24):\n" + dump, insane.matcher(dump).find());
    }

    @Test public void issue22_effortOff_nestedToolCallMarkupRunsOrExplains() throws Exception {
        setEffort("Off");
        tapNewChat();
        String prompt = args.getString("prompt22",
                "Use MCP discovery only. Call localfrontier__search_tools with "
                        + "{\"name\":\"zword__instructions_at\"}. Wait for the result before any other step.");
        int toolsBefore = countMcpToolRows();
        submitPrompt(prompt);
        waitForGenerationEnd(600);
        String dump = snapshot();
        boolean nestedVisible = dump.contains("<tool_call><tool_call>") || dump.contains("<tool_call>\n\n<tool_call>");
        int toolsAfter = countMcpToolRows();
        boolean toolUi = toolsAfter > toolsBefore
                || dump.contains("search_tools · done")
                || dump.contains("Tool call details");
        assertFalse("Nested <tool_call> markup visible with no tool row (#22):\n" + dump,
                nestedVisible && !toolUi);
        assertTrue("Expected a new MCP tool row or explicit blocked message (#22):\n" + dump,
                toolUi || dump.contains("blocked") || dump.contains("MCP call"));
    }

    /** One read-only, operator-selected fixture. No model-generated calls or new saved permissions. */
    @Test public void issue25_largeZwordResultSurvivesTransportAndHistory() throws Exception {
        String binary = args.getString("binaryId", "");
        String address = args.getString("address", "");
        assumeTrue("Select an imported test binary and instruction address",
                binary.matches("[0-9a-f]{64}") && address.matches("0x[0-9a-fA-F]+"));
        android.content.Context context = instrumentation.getTargetContext();
        new McpSettings(context).refreshSuiteBlocking();
        McpSettings.Binding binding = McpSettings.resolveBinding(McpSettings.selected, "zword__instructions_at");
        assertNotNull("Enable the local zword provider first", binding);
        assertEquals(LocalMcpServers.ZWORD_URL, binding.link.getUrl());
        assertEquals("instructions_at", binding.operation.getName());
        assertFalse(McpSettings.isToolDenied(context, binding.link.getUrl(), binding.operation.getName()));
        org.json.JSONObject request = new org.json.JSONObject().put("binary_id", binary)
                .put("address", address).put("count", 64).put("compact", false);
        String raw = binding.link.invoke(binding.operation, request.toString());
        assertTrue("Need a single result over 6000 characters, got " + raw.length(), raw.length() > 6000);
        org.json.JSONObject body = new org.json.JSONObject(raw);
        int rows = body.getJSONArray("instructions").length();
        assertTrue(rows > 0);
        String result = ToolResult.forModel(raw, 49152);
        assertEquals(raw, result);
        org.json.JSONArray history = new org.json.JSONArray();
        McpToolChain.appendResult(history, binding.callName, request, "", result);
        org.json.JSONArray restored = new org.json.JSONArray(history.toString());
        assertEquals(raw, restored.getJSONObject(1).getString("content"));
        assertNotNull(McpToolChain.sourceCall(restored, 1));
        assertTrue(ToolResult.oversizedResult(ToolResult.forModel(raw, 512)));
        Bundle evidence = new Bundle();
        evidence.putString("zword_result", rows + " rows, " + raw.length() + " characters");
        instrumentation.sendStatus(2, evidence);
    }

    @Test public void issue25_zwordToolResultNotSilentSixThousandCut() throws Exception {
        setEffort("Low");
        tapNewChat();
        String prompt = args.getString("prompt25",
                "Reply with exactly this one tool call and nothing else. Do not call search_tools or list_tools.\n"
                        + "<tool_call>\n"
                        + "<function=zword__instructions_at>\n"
                        + "<parameter=binary_id>\n"
                        + "99098eb9669dfb00abc39daa367de47c3f31629440ff691d8eee9284385ba89a\n"
                        + "</parameter>\n"
                        + "<parameter=address>\n"
                        + "0x830\n"
                        + "</parameter>\n"
                        + "<parameter=count>\n"
                        + "64\n"
                        + "</parameter>\n"
                        + "<parameter=compact>\n"
                        + "false\n"
                        + "</parameter>\n"
                        + "</function>\n"
                        + "</tool_call>");
        int toolsBefore = countMcpToolRows();
        submitPrompt(prompt);
        waitForGenerationEnd(900);
        instrumentation.runOnMainSync(() -> {
            File chats = new File(instrumentation.getTargetContext().getFilesDir(), "chats");
            File current = new File(instrumentation.getTargetContext().getFilesDir(), "current.txt");
            assertTrue(current.isFile());
            try {
                String id = new String(java.nio.file.Files.readAllBytes(current.toPath()), StandardCharsets.UTF_8).trim();
                org.json.JSONObject saved = ChatStore.load(instrumentation.getTargetContext().getFilesDir(), id);
                assertNotNull(saved);
                org.json.JSONArray history = saved.getJSONArray("history");
                boolean sawInstructions = false;
                for (int i = 0; i < history.length(); i++) {
                    org.json.JSONObject m = history.optJSONObject(i);
                    if (m == null || !"tool".equals(m.optString("role"))) continue;
                    String content = m.optString("content", "");
                    // Discovery hits for instructions_at must not count; need the decode payload.
                    if (!content.contains("\"architecture\"") || !content.contains("\"instructions\"")) {
                        if (!content.contains("RESULT_TOO_LARGE")) continue;
                    }
                    org.json.JSONObject body = new org.json.JSONObject(content);
                    if (ToolResult.oversizedResult(content)) {
                        sawInstructions |= body.getInt("characters") > 6000;
                    } else if (body.has("instructions")) {
                        assertTrue(body.getJSONArray("instructions").length() > 0);
                        sawInstructions |= content.length() > 6000;
                    }
                }
                assertTrue("No single zword result over 6000 characters in saved history (#25)", sawInstructions);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    /**
     * Replay the #17 failure mode: Qwen4 narrates parallel discovery in thinking, then must
     * actually search once and continue. Thinking text alone must not create a tool row, follow
     * must stay paused after an upward scroll, and the recovery correction must stay out of the
     * saved chat.
     */
    @Test public void issue17_qwen4DiscoveryReplayKeepsThinkingSeparate() throws Exception {
        setEffort("Low");
        tapNewChat();
        String prompt = args.getString("prompt17",
                "Find a tool that can fetch a URL. Search once with a name or description glob, "
                        + "then call that tool if it exists. Do not invent extra searches.");
        int toolsBefore = countMcpToolRows();
        submitPrompt(prompt);
        long deadline = android.os.SystemClock.elapsedRealtime() + 180_000;
        boolean sawThinking = false;
        boolean pausedFollow = false;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            if (device.hasObject(By.descStartsWith("Thinking details"))
                    || device.hasObject(By.textContains("I'll call"))
                    || device.hasObject(By.textContains("search_tools")))
                sawThinking = true;
            if (sawThinking && !pausedFollow && countMcpToolRows() == toolsBefore) {
                UiObject2 chat = device.findObject(By.clazz("android.widget.ScrollView").scrollable(true));
                if (chat != null) {
                    android.graphics.Rect bounds = chat.getVisibleBounds();
                    device.swipe(bounds.centerX(), bounds.top + bounds.height() / 4,
                            bounds.centerX(), bounds.bottom - bounds.height() / 4, 24);
                    pausedFollow = device.wait(Until.hasObject(By.descStartsWith("Keep at bottom: off")), 3_000);
                    if (pausedFollow) {
                        Thread.sleep(2_000);
                        assertTrue("Follow snapped back on while the user had paused it (#17)",
                                device.hasObject(By.descStartsWith("Keep at bottom: off")));
                    }
                }
            }
            if (countMcpToolRows() > toolsBefore) break;
            UiObject2 allow = device.findObject(By.text("Allow once"));
            if (allow != null) {
                Thread.sleep(Math.max(approvalVisibleMs(), ToolApproval.MIN_VISIBLE_MS + 50));
                allow.click();
            }
            if (!device.hasObject(By.desc("Stop generation"))
                    && !device.hasObject(By.desc("Stop group generation"))
                    && sawThinking)
                break;
            Thread.sleep(1_000);
        }
        if (device.hasObject(By.desc("Stop generation"))
                || device.hasObject(By.desc("Stop group generation"))
                || device.hasObject(By.text("Allow once")))
            waitForGenerationEnd(600);
        String dump = snapshot();
        assertFalse("Thinking narration was treated as a tool call with no executable row (#17):\n" + dump,
                (dump.contains("I'll call") || dump.contains("parallel search"))
                        && countMcpToolRows() == toolsBefore
                        && !dump.contains("search_tools")
                        && !dump.contains("list_tools"));
        instrumentation.runOnMainSync(() -> {
            File current = new File(instrumentation.getTargetContext().getFilesDir(), "current.txt");
            assertTrue(current.isFile());
            try {
                String id = new String(java.nio.file.Files.readAllBytes(current.toPath()), StandardCharsets.UTF_8).trim();
                org.json.JSONObject saved = ChatStore.load(instrumentation.getTargetContext().getFilesDir(), id);
                assertNotNull(saved);
                org.json.JSONArray history = saved.getJSONArray("history");
                for (int i = 0; i < history.length(); i++) {
                    org.json.JSONObject m = history.optJSONObject(i);
                    if (m == null) continue;
                    assertFalse("Recovery correction leaked into saved history (#17)",
                            m.optBoolean("lab_continuation"));
                    String content = m.optString("content", m.optString("text", ""));
                    assertFalse("Recovery correction leaked into saved history (#17): " + content,
                            content.contains("Call the discovered action tool by its full_name"));
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        // Cold reopen: restored history must still omit the request-only correction.
        device.executeShellCommand("am start -n " + APP + "/" + ACTIVITY);
        assertTrue(device.wait(Until.hasObject(By.descStartsWith("Model:")), 30_000));
        instrumentation.runOnMainSync(() -> {
            try {
                File current = new File(instrumentation.getTargetContext().getFilesDir(), "current.txt");
                String id = new String(java.nio.file.Files.readAllBytes(current.toPath()), StandardCharsets.UTF_8).trim();
                org.json.JSONObject saved = ChatStore.load(instrumentation.getTargetContext().getFilesDir(), id);
                org.json.JSONArray history = saved.getJSONArray("history");
                for (int i = 0; i < history.length(); i++) {
                    org.json.JSONObject m = history.optJSONObject(i);
                    if (m != null) assertFalse(m.optBoolean("lab_continuation"));
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private void setEffort(String level) {
        UiObject2 effort = device.wait(Until.findObject(By.descStartsWith("Effort,")), 5000);
        if (effort == null) return;
        effort.click();
        UiObject2 choice = device.wait(Until.findObject(By.text(level)), 5000);
        assertNotNull("Effort " + level + " missing\n" + snapshot(), choice);
        choice.click();
        device.waitForIdle();
    }

    private void tapNewChat() {
        UiObject2 neu = device.findObject(By.desc("New chat"));
        assertNotNull(neu);
        neu.click();
        device.waitForIdle();
    }

    private void submitPrompt(String prompt) {
        Intent request = new Intent(Intent.ACTION_SEND)
                .setClassName(APP, ACTIVITY)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, prompt)
                .putExtra(EXTRA_DO_SUBMIT, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        instrumentation.getTargetContext().startActivity(request);
    }

    /** Milliseconds to leave the approval card on screen before tapping Allow once. */
    private long approvalVisibleMs() {
        String raw = args.getString("approvalMs", "3000");
        try {
            return Math.max(0, Long.parseLong(raw));
        } catch (NumberFormatException bad) {
            return 3000;
        }
    }

    /**
     * Wait for generation to finish. Do not treat "Stop missing" as idle until Stop (or an
     * approval / tool-wait status) has been seen at least once — otherwise a slow Intent
     * submit or long prefill returns early and #25/#22 assert against an empty turn.
     * When an approval card appears, keep it visible for {@link #approvalVisibleMs()} then
     * tap Allow once; always stay past {@link ToolApproval#MIN_VISIBLE_MS} so the first tap
     * is not demoted to the confirm dialog.
     */
    private void waitForGenerationEnd(long timeoutSeconds) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + timeoutSeconds * 1000;
        long pauseMs = approvalVisibleMs();
        boolean sawBusy = false;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            UiObject2 allow = device.findObject(By.pkg(APP).clazz("android.widget.Button").text("Allow once"));
            if (allow == null && device.hasObject(By.pkg(APP).clazz("android.widget.Button").text("Deny once")))
                allow = device.findObject(By.text("Allow once"));
            if (allow != null) {
                sawBusy = true;
                long wait = Math.max(pauseMs, ToolApproval.MIN_VISIBLE_MS + 50);
                android.util.Log.i("TensorFold",
                        "LiveIssueSmokeTest: approval visible; waiting " + wait + "ms then Allow once");
                Thread.sleep(wait);
                allow.click();
                Thread.sleep(500);
                continue;
            }
            boolean stop = device.hasObject(By.desc("Stop generation"))
                    || device.hasObject(By.desc("Stop group generation"));
            boolean waitingTool = device.hasObject(By.descStartsWith("Generation status: Waiting for tool"));
            if (stop || waitingTool) {
                sawBusy = true;
                Thread.sleep(2_000);
                continue;
            }
            if (!sawBusy) {
                Thread.sleep(1_000);
                continue;
            }
            // Idle after we saw work: confirm it stays idle (tool invoke can gap Stop briefly).
            Thread.sleep(2_000);
            if (device.hasObject(By.desc("Stop generation"))
                    || device.hasObject(By.desc("Stop group generation"))
                    || device.hasObject(By.text("Allow once")))
                continue;
            return;
        }
        fail("Generation did not finish within " + timeoutSeconds + "s (sawBusy=" + sawBusy + ")\n"
                + snapshot());
    }

    private int countMcpToolRows() {
        // Compact tool groups show "search_tools · done"; the finished/total count is on the status bar.
        List<UiObject2> rows = device.findObjects(By.text(java.util.regex.Pattern.compile(
                "(?:MCP · .*)|(?:.+ · (?:done|error|stopped|queued|skipped|running|approval|incomplete))")));
        if (!rows.isEmpty()) return rows.size();
        return device.findObjects(By.descStartsWith("Tool call details")).size();
    }

    private String snapshot() {
        try {
            return AccessibilitySnapshot.capture(instrumentation.getUiAutomation()).describe();
        } catch (Exception e) {
            return "(snapshot failed: " + e + ")";
        }
    }
}