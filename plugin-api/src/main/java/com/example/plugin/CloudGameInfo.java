package com.example.plugin;

import java.util.Objects;

/**
 * 雲端遊戲庫裡一款遊戲的摘要（#1665）：代號、顯示名稱、副檔名（{@code zip}／{@code gb}／{@code gbc}）、
 * 大小、內容 sha256、最後更新時間（epoch 毫秒）。
 */
public final class CloudGameInfo {

    private final String id;
    private final String name;
    private final String ext;
    private final long sizeBytes;
    private final String sha256;
    private final long updatedAt;

    public CloudGameInfo(String id, String name, String ext, long sizeBytes, String sha256, long updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = name == null || name.isBlank() ? id : name;
        this.ext = ext == null ? "" : ext;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256 == null ? "" : sha256;
        this.updatedAt = updatedAt;
    }

    public String id() {
        return id;
    }

    /** 顯示名稱（可中文）。 */
    public String name() {
        return name;
    }

    /** 副檔名（不含點，例如 {@code zip}、{@code gb}、{@code gbc}）。 */
    public String ext() {
        return ext;
    }

    public long sizeBytes() {
        return sizeBytes;
    }

    public String sha256() {
        return sha256;
    }

    /** 最後更新時間（epoch 毫秒）。 */
    public long updatedAt() {
        return updatedAt;
    }

    @Override
    public String toString() {
        return "CloudGameInfo{" + id + ", " + name + ", " + ext + ", " + sizeBytes + " bytes, " + sha256 + "}";
    }
}
