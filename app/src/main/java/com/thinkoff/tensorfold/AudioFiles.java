package com.thinkoff.tensorfold;

import java.io.File;
import java.util.UUID;

/** Chat JSON holds only the random WAV file name; never trust an imported path as an attachment. */
final class AudioFiles {
    private AudioFiles() {}

    static String name() { return UUID.randomUUID() + ".wav"; }

    static File file(File files, String chat, String name) {
        if (files == null || chat == null || !chat.matches("[0-9]{1,19}") || name == null
                || !name.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\\.wav")) {
            return null;
        }
        return new File(new File(new File(files, "sounds"), chat), name);
    }

    /** How long it plays, from the head that the sound engine and AudioLoop write (44 bytes, 16 bits a sample); 0 when unknown. */
    static int millis(File wav) {
        byte[] head = new byte[44];
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(wav))) {
            in.readFully(head);
        } catch (java.io.IOException e) {
            return 0;
        }
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(head).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        long perSecond = b.getInt(28);
        return perSecond <= 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, (wav.length() - 44) * 1000 / perSecond);
    }

    static File partial(File file) { return new File(file.getParentFile(), "rendering-" + file.getName()); }

    static File loopPartial(File file) { return new File(file.getParentFile(), "looping-" + file.getName()); }

    /** Both the JNI WAV writer and AudioLoop write via .tmp; Stop may interrupt between write and rename. */
    static void clearPartial(File output) {
        if (output == null || output.getParentFile() == null) return;
        File raw = partial(output);
        new File(raw.getPath() + ".tmp").delete();
        raw.delete();
        File loop = loopPartial(output);
        new File(loop.getPath() + ".tmp").delete();
        loop.delete();
    }

    static void delete(File files, String chat) {
        File sample = file(files, chat, name());
        if (sample == null) return;
        File dir = sample.getParentFile();
        File[] sounds = dir.listFiles();
        if (sounds != null) for (File f : sounds) f.delete();
        dir.delete();
    }
}
