package com.example.plugin.gittools;

/** 「合併分支」對話框的結果（#1916）。 */
final class MergeBranchRequest {

    /** 要合併進來的分支（本機或遠端，例如 feature 或 origin/feature）。 */
    final String branch;
    /** 可以快轉時直接快轉，不另外產生合併提交。 */
    final boolean allowFastForward;
    /** 選取分支會帶進來的 commit 數；不知道為 -1。 */
    final int incoming;

    MergeBranchRequest(String branch, boolean allowFastForward, int incoming) {
        this.branch = branch;
        this.allowFastForward = allowFastForward;
        this.incoming = incoming;
    }
}
