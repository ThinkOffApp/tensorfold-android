package com.thinkoff.tensorfold;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.app.KeyguardManager;
import android.os.Bundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.BySelector;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.UiScrollable;
import androidx.test.uiautomator.UiSelector;
import androidx.test.uiautomator.Until;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Locale;

/** End-to-end chat tests driven and observed only through Android intents and accessibility nodes. */
@RunWith(AndroidJUnit4.class)
public final class ChatAccessibilityTest {
    private static final String APP = "com.thinkoff.tensorfold.lab";
    private static final String ACTIVITY = "com.thinkoff.tensorfold.ChatActivity";
    private static final String EXTRA_DO_SUBMIT = "com.thinkoff.tensorfold.extra.DO_SUBMIT";

    private UiDevice device;
    private Instrumentation instrumentation;
    private Bundle args;

    @Before public void launchChat() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        device = UiDevice.getInstance(instrumentation);
        args = InstrumentationRegistry.getArguments();
        device.executeShellCommand("wm dismiss-keyguard");
        device.wakeUp();
        device.executeShellCommand("cmd statusbar collapse");
        device.executeShellCommand("am start -n " + APP + "/" + ACTIVITY);
        KeyguardManager keyguard = instrumentation.getTargetContext().getSystemService(KeyguardManager.class);
        assertTrue("Unlock the phone before running accessibility tests; keyguard is locked",
                keyguard == null || !keyguard.isKeyguardLocked());
        long launchDeadline = android.os.SystemClock.elapsedRealtime() + 10_000;
        while (android.os.SystemClock.elapsedRealtime() < launchDeadline
                && !APP.equals(device.getCurrentPackageName())) Thread.sleep(250);
        assertEquals("Unlock the phone before running accessibility tests; current foreground package is "
                + device.getCurrentPackageName(), APP, device.getCurrentPackageName());
        // Fresh installs may show the optional first-run sheet; dismiss it through its accessible Skip action.
        for (int i = 0; i < 4; i++) {
            UiObject2 skip = device.wait(Until.findObject(By.text("Skip")), 1_000);
            if (skip != null) {
                skip.click();
                continue;
            }
            // Release notes may be shown on an older install. Dismiss them for this run without
            // selecting the persistent "Don't show again" action.
            UiObject2 notes = device.wait(Until.findObject(By.text("DON'T SHOW AGAIN")), 500);
            UiObject2 ok = device.findObject(By.text("OK"));
            if (notes != null && ok != null) {
                ok.click();
                continue;
            }
            break;
        }
        boolean ready = device.wait(Until.hasObject(By.descStartsWith("Model:")), 30_000);
        assertScreen(ready, "Chat did not expose its model selector");
    }

    private android.app.Activity resumed() {
        return androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).iterator().next();
    }

    @Test public void liveCoderEditsSingleFile() throws Exception {
        assumeTrue("Pass -e liveEdit true on a configured Qwen4 coder phone",
                "true".equals(args.getString("liveEdit")));
        new LiveCoderEdit(instrumentation, device).run();
    }

    @Test public void pendingApprovalStaysVisibleWithFollowPaused() throws Exception {
        BySelector paused = By.descStartsWith("Keep at bottom: off");
        if (!device.hasObject(paused)) device.findObject(By.descStartsWith("Keep at bottom: on")).click();
        assertTrue(device.wait(Until.hasObject(paused), 3000));
        java.util.concurrent.atomic.AtomicInteger decisions = new java.util.concurrent.atomic.AtomicInteger();
        for (String choice : new String[]{"Deny once", "Allow once"}) {
            instrumentation.runOnMainSync(() -> ((ChatActivity) resumed()).showToolApprovalCard(
                    "test.invalid", "read_case", new String(new char[100]).replace("\0", "long argument "),
                    () -> decisions.addAndGet(10), decisions::incrementAndGet, null));
            assertTrue(device.wait(Until.hasObject(By.text("Allow read_case?")), 5000));
            Thread.sleep(3000);
            assertTrue(device.hasObject(paused));
            assertEquals(choice.equals("Deny once") ? 0 : 1, decisions.get());
            assertNotNull(device.findObject(By.text("Allow once")));
            assertNotNull(device.findObject(By.text("Deny once")));
            device.findObject(By.text(choice)).click();
            assertTrue(device.wait(Until.gone(By.text("Allow read_case?")), 3000));
        }
        assertEquals(11, decisions.get());
        device.findObject(paused).click();
    }

    @Test public void adbRecoveryCommandRemainsReadable() throws Exception {
        instrumentation.runOnMainSync(() -> LocalMcpServers.showAdbHelp(resumed(), null, "fixture failure"));
        assertTrue(device.wait(Until.hasObject(By.textContains(LocalMcpServers.ADB_CONNECT)), 5000));
        Thread.sleep(3500);
        assertTrue(device.hasObject(By.textContains("fixture failure")));
        assertTrue(device.hasObject(By.res("android", "button3")));
        device.findObject(By.res("android", "button1")).click();
    }

    @Test public void commandRuleWarningIsCancelableAndDoesNotSaveAGrant() throws Exception {
        CommandRules grants = new CommandRules();
        CommandRules.Request request = new CommandRules.Request("provider", "exec",
                "{\"command\":\"git status\"}", null);
        java.util.concurrent.CountDownLatch saved = new java.util.concurrent.CountDownLatch(1);
        Runnable open = () -> CommandApproval.show(resumed(), grants, request, (pattern, confirmed) -> {
            grants.grant(request, pattern, confirmed);
            saved.countDown();
        });
        instrumentation.runOnMainSync(open);
        UiObject2 pattern = device.wait(Until.findObject(By.desc("Command pattern")), 5000);
        assertEquals("git status", pattern.getText());
        pattern.setText("");
        device.findObject(By.res("android", "button1")).click();
        assertTrue(device.wait(Until.hasObject(By.text("Allow unrestricted execution?")), 5000));
        device.findObject(By.res("android", "button2")).click();
        instrumentation.waitForIdleSync();
        assertTrue(grants.needsWarning(""));
        assertFalse(grants.allows(request));
        instrumentation.runOnMainSync(open);
        device.wait(Until.findObject(By.desc("Command pattern")), 5000).setText("git stat*");
        device.findObject(By.res("android", "button1")).click();
        assertTrue("Pattern save callback missing", saved.await(5, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(grants.allows(request));
        assertFalse(grants.allows(new CommandRules.Request("provider", "exec", "{\"command\":\"git diff\"}", null)));
        assertTrue(grants.needsWarning(""));
    }

    @Test public void browseToolsFiltersAndOpensTheMatchingEntry() {
        instrumentation.runOnMainSync(() -> {
            android.app.Activity activity = resumed();
            McpSettings.Selected suite = new McpSettings.Selected();
            for (String name : new String[]{"list_tools","search_tools"}) {
                McpSettings.Binding b = new McpSettings.Binding();
                b.serverName = "localfrontier";
                b.projectName = "LocalFrontier";
                b.callName = b.serverName + "__" + name;
                b.operation = new Remote.Operation(name, "Discover functions", "{}");
                b.link = new McpLink() {
                    public String getUrl() { return McpConfig.BUILTIN_SPEC; }
                    public java.util.List<Remote.Operation> list() { throw new AssertionError(); }
                    public String invoke(Remote.Operation op, String args) { throw new AssertionError(); }
                };
                suite.bindings.add(b);
            }
            new ProjectMenu(activity, new android.widget.EditText(activity), null, new CommandRules(), () -> null, ws -> {}, () -> true)
                    .show(suite, () -> {}, "", () -> {});
        });
        device.wait(Until.findObject(By.text("Browse tools")), 5000).click();
        UiObject2 filter = device.wait(Until.findObject(By.desc("Name, provider or description")), 5000);
        assertNotNull(filter);
        filter.setText("*search*");
        assertTrue(device.wait(Until.gone(By.textStartsWith("localfrontier__list_tools")), 5000));
        device.wait(Until.findObject(By.textStartsWith("localfrontier__search_tools")), 5000).click();
        assertTrue(device.wait(Until.hasObject(By.textContains("Also callable as search_tools")), 5000));
        device.pressBack();
    }

    @Test public void groupedToolRowsUpdateIndependently() {
        ChatDisclosure[] widget = new ChatDisclosure[1];
        android.app.Dialog[] holder = new android.app.Dialog[1];
        instrumentation.runOnMainSync(() -> {
            android.app.Activity activity = resumed();
            android.widget.LinearLayout card = new android.widget.LinearLayout(activity);
            card.setOrientation(android.widget.LinearLayout.VERTICAL);
            SelectableTextView text = new SelectableTextView(activity);
            card.addView(text);
            widget[0] = new ChatDisclosure(card, text, false);
            widget[0].tool(new ChatDetails("", "test__read", new org.json.JSONObject(), "waiting")
                    .display(1,1,"running"), false, false);
            holder[0] = new android.app.AlertDialog.Builder(activity).setView(card).show();
        });
        try {
            assertTrue(device.wait(Until.hasObject(By.descContains("read · running")),5000));
            assertEquals("0/1", widget[0].progress());
            instrumentation.runOnMainSync(() -> {
                for(int i=1;i<=2;i++) widget[0].tool(new ChatDetails("", "test__read", new org.json.JSONObject(), "waiting")
                        .display(i,2,"running"), false, false);
            });
            UiObject2 running = device.wait(Until.findObject(By.descContains("tools · running")),5000);
            assertNotNull(running);
            android.graphics.Rect runningBounds = running.getVisibleBounds();
            device.click(runningBounds.left + 12, runningBounds.centerY());
            assertEquals("0/2", widget[0].progress());
            instrumentation.runOnMainSync(() -> widget[0].tool(new ChatDetails("", "test__read",
                    new org.json.JSONObject(), "result two").display(2,2,"done"),false,false));
            assertEquals("1/2", widget[0].progress());
            assertTrue(device.wait(Until.hasObject(By.textContains("result two")),5000));
            instrumentation.runOnMainSync(() -> widget[0].tool(new ChatDetails("", "test__read",
                    new org.json.JSONObject(), "result one").display(1,2,"done"),false,false));
            assertEquals("2/2", widget[0].progress());
            assertTrue(device.wait(Until.hasObject(By.descContains("tools · done")),5000));
            String body = device.findObject(By.textContains("result two")).getText();
            assertTrue(body.contains("result one") && body.indexOf("result one") < body.indexOf("result two"));
            assertEquals(1,device.findObjects(By.descStartsWith("Tool call details")).size());
        } finally {
            instrumentation.runOnMainSync(() -> holder[0].dismiss());
        }
    }

    @Test public void streamedThoughtKeepsSelectionUntilCopyCloses() {
        instrumentation.runOnMainSync(() -> {
            android.content.Context context = instrumentation.getTargetContext();
            android.widget.LinearLayout card = new android.widget.LinearLayout(context);
            SelectableTextView answer = new SelectableTextView(context);
            card.addView(answer);
            ChatDisclosure thought = new ChatDisclosure(card, answer, false);
            thought.thought("first", true, ChatOptions.ThinkingDisplay.EXPANDED);
            android.widget.TextView body = thought.body;
            assertTrue(body.isTextSelectable());
            android.view.ActionMode.Callback selection = body.getCustomSelectionActionModeCallback();
            assertTrue(selection.onCreateActionMode(null, null));
            thought.thought("first second", true, ChatOptions.ThinkingDisplay.EXPANDED);
            thought.thought("first second third", false, ChatOptions.ThinkingDisplay.EXPANDED);
            assertEquals("first", body.getText().toString());
            selection.onDestroyActionMode(null);
            assertEquals("first second third", body.getText().toString());
        });
    }

    @Test public void primaryChatControlsAreExposedByAccessibility() throws Exception {
        AccessibilitySnapshot snapshot = snapshot();
        assertNotNull("Model selector must have a semantic name\n" + snapshot.describe(),
                device.findObject(By.descStartsWith("Model:")));
        assertNotNull("Rooms navigation must be accessible\n" + snapshot.describe(),
                device.findObject(By.desc("Rooms")));
        assertNotNull("New chat must be accessible\n" + snapshot.describe(),
                device.findObject(By.desc("New chat")));
        assertNotNull("Composer must expose its model-specific hint\n" + snapshot.describe(),
                device.findObject(By.clazz("android.widget.EditText").textStartsWith("Message")));
        assertTrue("Status row must expose its meaning in the accessibility tree\n" + snapshot.describe(),
                snapshot.withDescriptionPrefix("Generation status:").size() > 0);
        assertTrue("Every visible clickable control must expose text, a content description, a hint, or a named child: "
                        + snapshot.unnamedClickableNodes() + "\n" + snapshot.describe(),
                snapshot.unnamedClickableNodes().isEmpty());
        UiObject2 follow = device.findObject(By.descStartsWith("Keep at bottom: on"));
        assertNotNull("Scroll-follow control must be visible and named", follow);
        follow.click();
        assertNotNull("Scroll-follow control must expose its paused state",
                device.wait(Until.findObject(By.descStartsWith("Keep at bottom: off")), 2_000));
        device.findObject(By.descStartsWith("Keep at bottom: off")).click();
        assertNotNull("Scroll-follow control must be re-enableable",
                device.wait(Until.findObject(By.descStartsWith("Keep at bottom: on")), 2_000));
    }

    @Test public void longChatResumesFollowAtEndOrOnTap() {
        assumeTrue("Requires an existing long chat transcript",
                device.findObjects(By.descStartsWith("Assistant message from ")).size() >= 2);
        UiObject2 chat = device.wait(Until.findObject(By.clazz("android.widget.ScrollView").scrollable(true)), 5000);
        assumeTrue("Requires a chat longer than the screen", chat != null);
        android.graphics.Rect bounds = chat.getVisibleBounds();
        int x = bounds.centerX(), top = bounds.top + bounds.height()/4, bottom = bounds.bottom - bounds.height()/4;
        BySelector following = By.descStartsWith("Keep at bottom: on");
        BySelector paused = By.descStartsWith("Keep at bottom: off");
        if (device.hasObject(paused)) device.findObject(paused).click();
        for (boolean tap : new boolean[]{false,true}) {
            device.swipe(x, top, x, bottom, 36);
            assertTrue("Scrolling up should pause", device.wait(Until.hasObject(paused), 3000));
            if (tap) device.findObject(paused).click();
            else for (int i=0; i<5 && device.hasObject(paused); i++)
                device.swipe(x, bottom, x, top, 22);
            assertTrue("Follow should resume at the bottom", device.wait(Until.hasObject(following), 3000));
        }
    }

    @Test public void promptAndReasoningMenusOpenWithoutChangingTheChat() throws Exception {
        UiObject2 prompt = device.findObject(By.desc("View system prompt"));
        assertNotNull(prompt);
        prompt.click();
        UiObject2 templates = device.wait(Until.findObject(By.text("Browse templates")), 5_000);
        assertNotNull("System prompt dialog did not expose its template action\n" + snapshot().describe(), templates);
        assertTrue("Template action must be tappable", templates.isClickable());
        UiObject2 content = device.findObject(By.res("android", "message"));
        assertNotNull(content);
        assertFalse(content.getText().trim().isEmpty());
        device.pressBack();
        UiObject2 effort = device.wait(Until.findObject(By.descStartsWith("Effort,")), 3000);
        if (effort == null) {
            assertNotNull(device.findObject(By.descStartsWith("Model: Inkling")));
            return;
        }
        String before = effort.getContentDescription();
        effort.click();
        assertTrue(device.wait(Until.hasObject(By.text(java.util.regex.Pattern.compile("(?i)off"))), 3000));
        String selectedLevel = before.substring("Effort, ".length(), before.indexOf('.'));
        UiObject2 selected = device.findObject(By.text(selectedLevel));
        assertNotNull("Effort options must expose the selected radio value", selected);
        assertTrue("Effort selection must be a radio choice", selected.isCheckable());
        assertTrue("Current effort must be the checked radio choice", selected.isChecked());
        device.pressBack();
        assertTrue(device.wait(Until.hasObject(By.desc(before)), 3000));
    }

    @Test public void smallModelPickerExposesSelectableModelCards() throws Exception {
        UiObject2 selector = device.findObject(By.descStartsWith("Model:"));
        assertNotNull("Model selector is required before opening the picker", selector);
        selector.click();
        assertScreen(device.wait(Until.hasObject(By.descStartsWith("LFM3-1.7B")), 10_000), "LFM3 card is missing or unnamed");
        assertScreen(device.hasObject(By.descStartsWith("MiniCPM5-2B")), "MiniCPM5-2B card is missing or unnamed");
        AccessibilitySnapshot picker = snapshot();
        assertTrue("Every model card must expose its selected/download state\n" + picker.describe(),
                picker.withDescriptionPrefix("LFM3-1.7B,").size() == 1
                        && picker.withDescriptionPrefix("MiniCPM5-2B,").size() == 1);
        UiScrollable pickerScroll = new UiScrollable(new UiSelector().scrollable(true));
        pickerScroll.scrollIntoView(new UiSelector().text("Close"));
        UiObject2 close = device.findObject(By.text("Close"));
        assertNotNull("Model picker needs an accessible close action\n" + picker.describe(), close);
        close.click();
    }

    @Test public void mcpServerSettingsCanBeOpenedAndClosedAccessibly() throws Exception {
        UiObject2 settings = device.findObject(By.desc("Chat menu"));
        assertNotNull("Chat menu button is missing from the accessibility tree\n" + snapshot().describe(), settings);
        settings.click();
        UiObject2 settingsItem = device.wait(Until.findObject(By.text("Settings")), 5_000);
        assertNotNull("Chat menu did not offer Settings\n" + snapshot().describe(), settingsItem);
        settingsItem.click();
        UiObject2 phoneTools = device.wait(Until.findObject(By.text("Phone tools")), 5_000);
        assertNotNull("Settings did not expose its Phone tools page\n" + snapshot().describe(), phoneTools);
        phoneTools.click();
        assertScreen(device.wait(Until.hasObject(By.text("MCP servers")), 10_000), "Phone tools settings page did not open");
        UiObject2 manage = device.wait(Until.findObject(By.desc("MCP servers")), 5_000);
        assertNotNull("MCP servers row has no accessible action\n" + snapshot().describe(), manage);
        manage.click();
        assertScreen(device.wait(Until.hasObject(By.textStartsWith("Baseline providers")), 10_000),
                "MCP server dialog did not open");
        UiObject2 close = device.wait(Until.findObject(By.res("android", "button2")), 5000);
        assertNotNull("MCP server dialog has no accessible close action\n" + snapshot().describe(), close);
        close.click();
        UiObject2 back = device.wait(Until.findObject(By.text("‹ Back")), 5_000);
        assertNotNull("Closing MCP servers should return to Phone tools settings\n" + snapshot().describe(), back);
        back.click();
        UiObject2 cancel = device.wait(Until.findObject(By.text("Cancel")), 5000);
        assertNotNull("Expected Settings after closing MCP servers\n" + snapshot().describe(), cancel);
        cancel.click();
        assertTrue(device.wait(Until.hasObject(By.descStartsWith("Model:")), 5000));
    }

    @Test public void submittedPromptProducesAnAccessibleAssistantReply() throws Exception {
        String model = args.getString("model", "");
        assumeTrue("Pass -e model <installed-model-label> to run the inference check", !model.isEmpty());
        String prompt = args.getString("prompt", "Reply with exactly the word orange.");
        String expected = args.getString("expected", "orange");
        long timeoutSeconds = timeoutSeconds();
        UiObject2 newChat = findAccessible(By.desc("New chat"));
        newChat.click();
        UiObject2 canvas = device.findObject(By.desc("Canvas on"));
        if (canvas != null) canvas.click();
        assertTrue("New chat did not leave Canvas mode", device.wait(Until.hasObject(By.desc("Canvas")), 5_000));
        selectInstalledModel(model);
        requireReadyModel(model);
        int previousReplies = device.findObjects(By.descStartsWith("Assistant message from ")).size();

        // UiAutomation splits shell commands on whitespace, including quoted extras.
        android.content.Intent request = new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setClassName(APP, ACTIVITY)
                .setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, prompt)
                .putExtra(EXTRA_DO_SUBMIT, true)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        instrumentation.getTargetContext().startActivity(request);

        long deadline = android.os.SystemClock.elapsedRealtime() + timeoutSeconds * 1000;
        String finishedText = "";
        boolean overrodeGpuCheck = false;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            if (device.hasObject(By.textContains("GPU not supported yet")) || device.hasObject(By.text("Try anyway"))) {
                UiObject2 tryAnyway = device.findObject(By.text(java.util.regex.Pattern.compile("(?i)try anyway")));
                if ("true".equalsIgnoreCase(args.getString("tryAnyway", "false")) && !overrodeGpuCheck && tryAnyway != null) {
                    tryAnyway.click();
                    overrodeGpuCheck = true;
                    instrumentation.getTargetContext().startActivity(request);
                    Thread.sleep(1_000);
                    continue;
                }
                fail("Device exposed a GPU compatibility stop; no override was selected.\n" + snapshot().describe());
            }
            if (device.hasObject(By.pkg(APP).clazz("android.widget.Button").text("Deny once"))
                    && device.hasObject(By.pkg(APP).clazz("android.widget.Button").text("Allow once"))) {
                fail("Tool approval required during reply smoke test. No permission was granted.\n"
                        + snapshot().describe());
            }
            List<UiObject2> replies = device.findObjects(By.descStartsWith("Assistant message from "));
            if (replies.size() > previousReplies && !device.hasObject(By.desc("Stop generation"))) {
                UiObject2 candidate = replies.get(replies.size() - 1);
                String candidateText;
                try {
                    candidateText = accessibleText(candidate);
                } catch (androidx.test.uiautomator.StaleObjectException changedWindow) {
                    // The GPU dialog can replace the chat between finding and reading the bubble.
                    Thread.sleep(250);
                    continue;
                }
                if (!candidateText.contains("Loading model") && !candidateText.contains("Thinking…")
                        && !candidateText.contains("Retrying without thinking")) {
                    finishedText = candidateText;
                    break;
                }
            }
            Thread.sleep(1_000);
        }

        AccessibilitySnapshot end = snapshot();
        String normalized = finishedText.toLowerCase(Locale.ROOT);
        assertTrue("No new assistant message appeared within " + timeoutSeconds + " seconds\n" + end.describe(),
                end.withDescriptionPrefix("Assistant message from ").size() > previousReplies);
        assertFalse("Assistant bubble remained at a thinking/loading state: " + finishedText,
                normalized.contains("thinking…") || normalized.contains("loading model"));
        assertFalse("The model produced an empty/failed answer: " + finishedText,
                normalized.contains("no answer after thinking") || normalized.trim().isEmpty());
        assertTrue("Expected accessible reply containing '" + expected + "', got: " + finishedText
                        + "\n" + end.describe(),
                normalized.contains(expected.toLowerCase(Locale.ROOT)));
        List<UiObject2> answers = device.findObjects(By.descStartsWith("Assistant message from "));
        UiObject2 copyable = answers.get(answers.size() - 1).findObject(By.text(java.util.regex.Pattern.compile(
                "(?is).*" + java.util.regex.Pattern.quote(expected) + ".*")));
        assertNotNull("Assistant response must expose selectable text", copyable);
        copyable.longClick();
        assertNotNull("Long-pressing an assistant response must expose Copy",
                device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("(?i)copy"))), 3_000));
        device.pressBack();
    }

    @Test public void selectedSmallModelIsInstalledAndReadyForInference() throws Exception {
        String model = args.getString("model", "");
        assumeTrue("Pass -e model <installed-model-label> to check small-model readiness", !model.isEmpty());
        requireReadyModel(model);
    }

    @Test public void gpuDriverTestRunsAndExposesEachSettingResult() throws Exception {
        String model = args.getString("model", "");
        if (!model.isEmpty()) {
            selectInstalledModel(model);
            requireReadyModel(model);
        }
        findAccessible(By.desc("Chat menu")).click();
        findAccessible(By.text("Settings")).click();
        findAccessible(By.text("Help and about")).click();
        findAccessible(By.text("Run GPU driver test")).click();

        long deadline = android.os.SystemClock.elapsedRealtime() + timeoutSeconds() * 1000;
        AccessibilitySnapshot report = null;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            AccessibilitySnapshot current = snapshot();
            String text = current.describe();
            if (text.contains("1/7 Fast (app default)") && text.contains("7/7 Exact, all four off")) {
                report = current;
                break;
            }
            Thread.sleep(500);
        }
        assertNotNull("The GPU driver test did not expose all seven settings through accessibility\n"
                + snapshot().describe(), report);
        String details = report.describe();
        assertFalse("Native failure was reduced to a generic code without its detail\n" + details,
                details.contains("native engine supplied no detail"));

        UiObject2 close = device.wait(Until.findObject(By.text("Close")), 5_000);
        if (close != null) close.click();
        UiObject2 cancel = device.wait(Until.findObject(By.text("Cancel")), 5_000);
        if (cancel != null) cancel.click();
    }

    private UiObject2 findAccessible(BySelector selector) throws Exception {
        UiObject2 object = device.wait(Until.findObject(selector), 8_000);
        assertNotNull("Expected accessibility node " + selector + "\n" + snapshot().describe(), object);
        return object;
    }

    private void selectInstalledModel(String model) throws Exception {
        UiObject2 selector = findAccessible(By.descStartsWith("Model:"));
        selector.click();
        UiObject2 card = findAccessible(By.descStartsWith(model + ","));
        String state = card.getContentDescription();
        assertTrue("Refusing to start a download while selecting a test model: " + state,
                state.endsWith(", On this phone") || state.endsWith(", In use"));
        card.click();
        assertNotNull("The model switch did not return to chat\n" + snapshot().describe(),
                device.wait(Until.findObject(By.descStartsWith("Model: " + model)), 30_000));
    }

    private long timeoutSeconds() {
        return Long.parseLong(args.getString("timeoutSeconds", "300"));
    }

    private void requireReadyModel(String model) throws Exception {
        AccessibilitySnapshot current = snapshot();
        Element selector = current.withDescriptionPrefix("Model:").stream().findFirst().orElse(null);
        assertNotNull("Selected model must be visible\n" + current.describe(), selector);
        assertTrue("Expected model " + model + " but saw " + selector.getAttribute("content-desc")
                        + "\n" + current.describe(), selector.getAttribute("content-desc").contains(model));
        assertFalse("Selected model " + model + " is not installed on this phone\n" + current.describe(),
                device.hasObject(By.text("Model not downloaded yet")));
        waitForIdle(timeoutSeconds());
        assertFalse("Model did not become ready for inference\n" + snapshot().describe(),
                device.hasObject(By.text("Model not downloaded yet")));
    }

    // Capture diagnostics only after the wait. A dialog transition can temporarily have no active window.
    private void assertScreen(boolean present, String message) throws Exception {
        if (!present) fail(message + "\n" + snapshot().describe());
    }

    private AccessibilitySnapshot snapshot() throws Exception {
        return AccessibilitySnapshot.capture(instrumentation.getUiAutomation());
    }

    private void waitForIdle(long timeoutSeconds) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + timeoutSeconds * 1000;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            UiObject2 status = device.findObject(By.descStartsWith("Generation status:"));
            if (device.hasObject(By.textContains("GPU not supported yet"))) {
                fail("GPU self-check failed for this model");
            }
            if (status != null && (status.getContentDescription().startsWith("Generation status: Ready")
                    || status.getContentDescription().contains(" tokens · "))) return;
            Thread.sleep(1_000);
        }
        fail("Chat never returned to Ready before the test prompt.\n" + snapshot().describe());
    }

    private static String accessibleText(UiObject2 node) {
        StringBuilder result = new StringBuilder();
        String text = node.getText();
        if (text != null && !text.isEmpty()) result.append(text).append(' ');
        for (UiObject2 child : node.getChildren()) result.append(accessibleText(child)).append(' ');
        return result.toString();
    }

}
