package com.thinkoff.tensorfold;

import com.google.zxing.common.BitMatrix;

import java.util.Arrays;

/**
 * JVM test for {@link QrCodec}: verifies encoding {@link FaceLinkSecure#qrText} into a QR BitMatrix,
 * rendering it into a synthetic Y-plane camera frame (both full-frame and centered crop), and decoding it back
 * to the exact 16-byte QR secret.
 */
public final class QrCodecTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    public static void main(String[] args) throws Exception {
        byte[] secret = FaceLinkSecure.random(FaceLinkSecure.QR_BYTES);
        String text = FaceLinkSecure.qrText(secret);
        check(text.startsWith("lfpair1:"), "qrText starts with lfpair1:");

        // 1. Full-frame encode -> luma -> decode round-trip
        int size = 256;
        BitMatrix matrix = QrCodec.encode(text, size);
        int w = matrix.getWidth(), h = matrix.getHeight();
        byte[] luma = new byte[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                luma[y * w + x] = matrix.get(x, y) ? (byte) 16 : (byte) 240;
            }
        }
        String decoded = QrCodec.decodeLuma(luma, w, h);
        check(text.equals(decoded), "full-frame QR round-trip matched");
        byte[] back = FaceLinkSecure.qrSecret(decoded);
        check(Arrays.equals(secret, back), "decoded QR secret bytes matched");

        // 2. Centered QR inside a larger 640x480 camera frame
        int fw = 640, fh = 480;
        byte[] frame = new byte[fw * fh];
        Arrays.fill(frame, (byte) 220);
        int ox = (fw - w) / 2, oy = (fh - h) / 2;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                frame[(oy + y) * fw + (ox + x)] = matrix.get(x, y) ? (byte) 20 : (byte) 245;
            }
        }
        String decodedFrame = QrCodec.decodeLuma(frame, fw, fh);
        check(text.equals(decodedFrame), "640x480 camera frame QR round-trip matched");

        // 3. Blank frame returns null
        byte[] blank = new byte[320 * 240];
        Arrays.fill(blank, (byte) 128);
        check(QrCodec.decodeLuma(blank, 320, 240) == null, "blank frame returns null");

        System.out.println("QrCodecTest: ALL " + passed + " CHECKS PASSED");
    }
}
