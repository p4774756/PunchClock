package com.example.plugin.gittools;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 分支清單的背景載入結果（#1454）：對話框先打開並顯示「載入中…」，
 * git 在背景跑完後再把資料交給對話框，視窗不會卡住。
 * {@link #complete}／{@link #fail} 可從任何執行緒呼叫；{@link #whenDone} 的回呼一律在 EDT 執行。
 */
final class BranchLoad {

    /** 載入完成的資料。 */
    static final class Data {
        final List<GitBranch> local;
        final List<GitBranch> remote;
        final GitStatus status;

        Data(List<GitBranch> local, List<GitBranch> remote, GitStatus status) {
            this.local = local;
            this.remote = remote;
            this.status = status;
        }
    }

    private final CountDownLatch latch = new CountDownLatch(1);
    private final List<Runnable> listeners = new ArrayList<>();
    private volatile Data data;
    private volatile String error;
    private volatile boolean done;

    void complete(Data d) {
        finish(d, null);
    }

    void fail(String message) {
        finish(null, message == null || message.isEmpty() ? "載入失敗" : message);
    }

    private void finish(Data d, String err) {
        List<Runnable> toRun;
        synchronized (listeners) {
            if (done) {
                return;
            }
            data = d;
            error = err;
            done = true;
            toRun = new ArrayList<>(listeners);
            listeners.clear();
        }
        latch.countDown();
        for (Runnable r : toRun) {
            SwingUtilities.invokeLater(r);
        }
    }

    /** 載入結束（成功或失敗）時在 EDT 執行；已經結束就排進 EDT 立刻執行。 */
    void whenDone(Runnable r) {
        synchronized (listeners) {
            if (!done) {
                listeners.add(r);
                return;
            }
        }
        SwingUtilities.invokeLater(r);
    }

    boolean isDone() {
        return done;
    }

    Data data() {
        return data;
    }

    String error() {
        return error;
    }

    /** 測試或替身用：等到載入結束（最多 ms 毫秒）。可在 EDT 呼叫，因為完成不依賴 EDT。 */
    Data await(long ms) throws InterruptedException {
        latch.await(ms, TimeUnit.MILLISECONDS);
        return data;
    }
}
