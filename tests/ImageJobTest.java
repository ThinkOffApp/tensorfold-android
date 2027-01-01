package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Host test with the JNI boundary replaced. No phone, model, GPU, Android runtime or network. */
public final class ImageJobTest {
    private static int count;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        count++;
    }

    private static boolean draw(ImageJob job, File file, List<Integer> steps) throws IOException {
        return job.draw("folder", "sd15", "a cat", 512, 4, 17, file, (d, t) -> steps.add(d), f -> f.length() == 3);
    }

    public static void main(String[] args) throws Exception {
        ImageRequest cat = ImageRequest.parse("draw a cat");
        check("a cat".equals(cat.description) && !cat.translate("sd15"), "use subject only");
        check(ImageRequest.parse("draw a chart of my data") == null, "leave charts to chat");
        check(ImageRequest.parse("draw a cat in SVG") == null, "leave SVG to Canvas");
        ImageRequest refused = ImageRequest.parse("draw a naked person");
        check(refused != null && refused.refusal != null && refused.line == null && refused.description == null, "refusal");
        ImageRequest fi = ImageRequest.parse("piirrä kissa");
        check(fi.translate("sd15") && !fi.translate("flux2-klein-4b"), "translation routing");
        check(ImageRequest.checkTranslation("a cat") == null && ImageRequest.checkTranslation("a naked person") != null
                && ImageRequest.checkTranslation("") != null && ImageRequest.checkTranslation("a\nb") != null, "recheck translation");
        File dir = Files.createTempDirectory("image-job").toFile();
        try {
            for (String mode : new String[]{"ok", "before", "opening", "during", "late", "fail", "empty", "throw", "invalid", "interrupted"}) {
                ImageJob job = new ImageJob();
                ImageNative.reset(job, mode);
                File file = new File(dir, ImageFiles.name());
                List<Integer> steps = new ArrayList<>();
                if (mode.equals("before")) job.stop();
                boolean ok = false;
                try {
                    ok = draw(job, file, steps);
                    check(!mode.equals("throw"), "native exception reached worker");
                } catch (IllegalStateException expected) {
                    check(mode.equals("throw"), "only native failure throws");
                }
                check(ok == mode.equals("ok") && file.isFile() == ok, mode + " publishes only valid success");
                check(!ImageFiles.partial(file).exists(), mode + " removes partial");
                check(ImageNative.closes == (mode.equals("before") || mode.equals("empty") ? 0 : 1), mode + " close exactly once");
                check(ImageNative.cancels == (mode.equals("during") ? 1 : 0), mode + " cancel only live handle");
                if (ok) {
                    check(steps.equals(Arrays.asList(1, 4)), "valid progress");
                    check(!draw(new ImageJob(), file, steps), "no overwrite");
                    check(ImageNative.reference == null, "a picture without a reference");
                }
                if (mode.equals("during")) check(steps.equals(Arrays.asList(1)), "no progress after Stop");
                job.stop();
                file.delete();
            }
            File first = ImageFiles.story(dir, 1), second = ImageFiles.story(dir, 2);
            for (boolean there : new boolean[]{false, true}) {
                if (there) Files.write(first.toPath(), new byte[]{1});
                else first.getParentFile().mkdir();
                ImageJob job = new ImageJob();
                ImageNative.reset(job, "ok");
                check(there == job.draw("folder", "flux2-klein-4b", "a cat", 512, 4, 17, second, first, (d, t) -> { }, f -> f.length() == 3)
                        && second.isFile() == there, "a page needs its reference");
                check(there ? first.getAbsolutePath().equals(ImageNative.reference) : ImageNative.reference == null && ImageNative.closes == 0,
                        "the reference reaches the engine");
            }
            check(first.length() == 1 && ImageFiles.partial(second).getName().startsWith("drawing-"), "the reference stays as it was");
            check(ImageFiles.story(dir, -1) == null && ImageFiles.story(dir, 7) == null, "only six pages");
            ImageFiles.delete(dir, "1");
            check(first.isFile(), "deleting a chat's pictures keeps the book");
            first.delete();
            second.delete();
            first.getParentFile().delete();
            check(dir.list().length == 0, "all files accounted for");
        } finally {
            dir.delete();
        }
        System.out.println("ImageJobTest: " + count + " checks passed");
    }
}
