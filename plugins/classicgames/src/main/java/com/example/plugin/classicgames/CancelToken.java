package com.example.plugin.classicgames;

import java.io.Closeable;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 下載的取消開關（#1724）：畫面上按「取消下載」就呼叫 {@link #cancel()}，下載中的串流會被立刻關掉，
 * 讓卡在讀取的背景執行緒馬上醒來；下載流程在每個步驟前後用 {@link #throwIfCancelled()} 檢查。
 */
class CancelToken {

    /** 永遠不會被取消（不需要取消的呼叫端用）。 */
    static final CancelToken NONE = new CancelToken() {
        @Override
        void cancel() {
            // 共用的「不取消」開關不能被關掉
        }
    };

    /** 使用者取消了下載；是 {@link IOException}，原本處理下載失敗的流程都接得住，但要跟一般錯誤分開顯示。 */
    static final class Cancelled extends IOException {
        private static final long serialVersionUID = 1L;

        Cancelled() {
            super("已取消下載");
        }
    }

    private volatile boolean cancelled;
    private final List<Closeable> closers = new CopyOnWriteArrayList<>();

    /** 取消：之後的檢查都會丟 {@link Cancelled}，已登記的串流立刻關閉。可重複呼叫。 */
    void cancel() {
        cancelled = true;
        for (Closeable c : closers) {
            closeQuietly(c);
        }
        closers.clear();
    }

    boolean isCancelled() {
        return cancelled;
    }

    void throwIfCancelled() throws Cancelled {
        if (cancelled) {
            throw new Cancelled();
        }
    }

    /** 取消時要關掉的東西（例如下載中的 InputStream）；已經取消就立刻關。 */
    void onCancel(Closeable c) {
        if (c == null) {
            return;
        }
        closers.add(c);
        if (cancelled) {
            closers.remove(c);
            closeQuietly(c);
        }
    }

    /** 下載結束後取消登記（避免之後誤關）。 */
    void remove(Closeable c) {
        closers.remove(c);
    }

    /** 已取消時把任何錯誤（例如串流被關掉造成的讀取錯誤）一律換成 {@link Cancelled}。 */
    IOException translate(IOException e) {
        if (cancelled && !(e instanceof Cancelled)) {
            Cancelled c = new Cancelled();
            c.initCause(e);
            return c;
        }
        return e;
    }

    static boolean isCancellation(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof Cancelled) {
                return true;
            }
        }
        return false;
    }

    private static void closeQuietly(Closeable c) {
        try {
            c.close();
        } catch (IOException | RuntimeException ignored) {
            // 取消時關串流失敗沒關係，讀取那端會自己結束
        }
    }
}
