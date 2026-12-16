package com.example.plugin.gittools;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 「捨棄所選變更」（#1922）：
 * <ul>
 *   <li>已追蹤的修改／刪除／更名：{@code git restore --source=HEAD --staged --worktree -- <路徑>}，index 與工作區都回到 HEAD</li>
 *   <li>已暫存的新增檔案（含還沒有任何 commit 的專案）：先 {@code git restore --staged -- <路徑>} 取消暫存，再當作未追蹤檔案</li>
 *   <li>未追蹤檔案：移到系統垃圾桶；不支援垃圾桶時略過並說明，絕不直接刪除</li>
 * </ul>
 * 執行過的指令透過 log 回報，由畫面寫到「輸出」。
 */
final class GitDiscard {

    private GitDiscard() {
    }

    /** 把檔案移到系統垃圾桶；測試可換掉。 */
    interface Trash {
        boolean supported();

        /** 成功回 true。 */
        boolean moveToTrash(Path file);
    }

    static final Trash SYSTEM_TRASH = new Trash() {
        @Override
        public boolean supported() {
            try {
                return Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
            } catch (RuntimeException | LinkageError e) {
                return false;
            }
        }

        @Override
        public boolean moveToTrash(Path file) {
            try {
                return Desktop.getDesktop().moveToTrash(file.toFile());
            } catch (RuntimeException | LinkageError e) {
                return false;
            }
        }
    };

    /** 一次捨棄的結果。 */
    static final class Outcome {
        final List<String> log = new ArrayList<>();
        int restored;
        int trashed;
        int skipped;
        boolean failed;
    }

    static boolean conflicted(GitStatus.Change c) {
        char x = c.code.charAt(0);
        char y = c.code.charAt(1);
        return x == 'U' || y == 'U' || (x == 'A' && y == 'A') || (x == 'D' && y == 'D');
    }

    /** 顯示用的檔名（更名顯示「舊 → 新」）。 */
    static String displayName(GitStatus.Change c) {
        return c.renamed() ? c.oldPath() + " → " + c.newPath() : c.newPath();
    }

    private static boolean hasHead(GitRunner git, Path dir) {
        return git.run(dir, "rev-parse", "--verify", "--quiet", "HEAD").ok();
    }

    private static String cmd(List<String> args) {
        StringBuilder sb = new StringBuilder("$ git");
        for (String a : args) {
            sb.append(' ').append(a.indexOf(' ') >= 0 ? "\"" + a + "\"" : a);
        }
        return sb.toString();
    }

    /**
     * 捨棄勾選的變更。{@code selected} 是按下按鈕時勾選的項目，實際狀態以執行前重新讀取的 status 為準
     * （已經沒有變更的檔案會略過）。
     */
    static Outcome discard(GitService svc, Path dir, List<GitStatus.Change> selected, Trash trash) {
        Outcome o = new Outcome();
        GitRunner git = svc.runner();
        GitStatus st;
        try {
            st = svc.parsedStatus(dir);
        } catch (IOException e) {
            o.failed = true;
            o.log.add("讀取狀態失敗：" + e.getMessage());
            return o;
        }
        boolean head = hasHead(git, dir);
        Set<String> wanted = new LinkedHashSet<>();
        for (GitStatus.Change c : selected) {
            wanted.add(c.path);
        }
        List<GitStatus.Change> targets = new ArrayList<>();
        for (GitStatus.Change c : st.changes) {
            if (wanted.contains(c.path)) {
                targets.add(c);
            }
        }
        List<String> restore = new ArrayList<>();
        List<String> unstageNew = new ArrayList<>();
        List<String> toTrash = new ArrayList<>();
        for (GitStatus.Change c : targets) {
            if (conflicted(c)) {
                o.skipped++;
                o.log.add("略過衝突中的檔案：" + displayName(c));
                continue;
            }
            if (c.untracked()) {
                toTrash.add(c.newPath());
                continue;
            }
            boolean stagedNew = !head || c.code.charAt(0) == 'A' || c.code.charAt(1) == 'A'; // 「 A」＝intent-to-add，也是新檔
            if (stagedNew) {
                unstageNew.add(c.newPath());
                toTrash.add(c.newPath());
                continue;
            }
            if (c.renamed() && !restore.contains(c.oldPath())) {
                restore.add(c.oldPath());
            }
            if (!restore.contains(c.newPath())) {
                restore.add(c.newPath());
            }
            o.restored++;
        }
        if (!restore.isEmpty()) {
            List<String> args = new ArrayList<>(List.of("restore", "--source=HEAD", "--staged", "--worktree", "--"));
            args.addAll(restore);
            o.log.add(cmd(args));
            GitRunner.Result r = git.run(dir, args.toArray(new String[0]));
            if (!r.ok()) {
                o.failed = true;
                o.restored = 0;
                o.log.add("還原失敗：" + r.text());
            }
        }
        if (!unstageNew.isEmpty()) {
            List<String> args = new ArrayList<>(List.of("restore", "--staged", "--"));
            args.addAll(unstageNew);
            o.log.add(cmd(args));
            GitRunner.Result r = git.run(dir, args.toArray(new String[0]));
            if (!r.ok()) {
                o.failed = true;
                o.log.add("取消暫存失敗：" + r.text());
                toTrash.removeAll(unstageNew);
            }
        }
        if (!toTrash.isEmpty()) {
            boolean canTrash = trash.supported();
            for (String p : toTrash) {
                Path f = dir.resolve(p);
                if (!Files.exists(f, LinkOption.NOFOLLOW_LINKS)) {
                    // 例如已暫存的新增檔案後來又在工作區被刪掉：沒有東西要移
                    o.trashed++;
                    continue;
                }
                if (!canTrash) {
                    o.skipped++;
                    o.log.add("系統不支援移到垃圾桶，未處理（檔案保留）：" + p);
                    continue;
                }
                if (trash.moveToTrash(f)) {
                    o.trashed++;
                    o.log.add("已移到垃圾桶：" + p);
                } else {
                    o.skipped++;
                    o.failed = true;
                    o.log.add("移到垃圾桶失敗（檔案保留）：" + p);
                }
            }
        }
        StringBuilder sum = new StringBuilder("捨棄所選變更完成：還原 " + o.restored + " 個、移到垃圾桶 " + o.trashed + " 個");
        if (o.skipped > 0) {
            sum.append("、略過 ").append(o.skipped).append(" 個");
        }
        o.log.add(sum.toString());
        return o;
    }
}
