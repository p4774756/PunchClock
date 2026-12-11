package com.example.plugin.gzdoom;

import java.io.Closeable;
import java.io.IOException;

/**
 * 一次下載的取消開關（#1727）：按「取消下載」時設成已取消，並立刻關閉正在讀的串流，讓卡在網路讀取的背景工作馬上結束。
 * 下載中途、或下一步（例如解壓）開始前都會檢查，取消後丟出 {@link Cancelled}。
 */
final class Cancel {

    /** 使用者取消了下載。 */
    static final class Cancelled extends IOException {
        Cancelled() {
            super("已取消下載");
        }
    }

    /** 不會被取消（測試或不需要取消時用）。 */
    static Cancel none() {
        return new Cancel();
    }

    private volatile boolean cancelled;
    private Closeable current;

    boolean isCancelled() {
        return cancelled;
    }

    /** 取消；正在讀的串流一併關閉。可重複呼叫。 */
    void cancel() {
        Closeable c;
        synchronized (this) {
            cancelled = true;
            c = current;
            current = null;
        }
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
                // 串流可能已經關了
            }
        }
    }

    /** 已取消就丟出 {@link Cancelled}。 */
    void check() throws Cancelled {
        if (cancelled) {
            throw new Cancelled();
        }
    }

    /** 登記目前正在讀的串流（取消時關掉它）；已取消就馬上關並丟出 {@link Cancelled}。 */
    void attach(Closeable c) throws IOException {
        boolean already;
        synchronized (this) {
            already = cancelled;
            if (!already) {
                current = c;
            }
        }
        if (already) {
            c.close();
            throw new Cancelled();
        }
    }

    synchronized void detach() {
        current = null;
    }
}
