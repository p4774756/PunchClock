package com.example.plugin.gittools;

/** 「清理瘦身」確認對話框的結果（#1893）。 */
final class CleanupRequest {

    /** true＝深度壓縮（gc --aggressive，較慢）。 */
    final boolean aggressive;

    CleanupRequest(boolean aggressive) {
        this.aggressive = aggressive;
    }
}
