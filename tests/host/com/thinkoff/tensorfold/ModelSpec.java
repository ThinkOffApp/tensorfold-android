package com.thinkoff.tensorfold;

/** ConnectServerTest's stand-in: always Qwen4. */
final class ModelSpec {
    static final ModelSpec QWEN4 = new ModelSpec();
    final String id = "qwen4";
    static ModelSpec current(android.content.Context c) { return QWEN4; }
}
