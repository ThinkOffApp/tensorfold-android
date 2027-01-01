
// Compatibility with the pinned chat engine. Called between turns with the Java queue reserved.
// Use the same lock and the same complete teardown as generateEntry's error path.
export fn tf_vk_chat_unload() void {
    tf_vk_l0_engine_lock();
    defer tf_vk_l0_engine_unlock();
    if (cached_engine) |existing| {
        existing.deinit();
        cached_engine = null;
    }
    dense_chat.drop();
    minicpm5_chat.drop();
    inkling2_chat.drop();
}
