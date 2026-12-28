package com.thinkoff.tensorfold;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.NotFoundException;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.util.EnumMap;
import java.util.Map;

/**
 * Pure-Java QR code encoding and luminance decoding backed by zxing-core (Apache License 2.0).
 * No Android framework imports so JVM unit tests can exercise the full encode/decode round-trip.
 */
final class QrCodec {
    private QrCodec() {}

    /** Encodes {@code text} as a QR {@link BitMatrix} with Medium error correction (matching iPhone's "M"). */
    static BitMatrix encode(String text, int sizePx) throws WriterException {
        if (text == null || text.isEmpty()) throw new IllegalArgumentException("QR text is empty");
        int s = Math.max(1, sizePx);
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.MARGIN, 1);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        return new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, s, s, hints);
    }

    /**
     * Decodes a QR code from an 8-bit grayscale/Y-plane buffer ({@code width * height} bytes, tightly packed).
     * Returns the decoded text, or {@code null} if no QR code was found.
     */
    static String decodeLuma(byte[] yPlane, int width, int height) {
        if (yPlane == null || width <= 0 || height <= 0 || yPlane.length < width * height) return null;
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        QRCodeReader reader = new QRCodeReader();

        String direct = tryDecode(reader, new PlanarYUVLuminanceSource(
                yPlane, width, height, 0, 0, width, height, false), hints);
        if (direct != null) return direct;

        // Also check the central 70% crop for smaller QR codes held further from the lens.
        int cw = (width * 7) / 10;
        int ch = (height * 7) / 10;
        int left = (width - cw) / 2;
        int top = (height - ch) / 2;
        if (cw >= 64 && ch >= 64) {
            return tryDecode(reader, new PlanarYUVLuminanceSource(
                    yPlane, width, height, left, top, cw, ch, false), hints);
        }
        return null;
    }

    private static String tryDecode(QRCodeReader reader, LuminanceSource source, Map<DecodeHintType, Object> hints) {
        try {
            Result res = reader.decode(new BinaryBitmap(new HybridBinarizer(source)), hints);
            return res != null ? res.getText() : null;
        } catch (NotFoundException e) {
            return null;
        } catch (ReaderException e) {
            return null;
        } finally {
            reader.reset();
        }
    }
}
