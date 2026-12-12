package com.thinkoff.tensorfold;

import java.io.File;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** ModelCheck on real files: missing, wrong size, damaged, intact, and stopped part way. */
public final class ModelCheckTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static ModelDownloader.ManifestFile file(File dir, String name, byte[] data) throws Exception {
        Files.write(new File(dir, name).toPath(), data);
        return new ModelDownloader.ManifestFile(name, data.length,
                ModelCheck.hex(MessageDigest.getInstance("SHA-256").digest(data)));
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("modelcheck").toFile();
        List<ModelDownloader.ManifestFile> m = new ArrayList<>();
        byte[] big = new byte[3 * 1024 * 1024 + 5];
        for (int i = 0; i < big.length; i++) big[i] = (byte) (i * 31);
        m.add(file(dir, "a.safetensors", big));
        m.add(file(dir, "b.json", "{\"x\":1}".getBytes("UTF-8")));
        AtomicBoolean no = new AtomicBoolean(false);
        long[] last = {0};
        ModelCheck.Report r = ModelCheck.run(dir, m, no, (d, t, i, n, f) -> {
            check(d >= last[0] && d <= t, "progress only grows");
            last[0] = d;
        });
        check(r.intact() && r.verified == 2, "intact: " + r.summary());
        check(last[0] == big.length + 7, "progress reaches the total");

        // damaged: same size, one byte changed
        byte[] bad = big.clone();
        bad[12345] ^= 1;
        Files.write(new File(dir, "a.safetensors").toPath(), bad);
        r = ModelCheck.run(dir, m, no, (d, t, i, n, f) -> {});
        check(!r.intact() && r.count(ModelCheck.State.DAMAGED) == 1, "damaged found");
        check(r.toFetchAgain().size() == 1 && r.toFetchAgain().get(0).equals("a.safetensors"), "names the damaged file");
        check(r.summary().contains("Damaged: a.safetensors"), r.summary());

        // stopped part way: never called intact, the rest not checked
        Files.write(new File(dir, "a.safetensors").toPath(), big);
        AtomicBoolean stop = new AtomicBoolean(false);
        r = ModelCheck.run(dir, m, stop, (d, t, i, n, f) -> { if (d >= 1024 * 1024) stop.set(true); });
        check(r.stopped && !r.intact() && r.verified == 0, "stopped is not intact");
        check(r.summary().startsWith("Stopped: 0 of 2"), r.summary());

        // stopped after finding a damaged file: says so
        Files.write(new File(dir, "a.safetensors").toPath(), bad);
        AtomicBoolean stop2 = new AtomicBoolean(false);
        r = ModelCheck.run(dir, m, stop2, (d, t, i, n, f) -> { if (i == 2) stop2.set(true); });
        check(r.stopped && r.count(ModelCheck.State.DAMAGED) == 1 && r.summary().startsWith("Stopped: 1 of 2 files verified, 1 damaged"),
                r.summary());
        Files.write(new File(dir, "a.safetensors").toPath(), big);

        // wrong size and missing: found by sizes alone, nothing hashed, reported as incomplete
        Files.write(new File(dir, "b.json").toPath(), new byte[0]);
        r = ModelCheck.run(dir, m, no, (d, t, i, n, f) -> { throw new AssertionError("no hashing when sizes differ"); });
        check(r.count(ModelCheck.State.WRONG_SIZE) == 1 && !r.hashed, "empty file is the wrong size");
        check(r.summary().startsWith("The model is incomplete"), r.summary());
        new File(dir, "a.safetensors").delete();
        r = ModelCheck.sizes(dir, m);
        check(r.count(ModelCheck.State.MISSING) == 1 && r.toFetchAgain().equals(java.util.Arrays.asList("b.json")),
                "missing is fetched by the download itself, wrong size is deleted first");
        System.out.println("ModelCheckTest: ok");
    }
}
