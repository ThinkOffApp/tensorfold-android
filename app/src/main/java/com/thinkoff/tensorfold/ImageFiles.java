package com.thinkoff.tensorfold;

import java.io.File;
import java.util.UUID;

/** Chat JSON contains only the random file name. Never use an imported path as an attachment. */
final class ImageFiles {
    /** The longest prompt for a page of a picture book. */
    static final int STORY_PROMPT = 1300;

    static String name() { return UUID.randomUUID() + ".png"; }

    static File file(File files, String chat, String name) {
        if (chat == null || !chat.matches("[0-9]{1,19}") || name == null ||
                !name.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\\.png")) return null;
        return new File(new File(new File(files, "pictures"), chat), name);
    }

    /** A page of the picture book in the making, 1 to 6, or 0 for its characters (StoryDraft, in debug builds only). */
    static File story(File files, int page) {
        return page < 0 || page > 6 ? null : new File(new File(files, "dream"), "page" + page + ".png");
    }

    static File partial(File file) { return new File(file.getParentFile(), "drawing-" + file.getName()); }

    /** The JNI encoder also writes through a temporary file. Stop may kill it between write and rename. */
    static void clearPartial(File output) {
        File tmp = partial(output);
        new File(tmp.getPath() + ".tmp").delete();
        tmp.delete();
    }

    static void delete(File files, String chat) {
        File sample = file(files, chat, name());
        if (sample == null) return;
        File dir = sample.getParentFile();
        File[] pictures = dir.listFiles();
        if (pictures != null) for (File f : pictures) f.delete();
        dir.delete();
    }
}
