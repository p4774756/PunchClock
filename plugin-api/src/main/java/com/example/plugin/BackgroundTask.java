package com.example.plugin;

/**
 * {@link PluginContext#runInBackground} 的工作把手（#1581，外掛 API v5）。
 * 取消後不會再呼叫完成或失敗回呼；App 關閉或外掛停止時核心會一併取消。
 */
public interface BackgroundTask {

    /** 取消工作；還沒開始就不會執行，執行中會被 interrupt。可重複呼叫。 */
    void cancel();

    boolean isCancelled();

    /** 工作結束（完成、失敗或取消）。 */
    boolean isDone();
}
