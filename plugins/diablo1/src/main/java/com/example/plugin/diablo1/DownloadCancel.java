package com.example.plugin.diablo1;

import java.io.IOException;
import java.util.concurrent.CancellationException;

/**
 * 「取消下載」的旗標（#1736，與 #1724 相同的體驗）：使用者按下「取消下載」時由事件緒呼叫 {@link #cancel()}，
 * 下載中的背景緒每讀一塊就檢查一次；正在等網路的連線也會被中斷（關掉串流／取消請求），不必等逾時。
 * 取消後一律丟 {@link Cancelled}，呼叫端靠它分辨「使用者取消」與「真的失敗」，並且不再嘗試下一個備援網址。
 */
final class DownloadCancel {

    /** 下載被使用者取消（是 IOException，原本處理下載失敗的地方照樣會清掉暫存檔）。 */
    static final class Cancelled extends IOException {
        private static final long serialVersionUID = 1L;

        Cancelled() {
            super("已取消下載");
        }
    }

    /** 永遠不會被取消（舊呼叫端、測試用）。 */
    static final DownloadCancel NONE = new DownloadCancel(false);

    private final boolean cancellable;
    private volatile boolean cancelled;
    private volatile Runnable onCancel;

    DownloadCancel() {
        this(true);
    }

    private DownloadCancel(boolean cancellable) {
        this.cancellable = cancellable;
    }

    /** 要求取消；可重複呼叫，也可在任何執行緒呼叫。{@link #NONE} 不理會。 */
    void cancel() {
        if (!cancellable) {
            return;
        }
        cancelled = true;
        Runnable r = onCancel;
        if (r != null) {
            try {
                r.run();
            } catch (RuntimeException ignored) {
                // 中斷連線只是加速結束，失敗也沒關係：背景緒下一次檢查就會停
            }
        }
    }

    boolean isCancelled() {
        return cancelled;
    }

    /** 已取消就丟 {@link Cancelled}。 */
    void check() throws Cancelled {
        if (cancelled) {
            throw new Cancelled();
        }
    }

    /**
     * 登記取消時要立即執行的動作（例如關掉正在讀的串流）；傳 null 清掉。登記時已經取消的話立刻執行。
     */
    void onCancel(Runnable action) {
        if (!cancellable) {
            return;
        }
        onCancel = action;
        if (action != null && cancelled) {
            try {
                action.run();
            } catch (RuntimeException ignored) {
                // 同上
            }
        }
    }

    /** 這個錯誤是不是使用者取消下載造成的（包含被包起來的情況）。 */
    static boolean isCancel(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof Cancelled || c instanceof CancellationException) {
                return true;
            }
            if (c.getCause() == c) {
                break;
            }
        }
        return false;
    }
}
