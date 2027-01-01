package com.thinkoff.tensorfold;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java rules for UI-TARS visual fallback grounding in the Control edition:
 * - Privacy guard: refuses any screenshot on sensitive apps (banking, messaging, payments, security settings)
 *   or whenever a password field is on screen.
 * - Memory guard: checks available RAM before loading UI-TARS alongside Qwen4.
 * - Sparse-screen detector: hints visual fallback only when the accessibility text tree is empty or nearly empty.
 * - Coordinate parser: parses UI-TARS normalized 0..1000 (x, y) coordinates into clamped screen pixels.
 */
final class VisionGroundingCore {
    /** Minimum free RAM (MB) before loading UI-TARS Q4_K_M (~1.0 GB) + Q8_0 mmproj (~677 MB). */
    static final int MIN_FREE_MB_Q8 = 2200;
    /** Minimum free RAM (MB) if only F16 mmproj (~1.27 GB) is present. */
    static final int MIN_FREE_MB_F16 = 2800;
    /** Screens with fewer than this many labeled interactive nodes trigger the vision-fallback hint. */
    static final int SPARSE_LABEL_THRESHOLD = 3;

    private static final Pattern BOX_POINT = Pattern.compile("\\(\\s*(\\d{1,4})\\s*,\\s*(\\d{1,4})\\s*\\)");

    private VisionGroundingCore() {}

    /**
     * Returns a human-readable refusal reason if taking a screenshot of {@code dump} is forbidden
     * (sensitive app, security settings, or any password field present), or {@code null} when allowed.
     */
    static String screenshotRefusal(ScreenDump dump) {
        if (dump == null) return "call read_screen first before using visual tap";
        if (SensitiveAction.sensitivePackage(dump.pkg)) {
            return "screenshots are blocked in " + dump.pkg + " (sensitive app)";
        }
        if (SensitiveAction.isSettings(dump.pkg)) {
            String sec = SensitiveAction.match(dump.title == null ? "" : dump.title, SensitiveAction.SECURITY_WORDS);
            if (sec == null) sec = SensitiveAction.match(dump.allText == null ? "" : dump.allText, SensitiveAction.SECURITY_WORDS);
            if (sec != null) {
                return "screenshots are blocked on security settings (\"" + sec + "\")";
            }
        }
        if (dump.ids != null) {
            for (ScreenNode n : dump.ids) {
                if (n != null && n.password) {
                    return "screenshots are blocked while a password field is on screen";
                }
            }
        }
        if (dump.text != null && dump.text.contains("password field")) {
            return "screenshots are blocked while a password field is on screen";
        }
        return null;
    }

    /** True when the accessibility tree is sparse enough that visual fallback is worth hinting. */
    static boolean shouldHintVision(ScreenDump dump) {
        if (dump == null || screenshotRefusal(dump) != null) return false;
        int labeled = 0;
        if (dump.ids != null) {
            for (ScreenNode n : dump.ids) {
                if (n == null || !n.enabled) continue;
                String lbl = n.shown.isEmpty() ? n.ownLabel() : n.shown;
                if (!lbl.trim().isEmpty()) labeled++;
            }
        }
        return labeled < SPARSE_LABEL_THRESHOLD;
    }

    /** Returns a refusal reason if free memory is too low to load UI-TARS safely, else null. */
    static String memoryRefusal(long freeMb, boolean usesQ8Mmproj) {
        int needed = usesQ8Mmproj ? MIN_FREE_MB_Q8 : MIN_FREE_MB_F16;
        if (freeMb < needed) {
            return String.format(Locale.ROOT,
                    "not enough free memory to load UI-TARS (%d MB free, need at least %d MB)", freeMb, needed);
        }
        return null;
    }

    /** Builds a single-target grounding prompt for UI-TARS-2B-SFT. */
    static String buildGroundingPrompt(String target) {
        String clean = target == null ? "" : target.replace('\n', ' ').replace('\r', ' ').trim();
        if (clean.length() > 120) clean = clean.substring(0, 120).trim();
        return "Tap " + clean + ". Output only (x, y) on a 0-1000 scale.";
    }

    /**
     * Parses the first {@code (x, y)} coordinate pair on a 0..1000 normalized scale from UI-TARS output
     * and converts it to clamped pixel coordinates {@code [px, py]} for a screen of {@code screenW x screenH}.
     * Returns {@code null} if no valid coordinates are found.
     */
    static int[] parsePoint(String raw, int screenW, int screenH) {
        if (raw == null || raw.isEmpty() || raw.startsWith("ERROR:") || screenW <= 0 || screenH <= 0) return null;
        Matcher m = BOX_POINT.matcher(raw);
        if (!m.find()) return null;
        int nx, ny;
        try {
            nx = Integer.parseInt(m.group(1));
            ny = Integer.parseInt(m.group(2));
        } catch (NumberFormatException e) {
            return null;
        }
        if (nx < 0 || nx > 1000 || ny < 0 || ny > 1000) return null;
        int px = Math.max(0, Math.min(screenW - 1, Math.round((nx / 1000f) * screenW)));
        int py = Math.max(0, Math.min(screenH - 1, Math.round((ny / 1000f) * screenH)));
        return new int[]{px, py};
    }

    static final class TapCheck {
        enum Kind { DO, CONFIRM, REFUSE }

        final Kind kind;
        final String reason;
        final ScreenNode hit;

        TapCheck(Kind kind, String reason, ScreenNode hit) {
            this.kind = kind;
            this.reason = reason == null ? "" : reason;
            this.hit = hit;
        }
    }

    /** Finds the smallest-area enabled node in {@code dump} whose screen bounds contain {@code (x, y)}, or null. */
    static ScreenNode findNodeAt(ScreenDump dump, int x, int y) {
        if (dump == null || dump.ids == null) return null;
        ScreenNode best = null;
        long bestArea = Long.MAX_VALUE;
        for (ScreenNode n : dump.ids) {
            if (n == null || !n.enabled) continue;
            if (x >= n.left && x <= n.right && y >= n.top && y <= n.bottom) {
                long area = (long) Math.max(1, n.right - n.left) * Math.max(1, n.bottom - n.top);
                if (area < bestArea) {
                    bestArea = area;
                    best = n;
                }
            }
        }
        return best;
    }

    /**
     * Post-inference safety gate before tapping {@code (x, y)}:
     * 1. Stop check: if {@code stopped}, refuse with "Stopped".
     * 2. Screen stability: if app or screen text changed since the screenshot, refuse.
     * 3. Hit-node check: inspect the node under (x, y) with SensitiveAction (password -> refuse,
     *    sensitive -> confirm card). If no node sits there, refuse when target names an action/security word.
     */
    static TapCheck verifyPostInference(
            boolean stopped,
            ScreenDump before,
            ScreenDump after,
            int x,
            int y,
            String target) {
        if (stopped) return new TapCheck(TapCheck.Kind.REFUSE, "Stopped", null);
        if (before == null || after == null) {
            return new TapCheck(TapCheck.Kind.REFUSE, "the screen changed, read it again", null);
        }
        String blocked = screenshotRefusal(after);
        if (blocked != null) return new TapCheck(TapCheck.Kind.REFUSE, blocked, null);
        if (!before.pkg.equals(after.pkg) || !before.text.equals(after.text)) {
            return new TapCheck(TapCheck.Kind.REFUSE, "the screen changed, read it again", null);
        }
        ScreenNode hit = findNodeAt(after, x, y);
        if (hit != null) {
            if (hit.password) {
                return new TapCheck(TapCheck.Kind.REFUSE, "that point is a password field", hit);
            }
            SensitiveAction.Verdict v = SensitiveAction.check("tap", hit, after.pkg, after.title, after.allText);
            if (v.confirm) {
                return new TapCheck(TapCheck.Kind.CONFIRM, v.reason, hit);
            }
            if (!SensitiveAction.pressed(hit, "tap").clickable) {
                return new TapCheck(TapCheck.Kind.CONFIRM, "nothing at that point says what a tap does", hit);
            }
            return new TapCheck(TapCheck.Kind.DO, "", hit);
        }
        // No accessibility node at (x, y): refuse if target names a sensitive action or security setting.
        String t = target == null ? "" : target;
        String act = SensitiveAction.match(t, SensitiveAction.ACTION_WORDS);
        if (act != null) {
            return new TapCheck(TapCheck.Kind.REFUSE, "no control at that point and target says \"" + act + "\"", null);
        }
        String sec = SensitiveAction.match(t, SensitiveAction.SECURITY_WORDS);
        if (sec != null) {
            return new TapCheck(TapCheck.Kind.REFUSE, "no control at that point and target says \"" + sec + "\"", null);
        }
        return new TapCheck(TapCheck.Kind.DO, "", null);
    }
}
