package com.example.plugin.gittools;

import java.awt.Component;
import java.util.List;

/** 切換分支時的詢問（#1432），測試可改成自動回答。 */
interface BranchSwitchAsker {

    enum DirtyChoice {
        STASH, CARRY, CANCEL
    }

    /** 回傳要切過去的分支；取消或關閉時回 {@code null}。 */
    GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current);

    /** 工作區有未提交變更時的選擇。 */
    DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount);
}
