package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;

public class NewTermuxPropertiesTest {
    @Test public void uncommentAndEnable() {
        String next = NewTermuxProperties.rewriteAllowExternalApps("# allow-external-apps = true\nfoo = 1\n", true);
        Assert.assertTrue(next.contains("allow-external-apps = true"));
        Assert.assertFalse(next.contains("# allow-external-apps"));
        Assert.assertTrue(next.contains("foo = 1"));
    }

    @Test public void disableKeepsOtherLines() {
        String next = NewTermuxProperties.rewriteAllowExternalApps("allow-external-apps = true\nbar = 2\n", false);
        Assert.assertTrue(next.contains("allow-external-apps = false"));
        Assert.assertTrue(next.contains("bar = 2"));
    }

    @Test public void appendWhenMissing() {
        String next = NewTermuxProperties.rewriteAllowExternalApps("bar = 2\n", true);
        Assert.assertTrue(next.endsWith("allow-external-apps = true\n"));
    }
}
