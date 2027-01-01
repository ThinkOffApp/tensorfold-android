package com.thinkoff.tensorfold;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * A JPEG without what else is written into it: the place where it was taken, the camera, the time, comments, a small
 * preview, and what some phones put after the picture (a short film). The picture itself is copied byte for byte. What
 * stays is which way up it is, and its colors. Only bytes, no Android; see RoomPhotoCoreTest.
 */
final class RoomPhotoCore {
    private RoomPhotoCore() {}

    static boolean isJpeg(byte[] first) {
        return first.length >= 3 && (first[0] & 0xFF) == 0xFF && (first[1] & 0xFF) == 0xD8 && (first[2] & 0xFF) == 0xFF;
    }

    /** How many of a file's first bytes {@link #kind} looks at. */
    static final int FIRST = 12;

    /** The type of a picture that can say where it was taken, by its first bytes; null for every other file. */
    static String kind(byte[] first) {
        if (isJpeg(first)) return "image/jpeg";
        String s = new String(first, StandardCharsets.ISO_8859_1);
        if (s.startsWith("\u0089PNG\r\n")) return "image/png";
        if (s.startsWith("II*\0") || s.startsWith("MM\0*")) return "image/tiff";   // also most cameras' raw files
        if (s.startsWith("RIFF") && s.startsWith("WEBP", 8)) return "image/webp";
        if (!s.startsWith("ftyp", 4)) return null;
        String brand = s.substring(8);
        if (brand.matches("avi[fs]")) return "image/avif";
        return brand.matches("he[iv][cxms]|m[is]f1") ? "image/heic" : null;
    }

    /** Throws when it is not a JPEG that can be followed to its picture. */
    static void clean(InputStream from, OutputStream to) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(from, 1 << 16));
        OutputStream out = new BufferedOutputStream(to, 1 << 16);
        if (in.readUnsignedShort() != 0xFFD8) throw new IOException("not a JPEG");
        out.write(0xFF);
        out.write(0xD8);
        boolean turned = false;
        int mark = next(in);
        while (mark != 0xD9) {
            if (mark == 0x01 || mark >= 0xD0 && mark <= 0xD8) throw new IOException("mark out of place");
            int size = in.readUnsignedShort() - 2;
            if (size < 0) throw new IOException("bad length");
            byte[] part = new byte[size];
            in.readFully(part);
            if (mark == 0xE1 && !turned && starts(part, "Exif\0")) {
                int way = orientation(part);
                if (way > 1) {
                    write(out, 0xE1, exif(way));
                    turned = true;
                }
            }
            if (stays(mark, part)) write(out, mark, part);
            if (mark != 0xDA) {
                mark = next(in);
                continue;
            }
            mark = picture(in, out);
            if (mark < 0) break;   // cut off in the picture: what is there can still be shown
        }
        out.write(0xFF);
        out.write(0xD9);
        out.flush();
    }

    /** Of the parts for programs (APP0 to APP15) and the comment: JFIF, the color profile and Adobe's color mark. */
    private static boolean stays(int mark, byte[] part) {
        if (mark == 0xFE) return false;
        if (mark < 0xE0 || mark > 0xEF) return true;
        return mark == 0xE0 && starts(part, "JFIF\0") || mark == 0xE2 && starts(part, "ICC_PROFILE\0") || mark == 0xEE && starts(part, "Adobe");
    }

    /** Copies the picture's own bytes up to the next mark and gives that; -1 at the end of the file. */
    private static int picture(InputStream in, OutputStream out) throws IOException {
        for (int b; (b = in.read()) >= 0; ) {
            if (b != 0xFF) {
                out.write(b);
                continue;
            }
            int m = in.read();
            while (m == 0xFF) m = in.read();
            if (m < 0) return -1;
            if (m != 0 && (m < 0xD0 || m > 0xD7)) return m;
            out.write(0xFF);
            out.write(m);
        }
        return -1;
    }

    private static int next(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != 0xFF) throw new IOException("no mark");
        int m = 0xFF;
        while (m == 0xFF) m = in.readUnsignedByte();
        return m;
    }

    private static void write(OutputStream out, int mark, byte[] part) throws IOException {
        out.write(0xFF);
        out.write(mark);
        out.write((part.length + 2) >> 8);
        out.write((part.length + 2) & 0xFF);
        out.write(part);
    }

    private static boolean starts(byte[] part, String with) {
        byte[] w = with.getBytes(StandardCharsets.US_ASCII);
        if (part.length < w.length) return false;
        for (int i = 0; i < w.length; i++) if (part[i] != w[i]) return false;
        return true;
    }

    /** Which way up, 1 to 8; 1 (as it is) when the camera did not say. */
    private static int orientation(byte[] exif) {
        try {
            int t = 6;
            boolean little = exif[t] == 'I';
            int at = t + (int) number(exif, t + 4, 4, little), n = (int) number(exif, at, 2, little);
            for (int i = 0; i < n; i++) {
                int e = at + 2 + 12 * i;
                if (number(exif, e, 2, little) != 0x0112) continue;
                int way = (int) number(exif, e + 8, 2, little);
                return way >= 1 && way <= 8 ? way : 1;
            }
        } catch (ArrayIndexOutOfBoundsException ignored) {
        }
        return 1;
    }

    private static long number(byte[] b, int at, int bytes, boolean little) {
        long v = 0;
        for (int i = 0; i < bytes; i++) v = v << 8 | b[little ? at + bytes - 1 - i : at + i] & 0xFF;
        return v;
    }

    /** The smallest one: only which way up. */
    private static byte[] exif(int way) {
        return new byte[]{'E', 'x', 'i', 'f', 0, 0, 'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) way, 0, 0, 0, 0, 0, 0};
    }
}
