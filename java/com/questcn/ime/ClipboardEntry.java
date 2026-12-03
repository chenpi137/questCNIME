package com.questcn.ime;

/** 一条剪贴板历史。 */
final class ClipboardEntry {
    final long id;
    final String content;
    final long createdAt;
    final boolean favorite;

    ClipboardEntry(long id, String content, long createdAt, boolean favorite) {
        this.id = id;
        this.content = content;
        this.createdAt = createdAt;
        this.favorite = favorite;
    }
}
