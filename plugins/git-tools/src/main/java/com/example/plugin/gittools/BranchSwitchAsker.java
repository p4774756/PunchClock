package com.example.plugin.gittools;

import java.awt.Component;

/** 「清理瘦身」前的確認（#1893），測試可改成自動回答。 */
interface BranchSwitchAsker {

    /** 「清理瘦身」確認對話框（#1893）；取消或關閉時回 {@code null}。 */
    default CleanupRequest askCleanup(Component parent) {
        return null;
    }
}
