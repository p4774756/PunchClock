package com.example.service;

import java.util.List;

/** 心跳回應裡的桌面端更新通知。path 只接受伺服器上的固定下載路徑。 */
public final class UpdateNotice {
    public final String version;
    public final String sourceDigest;
    /** 伺服器上那份桌面端的建置（或 commit）時間，ISO-8601 UTC；沒帶為空字串。 */
    public final String releaseTime;
    public final String sha256;
    public final long size;
    public final String path;
    /** 比目前這份桌面端新的提交說明；舊伺服器沒帶時為空。 */
    public final List<String> changes;
    /** {@link #changes} 之外還有幾筆沒列出。 */
    public final int changesMore;
    /** 已整理好的跨版本（或單版）更新說明本文，不含「這次修改：」；舊伺服器沒帶時為空。 */
    public final String releaseNotes;

    public UpdateNotice(String version, String sourceDigest, String sha256, long size, String path) {
        this(version, sourceDigest, "", sha256, size, path);
    }

    public UpdateNotice(String version, String sourceDigest, String releaseTime, String sha256,
                        long size, String path) {
        this(version, sourceDigest, releaseTime, sha256, size, path, List.of(), 0);
    }

    public UpdateNotice(String version, String sourceDigest, String releaseTime, String sha256,
                        long size, String path, List<String> changes, int changesMore) {
        this(version, sourceDigest, releaseTime, sha256, size, path, changes, changesMore, "");
    }

    public UpdateNotice(String version, String sourceDigest, String releaseTime, String sha256,
                        long size, String path, List<String> changes, int changesMore, String releaseNotes) {
        this.version = version == null ? "" : version;
        this.sourceDigest = sourceDigest == null ? "" : sourceDigest;
        this.releaseTime = releaseTime == null ? "" : releaseTime;
        this.sha256 = sha256 == null ? "" : sha256;
        this.size = size;
        this.path = path == null ? "" : path;
        this.changes = changes == null || changes.isEmpty() ? List.of() : List.copyOf(changes);
        this.changesMore = Math.max(0, changesMore);
        this.releaseNotes = releaseNotes == null ? "" : releaseNotes;
    }
}
