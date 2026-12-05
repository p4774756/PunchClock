package com.example.plugin.host;

import java.util.function.Consumer;

/**
 * 打卡引擎（#1368）：由「打卡」外掛提供（Playwright 開瀏覽器、點按鈕）。
 * 主程式與排程外掛只看得到這個介面；外掛沒裝或載入失敗時 {@link CoreServices#checkInEngine()} 為 {@code null}。
 */
public interface CheckInEngine {

    /**
     * 開瀏覽器到 {@code targetUrl}，等 {@code buttonId} 出現後點下去。會阻塞到結束，請在背景緒呼叫。
     *
     * @return 是否成功點到按鈕
     */
    boolean executeCheckIn(String targetUrl, String buttonId, String browserChoice, Consumer<String> logger);

    /** 視窗關閉時呼叫，收掉還開著的瀏覽器。 */
    default void shutdown() {
    }
}
