package com.example.plugin.gittools;

import java.awt.Component;

/** 「清理瘦身」與分支刪除前的確認，測試可改成自動回答。 */
interface BranchSwitchAsker {

    /** 「清理瘦身」確認對話框（#1893）；取消或關閉時回 {@code null}。 */
    default CleanupRequest askCleanup(Component parent) {
        return null;
    }

    /** 刪除本機分支前的確認（要寫出分支名稱）；只有使用者明確同意才回 true。 */
    default boolean confirmDeleteBranch(Component parent, String branch) {
        return false;
    }

    /** 分支還有沒合併的 commit 時，再確認一次要不要強制刪除（git branch -D）。 */
    default boolean confirmForceDelete(Component parent, String branch) {
        return false;
    }
}
