package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;

import java.util.List;

public class SystemTextTest {
    @Test public void coderDefaultDropsChatOnlyConstraints() {
        String chat = SystemText.defaultInstruction("Qwen4", "this phone", false);
        String coder = SystemText.defaultInstruction("Qwen4", "this phone", true);
        Assert.assertTrue(chat.contains("fully offline"));
        Assert.assertTrue(chat.contains("one or two short sentences"));
        Assert.assertFalse(coder.contains("offline"));
        Assert.assertFalse(coder.contains("short sentences"));
        Assert.assertTrue(coder.contains("one edge case"));
        Assert.assertFalse(coder.contains("tools"));
        Assert.assertEquals(coder + " Use available tools when useful.", SystemText.coderInstruction("Qwen4", true));
    }

    @Test public void operatorTemplateStaysSeparateFromModelAndProfile() {
        String template = "Work on the selected project.";
        String personal = "Use my name.";
        String list = "Unrelated editorial policy.";
        String chat = SystemText.compose(template, false, personal, list);
        Assert.assertEquals(template + " " + personal + " " + list, chat);
        Assert.assertEquals(template, SystemText.compose(template, true, personal, list));
        Assert.assertEquals("", SystemText.compose("", true, personal, list));
        Assert.assertEquals(list, SystemText.compose("", false, null, list));
        String tools = "\n\n### MCP discovery tools\n...\nAsk the operator first.";
        Assert.assertEquals(template + tools, SystemText.resumeCoder(chat + tools, template, personal, list));
        Assert.assertEquals(template, SystemText.resumeCoder(chat, template, personal, list));
        Assert.assertEquals(chat, SystemText.resumeCoder(chat, "A different template", personal, list));
        Assert.assertEquals(chat + " edited", SystemText.resumeCoder(chat + " edited", template, personal, list));
        Assert.assertEquals(template + tools, SystemText.resumeCoder(template + tools, template, personal, list));
    }

    @Test public void changingCoderModeSwapsOnlyBuiltInDefaults() {
        List<String> labels = List.of("Qwen4", "Dense model");
        String chat = SystemText.defaultInstruction("Qwen4", "this phone", false);
        String coder = SystemText.resolve(chat, "Qwen4", labels,
                model -> SystemText.defaultInstruction(model, "this phone", true),
                model -> SystemText.defaultInstruction(model, "this phone", false));
        String coderDefault = SystemText.defaultInstruction("Qwen4", "this phone", true);
        String previous = "You are Qwen4, a coding assistant. Complete the requested work; "
                + "use available tools when useful. Report changes and verification clearly.";
        Assert.assertEquals(coderDefault, SystemText.resolve(previous, "Qwen4", labels,
                model -> SystemText.defaultInstruction(model, "this phone", true)));
        Assert.assertEquals(coderDefault, coder);
        String chatAgain = SystemText.resolve(coder, "Qwen4", labels,
                model -> SystemText.defaultInstruction(model, "this phone", false),
                model -> SystemText.defaultInstruction(model, "this phone", true));
        Assert.assertEquals(chat, chatAgain);

        String custom = "You are my careful coding partner. Include the reasoning summary I asked for.";
        String preserved = SystemText.resolve(custom, "Qwen4", labels,
                model -> SystemText.defaultInstruction(model, "this phone", true),
                model -> SystemText.defaultInstruction(model, "this phone", false));
        Assert.assertEquals(custom, preserved);
    }
}
