package com.example.plugin;

import java.util.Objects;

/** 雲端存檔槽的摘要（#1661）：槽位名稱、大小、最後更新時間（epoch 毫秒）、內容 sha256。 */
public final class CloudSaveInfo {

    private final String slot;
    private final long sizeBytes;
    private final long updatedAt;
    private final String sha256;

    public CloudSaveInfo(String slot, long sizeBytes, long updatedAt, String sha256) {
        this.slot = Objects.requireNonNull(slot, "slot");
        this.sizeBytes = sizeBytes;
        this.updatedAt = updatedAt;
        this.sha256 = sha256 == null ? "" : sha256;
    }

    public String slot() {
        return slot;
    }

    public long sizeBytes() {
        return sizeBytes;
    }

    /** 最後更新時間（epoch 毫秒）。 */
    public long updatedAt() {
        return updatedAt;
    }

    public String sha256() {
        return sha256;
    }

    @Override
    public String toString() {
        return "CloudSaveInfo{" + slot + ", " + sizeBytes + " bytes, " + updatedAt + ", " + sha256 + "}";
    }
}
