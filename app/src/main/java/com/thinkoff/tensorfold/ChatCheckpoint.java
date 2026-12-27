package com.thinkoff.tensorfold;

import java.io.File;

/** Created for one main chat generation. Connect and diagnostic runs never own a chat archive. */
final class ChatCheckpoint {
    final String chat, model, revision;
    final File restore;

    ChatCheckpoint(String chat, String model, String revision, File restore) {
        this.chat = chat;
        this.model = model;
        this.revision = revision;
        this.restore = restore;
    }

    boolean owns(ChatCheckpoint live, String id, String modelId, String version) {
        return this == live && chat != null && chat.equals(id) && model.equals(modelId)
                && !revision.isEmpty() && revision.equals(version);
    }
}
