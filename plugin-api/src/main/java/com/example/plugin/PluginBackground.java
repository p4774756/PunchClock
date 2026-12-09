package com.example.plugin;

import javax.swing.SwingUtilities;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 外掛背景工作的執行器（#1581，外掛 API v5）。核心為每個外掛包一層 {@link #scope}，
 * 外掛停止時只取消自己的工作；App 關閉時 {@link #shutdown} 全部停掉。
 *
 * <p>規則：
 * <ul>
 *   <li>工作在背景執行緒（daemon）跑，完成或失敗的回呼一律回到 Swing 事件緒（EDT）。</li>
 *   <li>沒給失敗回呼、或回呼本身丟例外時，錯誤只寫日誌，不彈視窗。</li>
 *   <li>取消後不再呼叫任何回呼。</li>
 * </ul>
 */
public final class PluginBackground {

    private static final PluginBackground SHARED = new PluginBackground("plugin-bg", 2, s -> System.err.println(s));

    private final ExecutorService pool;
    private final Consumer<String> log;
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * @param threads 同時執行的工作數上限（至少 1）
     * @param log     未處理錯誤寫到這裡（例如核心的系統日誌）
     */
    public PluginBackground(String threadName, int threads, Consumer<String> log) {
        this.log = log == null ? s -> { } : log;
        AtomicInteger n = new AtomicInteger();
        String name = threadName == null || threadName.isBlank() ? "plugin-bg" : threadName;
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, name + "-" + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        };
        this.pool = Executors.newFixedThreadPool(Math.max(1, threads), factory);
    }

    /** 給沒有覆寫 {@link PluginContext#runInBackground} 的情境（例如外掛自己的測試）使用的共用執行器。 */
    public static PluginBackground shared() {
        return SHARED;
    }

    /** 一個外掛的範圍：記住它送出的工作，{@link Scope#cancelAll()} 只取消這些。 */
    public Scope scope(String pluginId) {
        return new Scope(pluginId);
    }

    /** 不屬於任何外掛範圍的工作。 */
    public <T> BackgroundTask submit(String owner, Callable<T> work, Consumer<? super T> onDone,
                                     Consumer<? super Throwable> onError) {
        return submit(owner, work, onDone, onError, null);
    }

    private <T> BackgroundTask submit(String owner, Callable<T> work, Consumer<? super T> onDone,
                                      Consumer<? super Throwable> onError, Set<Handle> tracker) {
        Objects.requireNonNull(work, "work");
        String who = owner == null || owner.isBlank() ? "外掛" : owner;
        Handle handle = new Handle(tracker);
        if (tracker != null) {
            tracker.add(handle);
        }
        if (closed.get()) {
            handle.cancel();
            return handle;
        }
        try {
            handle.future = pool.submit(() -> {
                T result;
                try {
                    if (handle.cancelled.get()) {
                        return;
                    }
                    result = work.call();
                } catch (Throwable t) {
                    if (handle.cancelled.get() || t instanceof InterruptedException) {
                        handle.finish();
                        return;
                    }
                    onEdt(handle, () -> deliverError(who, onError, t));
                    return;
                }
                onEdt(handle, () -> {
                    if (onDone == null) {
                        return;
                    }
                    try {
                        onDone.accept(result);
                    } catch (RuntimeException e) {
                        log.accept("[錯誤] [外掛] " + who + " 背景工作完成後處理失敗：" + e);
                    }
                });
            });
            if (handle.cancelled.get()) {
                handle.future.cancel(true);
            }
        } catch (RejectedExecutionException e) {
            handle.cancel();
        }
        return handle;
    }

    private void deliverError(String who, Consumer<? super Throwable> onError, Throwable t) {
        if (onError == null) {
            log.accept("[錯誤] [外掛] " + who + " 背景工作失敗：" + t);
            return;
        }
        try {
            onError.accept(t);
        } catch (RuntimeException e) {
            log.accept("[錯誤] [外掛] " + who + " 背景工作失敗：" + t + "（錯誤處理也失敗：" + e + "）");
        }
    }

    private static void onEdt(Handle handle, Runnable r) {
        SwingUtilities.invokeLater(() -> {
            try {
                if (!handle.cancelled.get()) {
                    r.run();
                }
            } finally {
                handle.finish();
            }
        });
    }

    /** 停掉全部工作（App 關閉時）。之後送出的工作會直接視為取消。 */
    public void shutdown() {
        if (closed.compareAndSet(false, true)) {
            pool.shutdownNow();
        }
    }

    public boolean isShutdown() {
        return closed.get();
    }

    /** 等待執行緒結束（測試用）。 */
    boolean awaitTermination(long millis) throws InterruptedException {
        return pool.awaitTermination(millis, TimeUnit.MILLISECONDS);
    }

    /** 一個外掛的背景工作範圍。 */
    public final class Scope {
        private final String pluginId;
        private final Set<Handle> live = ConcurrentHashMap.newKeySet();

        private Scope(String pluginId) {
            this.pluginId = pluginId;
        }

        public <T> BackgroundTask submit(Callable<T> work, Consumer<? super T> onDone,
                                         Consumer<? super Throwable> onError) {
            return PluginBackground.this.submit(pluginId, work, onDone, onError, live);
        }

        /** 取消這個外掛還沒結束的工作（外掛停止時）。 */
        public void cancelAll() {
            for (Handle h : live.toArray(new Handle[0])) {
                h.cancel();
            }
        }

        /** 還沒結束的工作數（測試用）。 */
        public int pendingCount() {
            return live.size();
        }
    }

    private static final class Handle implements BackgroundTask {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicBoolean done = new AtomicBoolean();
        private final Set<Handle> tracker;
        private volatile Future<?> future;

        Handle(Set<Handle> tracker) {
            this.tracker = tracker;
        }

        @Override
        public void cancel() {
            if (done.get()) {
                return;
            }
            cancelled.set(true);
            Future<?> f = future;
            if (f != null) {
                f.cancel(true);
            }
            finish();
        }

        void finish() {
            done.set(true);
            if (tracker != null) {
                tracker.remove(this);
            }
        }

        @Override
        public boolean isCancelled() {
            return cancelled.get();
        }

        @Override
        public boolean isDone() {
            return done.get();
        }
    }
}
