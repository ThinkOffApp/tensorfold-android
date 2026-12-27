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
        Assert.assertTrue(coder.length() < chat.length());
    }

    @Test public void changingCoderModeSwapsOnlyBuiltInDefaults() {
        List<String> labels = List.of("Qwen4", "Dense model");
        String chat = SystemText.defaultInstruction("Qwen4", "this phone", false);
        String coder = SystemText.resolve(chat, "Qwen4", labels,
                model -> SystemText.defaultInstruction(model, "this phone", true),
                model -> SystemText.defaultInstruction(model, "this phone", false));
        String coderDefault = SystemText.defaultInstruction("Qwen4", "this phone", true);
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
