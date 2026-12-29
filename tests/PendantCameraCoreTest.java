package com.thinkoff.tensorfold;

import com.thinkoff.tensorfold.PendantCameraCore.Assembler;
import com.thinkoff.tensorfold.PendantCameraCore.Do;
import com.thinkoff.tensorfold.PendantCameraCore.Session;
import com.thinkoff.tensorfold.PendantCameraCore.Step;

import java.util.Arrays;
import java.util.List;

public class PendantCameraCoreTest {
    static int n;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("PendantCameraCoreTest failed at #" + (n + 1));
        n++;
    }

    /** Not a real picture: the right first and last bytes with a pattern between them. */
    static byte[] jpeg(int size, int seed) {
        byte[] b = new byte[size];
        for (int i = 0; i < size; i++) b[i] = (byte) (i * 31 + seed);
        b[0] = (byte) 0xFF;
        b[1] = (byte) 0xD8;
        b[size - 2] = (byte) 0xFF;
        b[size - 1] = (byte) 0xD9;
        return b;
    }

    /** Every chunk in; the picture that came out last, or null. */
    static byte[] feed(Assembler a, List<byte[]> chunks) {
        byte[] out = null;
        for (byte[] c : chunks) {
            byte[] j = a.add(c);
            if (j != null) out = j;
        }
        return out;
    }

    static byte[] chunk(int seq, int flags, int... payload) {
        byte[] c = new byte[3 + payload.length];
        c[0] = (byte) seq;
        c[1] = (byte) (seq >> 8);
        c[2] = (byte) flags;
        for (int i = 0; i < payload.length; i++) c[3 + i] = (byte) payload[i];
        return c;
    }

    static void pictures() {
        // The bytes on the air: seq and time little-endian, START 1, END 2, IDR 4 always.
        List<byte[]> two = PendantCameraCore.split(jpeg(10, 1), 0x1234, 0xFEDCBA98L, 12);
        check(two.size() == 2 && two.get(0)[0] == 0x34 && two.get(0)[1] == 0x12 && two.get(0)[2] == 5);
        check(two.get(0)[3] == (byte) 0x98 && two.get(0)[6] == (byte) 0xFE && two.get(0)[7] == (byte) 0xFF && two.get(0)[8] == (byte) 0xD8);
        check(two.get(1)[0] == 0x35 && two.get(1)[2] == 6 && two.get(1).length == 5);

        // Whole pictures of any size, in small and large packets, and the seq running over 65535.
        for (int payload : new int[] {17, 241, 509}) for (int size : new int[] {4, 13, 505, 506, 18_000, 200_000}) {
            Assembler a = new Assembler();
            byte[] one = jpeg(size, 3), next = jpeg(size, 4);
            List<byte[]> first = PendantCameraCore.split(one, 65530, 77, payload);
            check(Arrays.equals(one, feed(a, first)) && a.boardMs() == 77);
            check(Arrays.equals(next, feed(a, PendantCameraCore.split(next, 65530 + first.size(), 0xFFFFFFFFL, payload))));
            check(a.boardMs() == 0xFFFFFFFFL && a.pictures() == 2 && a.dropped() == 0 && a.gaps() == 0);
        }
        check(PendantCameraCore.split(jpeg(13, 0), 0, 0, 17).size() == 1);   // START and END in one chunk

        // One lost chunk loses one picture; the next one is whole again.
        Assembler a = new Assembler();
        List<byte[]> p = PendantCameraCore.split(jpeg(2000, 5), 0, 1, 241);
        for (int i = 0; i < p.size(); i++) if (i != 3) check(a.add(p.get(i)) == null);
        check(a.gaps() == 1 && a.dropped() == 1 && a.pictures() == 0);
        check(feed(a, PendantCameraCore.split(jpeg(2000, 6), p.size(), 2, 241)) != null && a.pictures() == 1 && a.gaps() == 1);

        // The lost chunk was the END, or the START: the picture after it still comes.
        a = new Assembler();
        feed(a, p.subList(0, p.size() - 1));
        check(feed(a, PendantCameraCore.split(jpeg(900, 7), p.size(), 2, 241)) != null && a.gaps() == 1 && a.dropped() == 1);
        a = new Assembler();
        check(feed(a, p.subList(1, p.size())) == null && a.dropped() == 0 && a.gaps() == 0);   // joined in the middle
        check(feed(a, PendantCameraCore.split(jpeg(900, 7), p.size(), 2, 241)) != null);

        // A START before the END, with no gap: the board gave the older picture up.
        a = new Assembler();
        feed(a, p.subList(0, 4));
        byte[] newer = jpeg(900, 8);
        check(Arrays.equals(newer, feed(a, PendantCameraCore.split(newer, 4, 2, 241))) && a.dropped() == 1 && a.gaps() == 0);

        // The same chunk twice is a broken row too.
        a = new Assembler();
        a.add(p.get(0));
        a.add(p.get(1));
        a.add(p.get(1));
        check(feed(a, p.subList(2, p.size())) == null && a.gaps() == 1);

        // Too large, no JPEG start, no JPEG end, too short.
        a = new Assembler();
        check(feed(a, PendantCameraCore.split(jpeg(200_001, 9), 0, 0, 509)) == null && a.dropped() == 1);
        byte[] noStart = jpeg(600, 1), noEnd = jpeg(600, 1);
        noStart[1] = 0;
        noEnd[599] = 0;
        a = new Assembler();
        check(feed(a, PendantCameraCore.split(noStart, 0, 0, 241)) == null && a.dropped() == 1);
        check(feed(a, PendantCameraCore.split(noEnd, 3, 0, 241)) == null && a.dropped() == 2 && a.gaps() == 0);
        check(a.add(chunk(6, 7, 0, 0, 0, 0, 0xFF, 0xD8)) == null && a.dropped() == 3);
        check(a.add(chunk(7, 7, 1, 2)) == null && a.add(chunk(8, 6, 0xFF, 0xD9)) == null && a.pictures() == 0);

        // Scraps and the board's sound chunks (their own seq) change nothing.
        a = new Assembler();
        a.add(p.get(0));
        check(a.add(null) == null && a.add(new byte[2]) == null && a.add(chunk(999, 0xC0, 1, 2, 3)) == null);
        check(feed(a, p.subList(1, p.size())) != null && a.gaps() == 0 && a.dropped() == 0);
    }

    static void rate() {
        PendantCameraCore.Rate r = new PendantCameraCore.Rate();
        check(r.value(500) == 0);
        for (int t = 1000; t < 6000; t += 125) r.add(t);
        check(Math.abs(r.value(6000) - 8f) < 0.4f && r.text(6000).endsWith(" pictures a second"));
        check(r.value(9000) == 0 && "0.0 pictures a second".equals(r.text(9000)));
    }

    static final String ON = "{\"cam\":\"on\",\"mode\":\"camera\"}";

    static void start() {
        // Not connected, normal mode: connect, ask, the board restarts, connect again, ask again, live.
        Session s = new Session();
        check(!s.running() && !s.mayRestart() && s.tick(0) == Do.NOTHING && s.end(null) == Do.NOTHING);
        check(s.start(false, 0) == Do.CONNECT && s.step() == Step.LOOKING && s.line().equals("Looking for the pendant…"));
        check(!s.mayRestart() && s.linked(3000) == Do.CAM_ON && s.step() == Step.ASKING && s.mayRestart());
        check(s.answered(true, "restart", 3100) == Do.NOTHING && s.step() == Step.SWITCHING);
        check(s.line().equals("The pendant is switching to its camera (a few seconds)…"));
        check(s.lost(3600) == Do.CONNECT && s.lost(5000) == Do.CONNECT && s.step() == Step.SWITCHING);
        check(s.linked(8000) == Do.CAM_ON && s.line().equals(PendantCameraCore.SWITCHING));
        check(s.answered(true, ON, 8200) == Do.WATCH && s.step() == Step.LIVE && s.line().equals("Live"));
        // Live as long as pictures come.
        check(s.tick(16_000) == Do.NOTHING);
        s.picture(16_000);
        check(s.tick(24_000) == Do.NOTHING && s.tick(24_001) == Do.END && !s.running());
        check(s.line().equals("The picture stopped. Tap Start to try again.") && s.mayRestart());

        // Already in the camera mode (Start again within 20 seconds): live at once. Spaces in the answer do not matter.
        check(s.start(true, 100) == Do.CAM_ON && s.answered(true, "{ \"cam\": \"on\", \"mode\": \"camera\" }", 200) == Do.WATCH);
        check(s.lost(300) == Do.END && s.line().equals(PendantCameraCore.STOPPED));
        // The user's own Stop leaves no line.
        s.start(true, 100);
        check(s.end(null) == Do.END && s.line().isEmpty() && s.answered(true, ON, 200) == Do.NOTHING && s.lost(300) == Do.NOTHING);

        // The restart was faster than its answer: the board is in the camera mode when it comes back.
        s = new Session();
        s.start(true, 0);
        check(s.lost(400) == Do.CONNECT && s.step() == Step.SWITCHING && s.noAnswer() == Do.NOTHING);
        check(s.linked(5000) == Do.CAM_ON && s.answered(true, ON, 5100) == Do.WATCH);

        // Start again while the board restarts back to its normal mode: it is asked again, and restarts into the camera mode.
        s = new Session();
        s.start(true, 0);
        check(s.lost(3000) == Do.CONNECT && s.mayRestart() && s.linked(8000) == Do.CAM_ON);
        check(s.answered(true, "restart", 8100) == Do.NOTHING && s.step() == Step.SWITCHING && s.line().equals(PendantCameraCore.SWITCHING));
        check(s.lost(8500) == Do.CONNECT && s.tick(28_100) == Do.NOTHING && s.linked(28_100) == Do.CAM_ON);
        check(s.answered(true, ON, 28_200) == Do.WATCH && s.step() == Step.LIVE);
        // The board said "restart", did it, and says it again: never a restart after a restart.
        s.start(true, 0);
        s.answered(true, "restart", 10);
        s.lost(300);
        s.linked(4000);
        check(s.answered(true, "restart", 4100) == Do.END && s.line().equals(PendantCameraCore.STOPPED));
        // Links lost again and again while asking do not move the limit on.
        s.start(true, 0);
        s.lost(1000);
        s.linked(2000);
        check(s.lost(9000) == Do.CONNECT && s.tick(21_000) == Do.NOTHING && s.tick(21_001) == Do.END);
        // Lost before the answer, then no camera: the board may be in its camera mode, so it still gets "cam off".
        s.start(true, 0);
        s.lost(400);
        s.linked(4000);
        check(s.answered(false, "no camera", 4100) == Do.END && s.mayRestart());

        // Old software, no camera.
        s.start(true, 0);
        check(s.answered(false, "unknown command cam", 10) == Do.END && s.line().equals("The pendant's camera needs new software on the pendant") && !s.mayRestart());
        s.start(true, 0);
        s.answered(true, "restart", 10);
        s.lost(300);
        s.linked(4000);
        check(s.answered(false, "no camera", 4100) == Do.END && s.line().equals("No camera found on this pendant") && s.mayRestart());
        s.start(true, 0);
        check(s.answered(true, "{\"cam\":\"none\",\"mode\":\"normal\"}", 10) == Do.END && s.line().equals(PendantCameraCore.NO_CAMERA));

        // The view is closed: its last line is not shown when it opens again. A running session keeps its line.
        s.start(true, 0);
        s.forget();
        check(s.line().equals(PendantCameraCore.LOOKING));
        s.answered(true, "{\"cam\":\"none\",\"mode\":\"normal\"}", 10);
        s.forget();
        check(s.line().isEmpty() && !s.running());

        // Limits: not found, not back after the restart, no answer at all.
        s.start(false, 0);
        check(s.tick(20_000) == Do.NOTHING && s.tick(20_001) == Do.END && s.line().startsWith("Board not found."));
        s.start(false, 0);
        s.waitMore(30_000);   // the pairing question stood open
        check(s.tick(50_000) == Do.NOTHING && s.linked(50_000) == Do.CAM_ON);
        check(s.answered(true, "restart", 50_100) == Do.NOTHING && s.tick(70_100) == Do.NOTHING && s.tick(70_101) == Do.END);
        check(s.line().equals(PendantCameraCore.STOPPED));
        s.start(false, 0);
        s.linked(19_000);
        check(s.noAnswer() == Do.CAM_ON && s.tick(29_000) == Do.NOTHING && s.tick(29_001) == Do.END);
    }

    static void replies() {
        PendantHIDCore.Reply r = PendantHIDCore.parseReply("7 ok " + ON);
        check(r.fromBoard && r.ok && r.detail.equals(ON));
        check(PendantHIDCore.parseReply("8 err no camera").fromBoard && !new PendantHIDCore.Reply(9, false, "not sent").fromBoard);
        check("6e400001-a9e8-4b1b-9c39-6d6f8a3c0004".equals(PendantHIDCore.VIDEO_UUID.toString()));
    }

    public static void main(String[] args) {
        pictures();
        rate();
        start();
        replies();
        System.out.println("PendantCameraCoreTest: " + n + " checks ok");
    }
}
