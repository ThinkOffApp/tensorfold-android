package com.thinkoff.tensorfold;

/** ConnectServerTest's stand-in: use the small-model template path. */
final class ModelSpec {
    static final ModelSpec QWEN4 = new ModelSpec();
    static final ModelSpec LFM3_1_7B = new ModelSpec();
    static final ModelSpec MINICPM5_15B = new ModelSpec();
    final String id = "lfm3-1.7b";
    boolean isQwen4() { return false; }
    static ModelSpec current(android.content.Context c) { return LFM3_1_7B; }
}
