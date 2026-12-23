package com.example.plugin.gittools;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 「查看改動」的讀取邏輯（與視窗分開，方便在無視窗環境測試）：
 * git 在自己的背景執行緒讀取，不佔 Swing EDT；快速換選檔案時只有最後一次請求的結果會顯示。
 */
final class FileDiffLoader {

    final DiffView view;
    private final FileDiffDialog.Loader loader;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "git-tools-diff");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger seq = new AtomicInteger();
    private GitStatus.Change shown;
    private Path shownDir;

    FileDiffLoader(DiffView view, FileDiffDialog.Loader loader) {
        this.view = view;
        this.loader = loader;
    }

    GitStatus.Change shown() {
        return shown;
    }

    /** 顯示某個變更檔案的改動；dir 為 null 或沒選檔案時顯示提示。 */
    void show(Path dir, GitStatus.Change c) {
        final int my = seq.incrementAndGet();
        shown = c;
        shownDir = dir;
        if (dir == null || c == null) {
            view.setMessage(dir == null ? "請先在左邊選擇專案" : "請先在「目前變更的檔案」選一個檔案");
            return;
        }
        view.setMessage(DiffView.LOADING_TEXT + "　" + DiffView.pathText(c));
        worker.submit(() -> {
            GitDiff d;
            String err = null;
            try {
                d = loader.load(dir, c);
            } catch (Exception ex) {
                d = null;
                err = ex.getMessage() == null || ex.getMessage().isEmpty() ? ex.toString() : ex.getMessage();
            }
            final GitDiff result = d;
            final String error = err;
            SwingUtilities.invokeLater(() -> {
                if (my != seq.get()) {
                    return; // 已經換選別的檔案，這個舊結果不用了
                }
                if (result == null) {
                    view.setMessage("讀取改動失敗：" + error);
                } else {
                    view.showChange(c, result);
                }
            });
        });
    }

    /** 清單重新整理後：有選取就顯示選取的；否則原本看的檔案若還在就重讀，不在了就提示。 */
    void refresh(Path dir, List<GitStatus.Change> changes, GitStatus.Change selected) {
        if (dir == null || !dir.equals(shownDir)) {
            shown = null;
            show(dir, null);
            return;
        }
        if (selected != null) {
            show(dir, selected);
            return;
        }
        if (shown != null && changes != null) {
            for (GitStatus.Change c : changes) {
                if (c.newPath().equals(shown.newPath())) {
                    show(dir, c);
                    return;
                }
            }
            seq.incrementAndGet();
            shown = null;
            view.setMessage("這個檔案已經沒有變更了");
            return;
        }
        if (shown == null) {
            view.setMessage("請先在「目前變更的檔案」選一個檔案");
        }
    }

    void shutdown() {
        seq.incrementAndGet();
        worker.shutdownNow();
    }

    int seqForTest() {
        return seq.get();
    }
}
