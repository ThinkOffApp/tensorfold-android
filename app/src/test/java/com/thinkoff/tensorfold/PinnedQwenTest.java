package com.thinkoff.tensorfold;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashSet;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class PinnedQwenTest {
    @Test public void pinnedCheckpointsHaveIndependentFoldersAndSevenCommonShards() throws Exception {
        HashSet<String> dirs = new HashSet<>(), hashes = new HashSet<>();
        for (ModelSpec spec : ModelSpec.QWEN_VARIANTS) {
            assertTrue(dirs.add(spec.dirName));
            assertSame(spec, ModelSpec.byId(spec.id));
            if (!spec.pinnedV35()) continue;
            String json = new String(Files.readAllBytes(Paths.get("src/main/assets", spec.manifestAsset)),
                    java.nio.charset.StandardCharsets.UTF_8);
            JSONObject root = new JSONObject(json);
            ModelList.checkManifest(root, spec.id);
            assertEquals(spec.id, root.getString("family"));
            ModelDownloader.Manifest manifest = ModelDownloader.parseManifest(json);
            String url = "https://huggingface.co/" + manifest.repo;
            assertSame(spec, ModelList.pinnedAddress(url + "/"));
            assertNull(ModelList.pinnedAddress(url + "-other"));
            assertNull(ModelList.pinnedAddress(url.replace("https:", "http:")));
            int count = 0;
            for (var f : manifest.files) if (ModelStore.isCheckpointShard(f.path)) {
                count++;
                hashes.add(f.sha256);
            }
            assertEquals(11, count);
            assertEquals(46920528310L, manifest.totalBytes);
        }
        assertEquals(15, hashes.size());
    }
}
