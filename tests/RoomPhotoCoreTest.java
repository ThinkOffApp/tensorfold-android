package com.thinkoff.tensorfold;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import javax.imageio.ImageIO;

/** A picture leaves the phone without the place where it was taken, and looks the same. */
public final class RoomPhotoCoreTest {
    private static int passed = 0;

    private static void check(boolean cond, String what) {
        if (!cond) throw new AssertionError("FAIL: " + what);
        passed++;
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        BufferedImage picture = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 48; y++) for (int x = 0; x < 64; x++) picture.setRGB(x, y, x * 4 << 16 | y * 5 << 8 | (x * y & 255));
        ByteArrayOutputStream made = new ByteArrayOutputStream();
        check(ImageIO.write(picture, "jpg", made), "a JPEG to begin with");
        byte[] plain = made.toByteArray();

        for (boolean little : new boolean[]{true, false}) {
            byte[] exif = exif(little, 6);
            byte[] photo = join(new byte[]{(byte) 0xFF, (byte) 0xD8}, part(0xE1, exif),
                    part(0xE1, ascii("http://ns.adobe.com/xap/1.0/\0<x exif:GPSLatitude=\"12,34.5N\"/>")),
                    part(0xED, ascii("Photoshop 3.0\0City: Teatown")), part(0xE2, ascii("MPF\0more pictures")),
                    part(0xE2, ascii("ICC_PROFILE\0\1\1colors")), part(0xFE, ascii("taken in Teatown")),
                    java.util.Arrays.copyOfRange(plain, 2, plain.length), ascii("\0\0ftypmp42 a short film, +12.34-056.78/"));
            check(has(photo, "Teatown") && has(photo, "+12.34") && has(photo, "GPSDATE"), "the test photo says where it was taken");
            byte[] clean = clean(photo);
            for (String told : new String[]{"Teatown", "+12.34", "GPS", "GPSDATE", "PhoneMaker", "MPF"}) check(!has(clean, told), told + " is gone");
            check(has(clean, "ICC_PROFILE"), "the colors stay");
            check(find(clean, new byte[]{1, 0x12, 0, 3, 0, 0, 0, 1, 0, 6}) > 0, "it stays the right way up");
            check(same(plain, clean), "the picture is the same");
            check(java.util.Arrays.equals(clean(clean), clean), "nothing left to take away");
        }

        byte[] straight = clean(join(new byte[]{(byte) 0xFF, (byte) 0xD8}, part(0xE1, exif(true, 1)), java.util.Arrays.copyOfRange(plain, 2, plain.length)));
        check(!has(straight, "Exif"), "nothing is written when it is upright already");
        check(!has(clean(join(new byte[]{(byte) 0xFF, (byte) 0xD8}, part(0xE1, ascii("Exif\0\0II*\0\u007f\u007f\u007f\u007f")),
                java.util.Arrays.copyOfRange(plain, 2, plain.length))), "Exif"), "a broken note does no harm");
        check(same(plain, clean(java.util.Arrays.copyOf(plain, plain.length - 2))), "a missing end is put back");

        javax.imageio.ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
        javax.imageio.ImageWriteParam steps = w.getDefaultWriteParam();
        steps.setProgressiveMode(javax.imageio.ImageWriteParam.MODE_DEFAULT);
        ByteArrayOutputStream several = new ByteArrayOutputStream();
        w.setOutput(ImageIO.createImageOutputStream(several));
        w.write(null, new javax.imageio.IIOImage(picture, null, null), steps);
        ((javax.imageio.stream.ImageOutputStream) w.getOutput()).flush();
        byte[] scans = several.toByteArray();
        check(scans.length > 500 && same(scans, clean(scans)), "a picture in several passes");

        check(RoomPhotoCore.isJpeg(plain) && !RoomPhotoCore.isJpeg(ascii("\u0089PNG")) && !RoomPhotoCore.isJpeg(new byte[1]), "knows a JPEG");
        String[][] kinds = {{"\u0089PNG\r\n\u001a\n\0\0\0\r", "image/png"}, {"II*\0\b\0\0\0\0\0\0\0", "image/tiff"}, {"MM\0*\0\0\0\b\0\0\0\0", "image/tiff"},
                {"RIFF\1\2\3\4WEBP", "image/webp"}, {"RIFF\1\2\3\4WAVE", null}, {"\0\0\0\u0018ftypheic", "image/heic"}, {"\0\0\0\u0018ftypmif1", "image/heic"},
                {"\0\0\0\u0018ftypavif", "image/avif"}, {"\0\0\0\u0018ftypmp42", null}, {"%PDF-1.7\n123", null}, {"Hello there!", null}, {"II", null}, {"", null}};
        check("image/jpeg".equals(RoomPhotoCore.kind(java.util.Arrays.copyOf(plain, RoomPhotoCore.FIRST))) && "image/jpeg".equals(RoomPhotoCore.kind(java.util.Arrays.copyOf(plain, 3))),
                "a JPEG without a name or type");
        for (String[] k : kinds) {
            String got = RoomPhotoCore.kind(k[0].getBytes(StandardCharsets.ISO_8859_1));
            check(java.util.Objects.equals(k[1], got), "by its first bytes: " + k[1] + ", got " + got);
        }
        for (byte[] bad : new byte[][]{ascii("PNG picture"), java.util.Arrays.copyOf(plain, 30), join(new byte[]{(byte) 0xFF, (byte) 0xD8}, ascii("no mark here"))}) {
            boolean refused = false;
            try { clean(bad); } catch (IOException e) { refused = true; }
            check(refused, "what cannot be followed is refused");
        }
        System.out.println("RoomPhotoCoreTest: " + passed + "/" + passed + " checks passed");
    }

    private static byte[] clean(byte[] photo) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RoomPhotoCore.clean(new ByteArrayInputStream(photo), out);
        return out.toByteArray();
    }

    /** The camera's maker, which way up, and a list of places with one date in it. */
    private static byte[] exif(boolean little, int way) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(120).order(little ? java.nio.ByteOrder.LITTLE_ENDIAN : java.nio.ByteOrder.BIG_ENDIAN);
        b.put(ascii(little ? "II" : "MM")).putShort((short) 42).putInt(8).putShort((short) 3);
        b.putShort((short) 0x010F).putShort((short) 2).putInt(11).putInt(50);
        b.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) way).putShort((short) 0);
        b.putShort((short) 0x8825).putShort((short) 4).putInt(1).putInt(70).putInt(0);
        b.position(50);
        b.put(ascii("PhoneMaker\0")).position(70);
        b.putShort((short) 1).putShort((short) 0x1D).putShort((short) 2).putInt(11).putInt(90).putInt(0).position(90);
        b.put(ascii("GPSDATE 29\0"));
        return join(ascii("Exif\0\0"), b.array());
    }

    private static byte[] part(int mark, byte[] what) {
        return join(new byte[]{(byte) 0xFF, (byte) mark, (byte) (what.length + 2 >> 8), (byte) (what.length + 2)}, what);
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] p : parts) all.write(p, 0, p.length);
        return all.toByteArray();
    }

    private static boolean has(byte[] in, String what) { return find(in, ascii(what)) >= 0; }

    private static int find(byte[] in, byte[] what) {
        for (int i = 0; i + what.length <= in.length; i++) {
            int j = 0;
            while (j < what.length && in[i + j] == what[j]) j++;
            if (j == what.length) return i;
        }
        return -1;
    }

    private static boolean same(byte[] a, byte[] b) throws IOException {
        BufferedImage x = ImageIO.read(new ByteArrayInputStream(a)), y = ImageIO.read(new ByteArrayInputStream(b));
        if (x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight()) return false;
        for (int i = 0; i < x.getWidth(); i++) for (int j = 0; j < x.getHeight(); j++) if (x.getRGB(i, j) != y.getRGB(i, j)) return false;
        return true;
    }
}
