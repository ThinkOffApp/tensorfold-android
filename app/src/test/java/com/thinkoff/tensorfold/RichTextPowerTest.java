package com.thinkoff.tensorfold;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class RichTextPowerTest {
    @Test public void powersAndFormatting() {
        assertEquals("Output: n ** 3", RichText.parse("Output: n ** 3").text);
        assertEquals("n ** 2 and n ** 3, bold and n ** 3",
                RichText.parse("n ** 2 and n ** 3, **bold** and `n ** 3`").text);
    }
}
