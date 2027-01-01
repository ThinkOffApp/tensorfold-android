package com.thinkoff.tensorfold;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** The same byte inventory is exercised on the host and in the instrumentation cache. */
public class StorageContractTest {
    @Rule public final TemporaryFolder tmp = new TemporaryFolder();
    private File stock, added, store;
    private final Map<File, byte[]> inventory = new HashMap<>();
    private ModelDownloader.Manifest a, b;
    private ModelDownloader.ManifestFile shared, first, second, pending, orphan;

    private static byte[] payload(int size) {
        byte[] bytes = new byte[size];
        Arrays.fill(bytes, (byte)size);
        return bytes;
    }

    private static ModelDownloader.ManifestFile shard(int number, int size) throws Exception {
        String hash = ModelCheck.hex(MessageDigest.getInstance("SHA-256").digest(payload(size)));
        return new ModelDownloader.ManifestFile("model-" + number + ".safetensors", size, hash);
    }

    static ModelDownloader.Manifest manifest(ModelDownloader.ManifestFile... files) {
        long total = 0;
        for (var f : files) total += f.size;
        return new ModelDownloader.Manifest("Qwen4","fixture/test","rev","","",total,
                Arrays.asList(files), Collections.emptyList());
    }

    private File object(ModelDownloader.ManifestFile f) {
        return new File(store, f.sha256 + "-" + f.size);
    }

    private void put(File dest, int size) throws IOException {
        byte[] bytes = payload(size);
        Files.write(dest.toPath(), bytes);
        inventory.put(dest, bytes);
    }

    @Before public void setup() throws Exception {
        stock = tmp.newFolder("model");
        added = tmp.newFolder("model-listed");
        store = tmp.newFolder("model-store", "sha256");
        shared = shard(1, 101);
        first = shard(2, 103);
        second = shard(2, 107);
        pending = shard(3, 109);
        orphan = shard(4, 113);
        for (var f : Arrays.asList(shared, first, second, pending, orphan)) put(object(f), (int)f.size);
        File manual = tmp.newFile("manual");
        put(manual, 127);
        var external = shard(5, 127);
        a = manifest(shared, first, external);
        b = manifest(shard(7, 101), second);
        ModelStore.writeMap(stock, Collections.singletonMap(external.path,
                new ModelStore.Mapping(external.sha256, external.size, manual)));
        ModelStore.writeMapFromManifest(stock, a);
        ModelStore.writeMapFromManifest(added, b);
        ModelStore.reserveDownload(added, manifest(pending));
        put(new File(store, "sentinel"), 11);
    }

    private void survivors() throws Exception {
        for (var item : inventory.entrySet())
            assertArrayEquals(item.getKey().toString(), item.getValue(), Files.readAllBytes(item.getKey().toPath()));
    }

    private void clean(ModelStore.Refresh refresh, File expected, int size) throws Exception {
        var preview = refresh.get();
        assertEquals(size, preview.bytes);
        assertEquals(size, ModelStore.execute(preview, refresh));
        assertFalse(expected.exists());
        inventory.remove(expected);
        survivors();
        assertEquals(0, ModelStore.execute(refresh.get(), refresh));
    }

    private ModelStore.Cleanup orphans() throws IOException {
        return ModelStore.plan(ModelStore.Kind.ORPHAN, stock, null);
    }

    @Test public void additionalVariantsProtectInstalledAndPendingObjects() throws Exception {
        File base = tmp.newFolder(ModelSpec.QWEN4_V35.dirName);
        File sc = tmp.newFolder(ModelSpec.QWEN4_SC117_V35.dirName);
        ModelStore.writeMapFromManifest(base, manifest(first));
        ModelStore.reserveDownload(sc, manifest(orphan));
        assertEquals(0, orphans().bytes);
        assertEquals(0, ModelStore.plan(ModelStore.Kind.VARIANT, stock, a).bytes);
        assertEquals(0, ModelStore.plan(ModelStore.Kind.VARIANT, base, manifest(first)).bytes);
        assertEquals(object(first), ModelStore.resolveNamedFile(base, first.path));
        survivors();
    }

    @Test public void inventoryRequiresMatchingMapAndCompleteFiles() throws Exception {
        assertTrue(ModelStore.inventory(stock, a).complete);
        assertTrue(ModelStore.inventory(added, b).complete);
        assertEquals(a.totalBytes, ModelStore.inventory(stock, a).present);
        Files.delete(object(first).toPath());
        put(ModelStore.part(object(first)), 39);
        put(new File(stock, "unrelated"), 250);
        assertFalse(ModelStore.inventory(stock, a).complete);
        assertEquals(a.totalBytes - first.size + 39, ModelStore.inventory(stock, a).present);
        var rows = ModelStore.readMap(added);
        rows.put(second.path, new ModelStore.Mapping(first.sha256, second.size, object(second)));
        ModelStore.writeMap(added, rows);
        assertFalse(ModelStore.inventory(added, b).complete);
    }

    @Test public void inventoryCountsLegacyAndNestedFilesOnce() throws Exception {
        File legacy = tmp.newFolder("legacy");
        put(new File(legacy, first.path), 103);
        assertTrue(ModelStore.inventory(legacy, manifest(first)).complete);
        File nested = new File(legacy, "nested");
        assertTrue(nested.mkdir());
        put(new File(nested, "data"), 31);
        var seen = new java.util.HashSet<String>();
        assertEquals(134, ModelStore.diskBytes(legacy, seen));
        assertEquals(0, ModelStore.diskBytes(nested, seen));
    }

    @Test public void onlyUnreferencedObjects() throws Exception {
        clean(this::orphans, object(orphan), 113);
    }

    @Test public void removeStock() throws Exception {
        clean(() -> ModelStore.plan(ModelStore.Kind.VARIANT, stock, a), object(first), 103);
        assertFalse(ModelStore.readMap(stock).containsKey(first.path));
        assertEquals(object(shared), ModelStore.readMap(added).get("model-7.safetensors").file);
    }

    @Test public void removeAdded() throws Exception {
        clean(() -> ModelStore.plan(ModelStore.Kind.VARIANT, added, b), object(second), 107);
        assertTrue(ModelStore.references(added).contains(object(pending).getCanonicalPath()));
    }

    @Test public void newReservationAndNewOrphanDoNotExpandConsent() throws Exception {
        var preview = orphans();
        ModelStore.reserveDownload(added, manifest(orphan));
        assertEquals(109, orphans().bytes);
        try {
            ModelStore.execute(preview, this::orphans);
            fail("Stale cleanup must be reported");
        } catch (IOException expected) { survivors(); }
    }

    @Test public void damagedMapAndConcurrentOwnerBlockDeletion() throws Exception {
        var preview = orphans();
        assertTrue(ModelDownloader.acquireStore());
        try {
            ModelStore.execute(preview, this::orphans);
            fail("Expected busy");
        } catch (IOException expected) { survivors(); }
        finally { ModelDownloader.releaseStore(); }
        Files.write(new File(added, ModelStore.MAP_FILE).toPath(), payload(7));
        try {
            ModelStore.execute(preview, this::orphans);
            fail("Unreadable map");
        } catch (IOException expected) { survivors(); }
        assertFalse(ModelDownloader.qwenStoreBusy());
    }

    @Test public void otherVariantOwnsTemporarySibling() throws Exception {
        File part = ModelStore.part(object(first));
        put(part, 31);
        var rows = ModelStore.readMap(added);
        rows.put("model-11.safetensors", new ModelStore.Mapping(shard(11,31).sha256,31,part));
        ModelStore.writeMap(added, rows);
        clean(() -> ModelStore.plan(ModelStore.Kind.VARIANT, stock, a), object(first), 103);
    }
}
