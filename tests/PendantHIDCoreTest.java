package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public class PendantHIDCoreTest {
    static int n;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("PendantHIDCoreTest failed at #" + (n + 1));
        n++;
    }

    static Map<String, String> map(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    static String wire(String said) {
        Map<String, String> a = PendantHIDCore.direct(said);
        return a == null ? null : PendantHIDCore.wireCommand("phone_control", a).wire;
    }

    public static void main(String[] args) {
        // Plain words go straight to the board, with the wheel first ("scroll <up> <right>") as the firmware reads it.
        String[][] said = {{"Scroll up.", "scroll 5 0"}, {"scroll down more", "scroll -10 0"}, {"Scroll right", "scroll 0 5"},
                {"Please move cursor right", "move 120 0"}, {"Move up", "move 0 -120"}, {"Click!", "click"}, {"can you tap here please", "click"},
                {"swipe left", "flick -300 0"}, {"Go home", "key cmd+h"}, {"go back", "key esc"}, {"press return", "key enter"},
                {"press escape", "key esc"}, {"Type Hello World", "type Hello World"}, {"reset pendant", "reset"}, {"pointer home", "home"}};
        for (String[] s : said) check(s[1].equals(wire(s[0])));
        check(PendantHIDCore.isBoard("ESP32 Agent 020D") && PendantHIDCore.isBoard("LocalFrontier"));
        check(!PendantHIDCore.isBoard("CLI ESP32 Agent 020D") && !PendantHIDCore.isBoard(null));
        // A long text goes in pieces the board can finish; joined they are the text, and no piece starts or ends with a space.
        for (String t : new String[] {"hello", "The quick brown fox jumps over the lazy dog again", "abcdefghijklmnopqrstuvwxyz0123456789", "a b c d e f g h i j k l m n"}) {
            StringBuilder all = new StringBuilder();
            for (String p : PendantHIDCore.pieces("type " + t)) {
                String body = p.substring(5);
                check((body.length() <= 16 || t.startsWith("a b")) && body.equals(body.trim()) && !body.isEmpty());
                all.append(body);
            }
            check(all.toString().equals(t));
        }
        check(PendantHIDCore.pieces("click").equals(java.util.Collections.singletonList("click")));
        // The board's own log line comes before the first answer (RedMagic, 22 Dec: every answer after it was lost).
        check(PendantHIDCore.replies("blog 50408 ble: conn 1: the app's phone (2 known), the keyboard target from now on").isEmpty());
        check(PendantHIDCore.replies("1 ok").size() == 1 && PendantHIDCore.replies("1 ok").get(0).ok);
        check(PendantHIDCore.replies("2 err unknown key\n3 ok").size() == 2);
        // Questions stay with the model, and so do the volume keys the board does not have.
        for (String s : new String[] {"Tell me about my flight", "what does scroll up do", "move to Berlin", "type", "volume up", "", null})
            check(PendantHIDCore.direct(s) == null);

        // Move clamps dx/dy to [-2000, 2000]
        PendantHIDCore.Command c1 = PendantHIDCore.wireCommand("phone_control", map("action", "move", "dx", "5000", "dy", "-40"));
        check(c1.isOk() && "move 2000 -40".equals(c1.wire));

        // Click, home, reset, type (sanitizes newlines), key allowlist
        check("click".equals(PendantHIDCore.wireCommand("phone_control", map("action", "click")).wire));
        check("home".equals(PendantHIDCore.wireCommand("phone_control", map("action", "home")).wire));
        check("reset".equals(PendantHIDCore.wireCommand("phone_control", map("action", "reset")).wire));
        check("type hello world".equals(PendantHIDCore.wireCommand("phone_control", map("action", "type", "text", "hello\nworld")).wire));
        check("key cmd+space".equals(PendantHIDCore.wireCommand("phone_control", map("action", "key", "text", "cmd+space")).wire));
        // Scroll wire order is `scroll <dy> <dx>` (vertical first, horizontal second) and key aliases normalize return->enter, escape->esc
        check("scroll 5 -2".equals(PendantHIDCore.wireCommand("phone_control", map("action", "scroll", "dx", "-2", "dy", "5")).wire));
        check("key enter".equals(PendantHIDCore.wireCommand("phone_control", map("action", "key", "text", "return")).wire));
        check("key esc".equals(PendantHIDCore.wireCommand("phone_control", map("action", "key", "text", "escape")).wire));

        // Rejects unknown action or unallowed key
        check(!PendantHIDCore.wireCommand("phone_control", map("action", "shell")).isOk());
        check(!PendantHIDCore.wireCommand("phone_control", map("action", "key", "text", "rm -rf")).isOk());
        check(!PendantHIDCore.wireCommand("phone_control", map("action", "type", "text", "   ")).isOk());

        // Reply parsing
        PendantHIDCore.Reply rOk = PendantHIDCore.parseReply("7 ok");
        check(rOk != null && rOk.id == 7 && rOk.ok && "".equals(rOk.detail));
        PendantHIDCore.Reply rErr = PendantHIDCore.parseReply("12 err Bluetooth HID not paired\n");
        check(rErr != null && rErr.id == 12 && !rErr.ok && "Bluetooth HID not paired".equals(rErr.detail));
        check(PendantHIDCore.parseReply("btn home") == null);

        // UTF-8 byte boundary check: 180 CJK chars (540 bytes) and 150 4-byte emoji (600 bytes) must stay <= 510 bytes encoded
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < 180; i++) cjk.append('\u4e2d'); // 3 UTF-8 bytes each
        PendantHIDCore.Command cCjk = PendantHIDCore.wireCommand("phone_control", map("action", "type", "text", cjk.toString()));
        check(cCjk.isOk());
        String encCjk = PendantHIDCore.encodeRequest(999999, cCjk.wire);
        check(encCjk.getBytes(StandardCharsets.UTF_8).length <= PendantHIDCore.MAX_QUEUED_CMD_UTF8_BYTES);
        check(cCjk.wire.length() == "type ".length() + 160);

        StringBuilder emoji = new StringBuilder();
        for (int i = 0; i < 150; i++) emoji.append("\uD83D\uDE00"); // 4 UTF-8 bytes each
        PendantHIDCore.Command cEmoji = PendantHIDCore.wireCommand("phone_control", map("action", "type", "text", emoji.toString()));
        check(cEmoji.isOk());
        String encEmoji = PendantHIDCore.encodeRequest(999999, cEmoji.wire);
        check(encEmoji.getBytes(StandardCharsets.UTF_8).length <= PendantHIDCore.MAX_QUEUED_CMD_UTF8_BYTES);

        System.out.println("PendantHIDCoreTest: " + n + " passed");
    }
}
