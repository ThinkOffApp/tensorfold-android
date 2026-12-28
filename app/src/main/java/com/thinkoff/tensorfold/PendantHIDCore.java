package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure, testable protocol and validation layer for the offline LocalFrontier BLE HID pendant
 * (ESP32-S3 running MIT {@code hid_bridge} firmware). Zero network, zero cloud, zero AccessibilityService.
 */
final class PendantHIDCore {
    private PendantHIDCore() {}

    static final UUID SERVICE_UUID = UUID.fromString("6e400001-a9e8-4b1b-9c39-6d6f8a3c0000");
    static final UUID CMD_UUID     = UUID.fromString("6e400001-a9e8-4b1b-9c39-6d6f8a3c0001");
    static final UUID REPLY_UUID   = UUID.fromString("6e400001-a9e8-4b1b-9c39-6d6f8a3c0002");
    static final UUID STATUS_UUID  = UUID.fromString("6e400001-a9e8-4b1b-9c39-6d6f8a3c0003");
    static final UUID VIDEO_UUID   = UUID.fromString("6e400001-a9e8-4b1b-9c39-6d6f8a3c0004");   // the camera's pictures
    static final UUID CCCD_UUID    = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    static final int MAX_QUEUED_CMD_UTF8_BYTES = 510;
    static final int MAX_TYPE_CHARS = 180;
    static final int MAX_TYPE_UTF8_BYTES = 480; // leaves >= 30 bytes for "<id> type " within firmware 510-byte limit

    static final String NOT_FOUND = "Board not found. Is it plugged in? If another phone uses it, turn Bluetooth off there.";

    static final String TOOL_NAME = "phone_control";
    static final String TOOL_LINES =
            "\nphone_control: action (move, click, flick, scroll, type, key, home, reset), dx (optional int), dy (optional int), text (optional) — offline Bluetooth HID pendant control for this phone";

    private static final Set<String> ALLOWED_KEYS = new HashSet<>(Arrays.asList(
            "return", "enter", "escape", "esc", "backspace", "tab", "space",
            "up", "down", "left", "right", "home", "end", "pageup", "pagedown",
            "eject", "cmd+h", "cmd+space", "cmd+c", "cmd+v", "cmd+x", "cmd+a", "cmd+z",
            "cmd+tab", "alt+esc", "cmd+w", "cmd+l", "cmd+f", "volup", "voldown", "mute", "playpause"
    ));

    static boolean handles(String name) {
        return TOOL_NAME.equals(name);
    }

    static final class Command {
        final String wire;
        final String summary;
        final String error;

        private Command(String wire, String summary, String error) {
            this.wire = wire;
            this.summary = summary;
            this.error = error;
        }

        static Command ok(String wire, String summary) { return new Command(wire, summary, null); }
        static Command err(String error) { return new Command(null, null, error); }
        boolean isOk() { return error == null; }
    }

    static final class Reply {
        final int id;
        final boolean ok;
        final String detail;
        final boolean fromBoard;   // the board's own words, not this app's "no answer" or "not sent"

        Reply(int id, boolean ok, String detail) { this(id, ok, detail, false); }

        Reply(int id, boolean ok, String detail, boolean fromBoard) {
            this.id = id;
            this.ok = ok;
            this.detail = detail;
            this.fromBoard = fromBoard;
        }
    }

    static Command wireCommand(String name, Map<String, String> args) {
        if (!handles(name)) return Command.err("Unknown pendant tool '" + name + "'.");
        String action = arg(args, "action").toLowerCase(Locale.US);
        switch (action) {
            case "ping":
                return Command.ok("ping", "Pinged pendant");
            case "home": {
                String dir = arg(args, "text").toLowerCase(Locale.US);
                if ("down".equals(dir)) return Command.ok("home down", "Moved pointer to bottom-left corner");
                return Command.ok("home", "Moved pointer to top-left corner");
            }
            case "reset":
                return Command.ok("reset", "Released all pointer and keyboard inputs");
            case "click":
            case "tap":
                return Command.ok("click", "Clicked at current pointer position");
            case "move": {
                Integer dx = parseInt(arg(args, "dx"), true);
                Integer dy = parseInt(arg(args, "dy"), true);
                if (dx == null || dy == null) return Command.err("move requires integer dx and dy.");
                int cdx = clamp(dx, -2000, 2000), cdy = clamp(dy, -2000, 2000);
                return Command.ok("move " + cdx + " " + cdy, "Moved pointer by (" + cdx + ", " + cdy + ")");
            }
            case "flick":
            case "swipe": {
                Integer dx = parseInt(arg(args, "dx"), true);
                Integer dy = parseInt(arg(args, "dy"), true);
                if (dx == null || dy == null) return Command.err("flick requires integer dx and dy.");
                int cdx = clamp(dx, -2000, 2000), cdy = clamp(dy, -2000, 2000);
                return Command.ok("flick " + cdx + " " + cdy, "Flicked by (" + cdx + ", " + cdy + ")");
            }
            case "scroll": {
                Integer dx = parseInt(arg(args, "dx"), true);
                Integer dy = parseInt(arg(args, "dy"), false);
                if (dx == null || dy == null) return Command.err("scroll requires integer dy.");
                int cdx = clamp(dx, -50, 50), cdy = clamp(dy, -50, 50);
                // hid_bridge.ino expects `scroll <dy> <dx>` (vertical first, horizontal second).
                return Command.ok("scroll " + cdy + " " + cdx, "Scrolled by (" + cdx + ", " + cdy + ")");
            }
            case "type": {
                String clean = arg(args, "text").replace('\r', ' ').replace('\n', ' ').trim();
                if (clean.isEmpty()) return Command.err("type requires non-empty text.");
                clean = clipUtf8(clean, MAX_TYPE_CHARS, MAX_TYPE_UTF8_BYTES);
                return Command.ok("type " + clean, "Typed \"" + clean + "\"");
            }
            case "key": {
                String combo = arg(args, "text").toLowerCase(Locale.US);
                if (!ALLOWED_KEYS.contains(combo)) return Command.err("Unsupported key '" + combo + "'.");
                // hid_bridge.ino expects "enter" and "esc" (not "return"/"escape").
                String wireCombo = "return".equals(combo) ? "enter" : ("escape".equals(combo) ? "esc" : combo);
                return Command.ok("key " + wireCombo, "Pressed key " + wireCombo);
            }
            default:
                return Command.err("Unknown action '" + action + "'. Use move, click, flick, scroll, type, key, home, or reset.");
        }
    }

    /**
     * "Click", "move right", "go home", "type hello": the user said it, so it runs on the board at once, with no model
     * turn and no Allow card. The iPhone app's words; the volume and media keys are left out, since the board has none.
     */
    static Map<String, String> direct(String raw) {
        String t = raw == null ? "" : raw.trim();
        String low = t.toLowerCase(Locale.ROOT);
        if (low.startsWith("type ")) {
            String body = t.substring(5).trim();
            return body.isEmpty() ? null : args("action", "type", "text", body);
        }
        String l = low.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        l = l.replaceFirst("^(?:(?:please|hey|ok|okay|can|could|you) )+", "").replaceFirst("(?: (?:please|now|thanks)|(?<!^reset) pendant)+$", "");
        switch (l) {
            case "scroll up": case "scroll up a bit": return args("action", "scroll", "dy", "5");
            case "scroll up more": return args("action", "scroll", "dy", "10");
            case "scroll down": case "scroll down a bit": return args("action", "scroll", "dy", "-5");
            case "scroll down more": return args("action", "scroll", "dy", "-10");
            case "scroll left": return args("action", "scroll", "dx", "-5", "dy", "0");
            case "scroll right": return args("action", "scroll", "dx", "5", "dy", "0");
            case "move up": case "move cursor up": case "move pointer up": case "cursor up": case "pointer up":
                return args("action", "move", "dx", "0", "dy", "-120");
            case "move down": case "move cursor down": case "move pointer down": case "cursor down": case "pointer down":
                return args("action", "move", "dx", "0", "dy", "120");
            case "move left": case "move cursor left": case "move pointer left": case "cursor left": case "pointer left":
                return args("action", "move", "dx", "-120", "dy", "0");
            case "move right": case "move cursor right": case "move pointer right": case "cursor right": case "pointer right":
                return args("action", "move", "dx", "120", "dy", "0");
            case "click": case "tap": case "click here": case "tap here": case "click it": case "tap it": case "left click":
                return args("action", "click");
            case "swipe up": case "flick up": return args("action", "flick", "dx", "0", "dy", "-300");
            case "swipe down": case "flick down": return args("action", "flick", "dx", "0", "dy", "300");
            case "swipe left": case "flick left": return args("action", "flick", "dx", "-300", "dy", "0");
            case "swipe right": case "flick right": return args("action", "flick", "dx", "300", "dy", "0");
            case "pointer home": case "cursor home": case "move to top left": return args("action", "home");
            case "go home": case "home screen": case "go to home screen": case "go to the home screen": case "press home":
                // Checked on the RedMagic (Android 17): Command+H goes home, Alt+Escape does nothing there.
                return args("action", "key", "text", "cmd+h");
            case "go back": case "press back": return args("action", "key", "text", "esc");
            case "press enter": case "hit enter": case "press return": case "hit return":
                return args("action", "key", "text", "enter");
            case "press escape": case "hit escape": return args("action", "key", "text", "esc");
            case "reset pendant": case "release all inputs": return args("action", "reset");
            default: return null;
        }
    }

    private static Map<String, String> args(String... kv) {
        Map<String, String> m = new java.util.HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    /**
     * The board's name for phones. It also shows up as "CLI ESP32 Agent 020D": that entry is for computers, is no mouse or
     * keyboard, and never answers the app, though it lists the same service (RedMagic, 22 Dec 2026: every command timed out).
     */
    static boolean isBoard(String name) {
        return name != null && (name.startsWith("LocalFrontier") || name.startsWith("ESP32 Agent"));
    }

    /** The board stops typing after 4 seconds: a long text goes in pieces of 16 characters, never splitting a character. */
    static java.util.List<String> pieces(String wire) {
        if (!wire.startsWith("type ")) return java.util.Collections.singletonList(wire);
        java.util.List<String> out = new java.util.ArrayList<>();
        String text = wire.substring(5);
        for (int i = 0; i < text.length(); ) {
            int end = Math.min(i + 16, text.length());
            while (end > i && !cut(text, end)) end--;
            if (end == i) for (end = Math.min(i + 16, text.length()); !cut(text, end); ) end++;   // "a b c d …": one longer piece
            out.add("type " + text.substring(i, end));
            i = end;
        }
        return out;
    }

    /** The board trims each line, so a piece never ends or starts with a space. */
    private static boolean cut(String t, int at) {
        return at == t.length() || t.charAt(at) != ' ' && t.charAt(at - 1) != ' ' && !Character.isHighSurrogate(t.charAt(at - 1));
    }

    static String encodeRequest(int id, String command) {
        return id + " " + command;
    }

    /** The answers in one packet; every other line the board sends is left out. */
    static java.util.List<Reply> replies(String packet) {
        java.util.List<Reply> out = new java.util.ArrayList<>();
        for (String line : packet.split("\n")) {
            Reply r = parseReply(line);
            if (r != null) out.add(r);
        }
        return out;
    }

    static Reply parseReply(String line) {
        if (line == null) return null;
        String t = line.trim();
        if (t.isEmpty()) return null;
        String[] parts = t.split("\\s+", 3);
        if (parts.length < 2) return null;
        int id;
        try {
            id = Integer.parseInt(parts[0]);
        } catch (NumberFormatException e) {
            return null;
        }
        String status = parts[1].toLowerCase(Locale.US);
        String detail = parts.length >= 3 ? parts[2] : "";
        if ("ok".equals(status)) return new Reply(id, true, detail, true);
        if ("err".equals(status)) return new Reply(id, false, detail.isEmpty() ? "pendant error" : detail, true);
        return null;
    }

    private static String arg(Map<String, String> args, String key) {
        if (args == null) return "";
        String v = args.get(key);
        return v == null ? "" : v.trim();
    }

    private static Integer parseInt(String raw, boolean defaultZero) {
        if (raw == null || raw.isEmpty()) return defaultZero ? 0 : null;
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            try {
                return (int) Math.round(Double.parseDouble(raw));
            } catch (NumberFormatException e2) {
                return null;
            }
        }
    }

    private static String clipUtf8(String s, int maxCodePoints, int maxUtf8Bytes) {
        int cpCount = 0;
        int byteCount = 0;
        int idx = 0;
        while (idx < s.length() && cpCount < maxCodePoints) {
            int cp = s.codePointAt(idx);
            int cpBytes = (cp <= 0x7F) ? 1 : (cp <= 0x7FF) ? 2 : (cp <= 0xFFFF) ? 3 : 4;
            if (byteCount + cpBytes > maxUtf8Bytes) break;
            byteCount += cpBytes;
            cpCount++;
            idx += Character.charCount(cp);
        }
        return s.substring(0, idx);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
