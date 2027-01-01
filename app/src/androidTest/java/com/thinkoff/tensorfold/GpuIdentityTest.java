package com.thinkoff.tensorfold;

import android.content.Context;
import android.os.Bundle;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

import static org.junit.Assert.*;

/** Read-only. Compare the reported identity across in-place upgrades without granting a pass. */
public final class GpuIdentityTest {
    @Test public void packagedRuntimeHasStableKey() {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(BuildConfig.GPU_RUNTIME_ID.matches("[0-9a-f]{64}"));
        boolean fast = EngineSetup.fastModeOn(c);
        String key = EngineSetup.gpuCheckKey(c);
        assertEquals(EngineSetup.validationKey(BuildConfig.GPU_RUNTIME_ID, android.os.Build.FINGERPRINT,
                GpuInfo.describe(), ModelSpec.current(c).id, fast, fast && EngineSetup.npuChipKnown(),
                EngineSetup.mode(c), "another-process"), key);
        Bundle status = new Bundle();
        status.putString("validation_key", key);
        status.putBoolean("admitted", EngineSetup.gpuChecked(c));
        InstrumentationRegistry.getInstrumentation().sendStatus(2, status);
    }
}
