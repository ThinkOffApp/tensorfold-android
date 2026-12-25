package com.thinkoff.tensorfold;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public final class ModelStoreTest {
    @Test public void tsvRoundTripsAbsolutePathContainingCommaAndKeepsManualTarget() throws Exception {
        File root = Files.createTempDirectory("tf-model-map-").toFile();
        File modelDir = new File(root, "model");
        assertEquals(true, modelDir.mkdir());
        File external = new File(root, "fast,volume/model-shard");
        assertEquals(true, external.getParentFile().mkdirs());
        assertEquals(true, external.createNewFile());

        String hash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        String name = "model-00001-of-00001.safetensors";
        Map<String, ModelStore.Mapping> rows = new HashMap<>();
        rows.put(name, new ModelStore.Mapping(hash, 0, external));
        ModelStore.writeMap(modelDir, rows);

        ModelStore.Mapping read = ModelStore.readMap(modelDir).get(name);
        assertEquals(external.getAbsolutePath(), read.file.getAbsolutePath());
        assertEquals(hash, read.sha256);
        assertEquals(external.getAbsolutePath(), ModelStore.target(modelDir,
                new ModelDownloader.ManifestFile(name, 0, hash)).getAbsolutePath());
    }

    @Test public void tsvReaderAcceptsWindowsLineEndingsAndRejectsDuplicateLogicalNames() throws Exception {
        File modelDir = Files.createTempDirectory("tf-model-map-CRLF-").toFile();
        String hash = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
        String name = "model-00001-of-00002.safetensors";
        String row = name + "\t" + hash + "\t42\t/storage/emulated/0/model-shard";
        Files.write(new File(modelDir, ModelStore.MAP_FILE).toPath(),
                ("schema\t1\r\nlogical_name\tsha256\tsize\tphysical_path\r\n" + row + "\r\n" + row + "\r\n")
                        .getBytes(StandardCharsets.UTF_8));
        try {
            ModelStore.readMap(modelDir);
            fail("duplicate logical names must fail closed");
        } catch (java.io.IOException expected) {
            // Expected: native and Java readers must not disagree about duplicate entries.
        }
    }
}
