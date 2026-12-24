package com.thinkoff.tensorfold;

/**
 * Control edition: no update offers yet. It has the GitHub build's package name and key so it installs over it and
 * keeps the downloaded model, which also means the GitHub update would replace it with the edition without phone
 * control; until a control release is listed, this build offers nothing and holds no install permission.
 */
final class ChannelUpdates {
    private ChannelUpdates() {}

    static void start(ChatActivity a) {}

    static void onResume(ChatActivity a) {}

    static void onActivityResult(ChatActivity a, int requestCode, int resultCode) {}
}
