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
    @org.junit.Rule public final org.junit.rules.TemporaryFolder labFolder = new org.junit.rules.TemporaryFolder();

    @Test public void labChecksMappedAndDirectShardsWithOrWithoutExpertCache() throws Exception {
        String hash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        String name = "model-00001-of-00001.safetensors";
        ModelDownloader.Manifest manifest = new ModelDownloader.Manifest("Qwen4", "owner/model",
                "rev", "", "", 1, java.util.Collections.singletonList(
                new ModelDownloader.ManifestFile(name, 1, hash)), java.util.Collections.emptyList());
        File shared = labFolder.newFile("shared");
        Files.write(shared.toPath(), new byte[]{1});
        for (String variant : new String[]{"model", "model-listed"}) {
            File dir = labFolder.newFolder(variant);
            for (String config : new String[]{"config.json","tokenizer.json"}) {
                Files.write(new File(dir, config).toPath(), new byte[]{1});
            }
            try (java.io.RandomAccessFile head = new java.io.RandomAccessFile(
                    new File(dir, DraftHeadBuilder.FILE_NAME), "rw")) {
                head.setLength(DraftHeadBuilder.expectedSize());
            }
            Files.write(new File(dir, name).toPath(), new byte[]{1});
            PhoneLab.verifyFiles(dir, manifest);
            Files.delete(new File(dir, name).toPath());
            Files.write(new File(dir, "experts_q2.bin").toPath(), new byte[]{1});
            try {
                PhoneLab.verifyFiles(dir, manifest);
                fail("packed experts alone cannot supply a checkpoint");
            } catch (java.io.IOException e) { assertEquals("Missing " + name, e.getMessage()); }
            ModelStore.writeMap(dir, java.util.Collections.singletonMap(name,
                    new ModelStore.Mapping(hash, 1, shared)));
            PhoneLab.verifyFiles(dir, manifest);
            ModelStore.writeMap(dir, java.util.Collections.singletonMap(name,
                    new ModelStore.Mapping("f" + hash.substring(1), 1, shared)));
            try {
                PhoneLab.verifyFiles(dir, manifest);
                fail("a same-sized shard from another revision must not pass");
            } catch (java.io.IOException e) { assertEquals("Check the mapping for " + name, e.getMessage()); }
        }
    }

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
    @Test public void pausedShardsRemainReferencedWithoutReplacingInstalledMap() throws Exception {
        File dir = labFolder.newFolder("model");
        String hash = "a".repeat(64);
        String name = "model-00001-of-00001.safetensors";
        File old = labFolder.newFile("old");
        ModelStore.writeMap(dir, Map.of(name, new ModelStore.Mapping("b".repeat(64), 1, old)));
        ModelDownloader.Manifest manifest = new ModelDownloader.Manifest("Qwen4","owner/model",
                "revision","","",1,java.util.List.of(new ModelDownloader.ManifestFile(name,1,hash)),java.util.List.of());
        ModelStore.reserveDownload(dir, manifest);
        File shard = ModelStore.objectFile(dir, hash, 1);
        assertEquals(true, ModelStore.references(dir).contains(shard.getCanonicalPath()));
        assertEquals(old, ModelStore.readMap(dir).get(name).file);
        assertEquals(true, shard.getParentFile().mkdirs());
        Files.write(shard.toPath(), new byte[]{1});
        ModelStore.writeMapFromManifest(dir, manifest);
        assertEquals(java.util.Set.of(shard.getCanonicalPath()), ModelStore.references(dir));
    }

    @Test public void incompleteUpdateKeepsInstalledMapAndPendingReservation() throws Exception {
        File dir = labFolder.newFolder("model");
        String name = "model-00001-of-00001.safetensors";
        File old = labFolder.newFile("old-shard");
        Files.write(old.toPath(), new byte[]{1});
        ModelStore.writeMap(dir, Map.of(name, new ModelStore.Mapping("b".repeat(64), 1, old)));
        String hash = "a".repeat(64);
        ModelDownloader.Manifest manifest = new ModelDownloader.Manifest("Qwen4", "owner/model",
                "revision", "", "", 1, java.util.List.of(new ModelDownloader.ManifestFile(name, 1, hash)), java.util.List.of());
        ModelStore.reserveDownload(dir, manifest);
        try {
            ModelStore.writeMapFromManifest(dir, manifest);
            fail("an incomplete update must not replace the installed map");
        } catch (java.io.IOException expected) {
            assertEquals(old, ModelStore.readMap(dir).get(name).file);
            assertEquals(true, ModelStore.references(dir).contains(ModelStore.objectFile(dir, hash, 1).getCanonicalPath()));
        }
    }

    @Test public void variantCleanupDoesNotOwnManualTargetsOrOtherHashes() throws Exception {
        File dir = labFolder.newFolder("model");
        String name = "model-00001-of-00001.safetensors";
        String hash = "a".repeat(64);
        ModelDownloader.ManifestFile f = new ModelDownloader.ManifestFile(name, 1, hash);
        File external = labFolder.newFile("manual");
        Files.write(external.toPath(), new byte[]{1});
        ModelStore.writeMap(dir, Map.of(name, new ModelStore.Mapping(hash, 1, external)));
        File mapped = ModelStore.target(dir, ModelSpec.QWEN4, f);
        assertEquals(external, mapped);
        assertEquals(false, ModelStore.managedTarget(dir, f, mapped));
        try {
            ModelDownloader.checkReplacementOwned(dir, ModelSpec.QWEN4, f, mapped);
            fail("A manual mapping must not authorize replacement");
        } catch (java.io.IOException expected) {
            assertEquals(1, Files.readAllBytes(external.toPath())[0]);
        }
        ModelDownloader.checkReplacementOwned(dir, ModelSpec.QWEN4, f, ModelStore.objectFile(dir, hash, 1));
        assertEquals(false, ModelStore.managedTarget(dir, f, ModelStore.objectFile(dir, "b".repeat(64), 1)));
        assertEquals(true, ModelStore.managedTarget(dir, f, ModelStore.objectFile(dir, hash, 1)));
        assertEquals(true, ModelStore.managedTarget(dir, f, new File(dir, name)));
    }

    @Test public void nonFileMapCannotAuthorizeCleanup() throws Exception {
        File dir = labFolder.newFolder("model");
        Files.createDirectory(new File(dir, ModelStore.MAP_FILE).toPath());
        try {
            ModelStore.references(dir);
            fail("Invalid mapping must block cleanup");
        } catch (java.io.IOException expected) {
            // Ownership is unknown.
        }
    }
}
