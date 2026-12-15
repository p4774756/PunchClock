package com.example.plugin.gittools;

/** 「刪除分支」對話框的結果（#1893）。 */
final class DeleteBranchRequest {

    /** 要刪除的本機分支。 */
    final String name;
    /** 要一併刪除的遠端分支（例如 origin/feature/x）；null＝只刪本機。 */
    final String remoteRef;

    DeleteBranchRequest(String name, String remoteRef) {
        this.name = name;
        this.remoteRef = remoteRef == null || remoteRef.isBlank() ? null : remoteRef.trim();
    }
}
