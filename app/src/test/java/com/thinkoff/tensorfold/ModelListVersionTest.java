package com.thinkoff.tensorfold;

import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Set;

public class ModelListVersionTest {
    @Test public void betaBuildUsesReleaseVersionForModelListMinimum() throws Exception {
        JSONObject manifest = new JSONObject()
                .put("family", "qwen4")
                .put("repo", "ThinkOff/Qwen4-35B-A3B-Abliterated-NVFP4");
        JSONObject entry = new JSONObject()
                .put("family", "qwen4")
                .put("name", "Qwen4 Abliterated")
                .put("minAppVersion", new JSONObject().put("android", "0.6"))
                .put("manifest", manifest);
        List<JSONObject> entries = Collections.singletonList(entry);

        Assert.assertEquals("0.7.3", ModelList.normalizeAppVersion("0.7.3-beta35"));
        Assert.assertNotNull(ModelList.addedModel(entries, "0.7.3-beta35", Set.of("RadixArk/Qwen4-35B-A3B-NVFP4")));
        Assert.assertEquals(1, ModelList.usable(entries, "0.7.3-beta35", Set.of("qwen4")).size());
    }
}
