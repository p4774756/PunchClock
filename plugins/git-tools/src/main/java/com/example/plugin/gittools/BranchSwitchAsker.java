package com.example.plugin.gittools;

import java.awt.Component;
import java.util.List;

/** 切換／建立分支時的詢問（#1432、#1503），測試可改成自動回答。 */
interface BranchSwitchAsker {

    enum DirtyChoice {
        STASH, CARRY, CANCEL
    }

    /** 回傳要切過去的分支；取消或關閉時回 {@code null}。 */
    GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current);

    /**
     * 真實畫面為 true：先打開對話框顯示「載入中…」，分支清單在背景載入完成後再填入（#1454）。
     * 預設 false（測試替身）：載入完成後才呼叫 {@link #chooseBranch}。
     */
    default boolean opensDialogFirst() {
        return false;
    }

    /** 對話框先開、清單稍後載入的版本；只有 {@link #opensDialogFirst()} 為 true 時才會被呼叫。 */
    default GitBranch chooseBranchLoading(Component parent, BranchLoad load) {
        return null;
    }

    /** 「建立分支」對話框；取消或關閉時回 {@code null}。 */
    default NewBranchRequest askNewBranch(Component parent, BranchLoad load) {
        return null;
    }

    /** 「刪除分支」對話框（#1893）；取消或關閉時回 {@code null}。 */
    default DeleteBranchRequest askDeleteBranch(Component parent, BranchLoad load) {
        return null;
    }

    /** 分支還有沒合併的 commit 時，再確認一次要不要強制刪除（#1893）。 */
    default boolean confirmForceDelete(Component parent, String branch) {
        return false;
    }

    /** 「清理瘦身」確認對話框（#1893）；取消或關閉時回 {@code null}。 */
    default CleanupRequest askCleanup(Component parent) {
        return null;
    }

    /** 工作區有未提交變更時的選擇。 */
    DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount);
}
