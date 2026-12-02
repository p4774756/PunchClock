package com.example.plugin;

import javax.swing.JComponent;

/**
 * SysHelper 桌面端的功能外掛：一個外掛提供一個主分頁，以及可選的啟動／停止流程。
 *
 * <p>目前只有內建外掛（同一個 {@code SysHelper.jar}）。介面刻意保持精簡，
 * 之後要支援外部 {@code .jar} 時，只要實作這個介面並在
 * {@code META-INF/services/com.example.plugin.SysHelperPlugin} 登記（{@link java.util.ServiceLoader}），
 * 不需要再改主程式的分頁組裝邏輯。
 *
 * <p>生命週期（皆在 Swing 事件緒 / 主程式啟動緒呼叫）：
 * {@link PluginManager#createTabs} → {@link #createPanel} → {@link PluginManager#startAll} →
 * {@link #onStart} … {@link PluginManager#stopAll} → {@link #onStop}。
 */
public interface SysHelperPlugin {

    /** 穩定的外掛識別碼（小寫英數與 {@code - _ .}），同一個主程式內不可重複。 */
    String id();

    /** 分頁標題（繁中，與原本的分頁文字一致）。 */
    String displayName();

    /**
     * 底部分頁列的短名。標題較長時可覆寫（例如「身分證產生器」→「身分證」）；
     * 預設等於 {@link #displayName()}。
     */
    default String navLabel() {
        return displayName();
    }

    /**
     * 底部分頁列圖示 id（見 {@code TabNavIcon}）。
     * 預設使用通用外掛圖示 {@code plugin}。
     */
    default String navIconId() {
        return "plugin";
    }

    /** 分頁的滑鼠提示文字；沒有則回傳空字串。 */
    default String tooltip() {
        return "";
    }

    /**
     * 分頁排序值，小的在前。內建分頁使用 {@link TabOrder} 的常數；
     * 數值相同時依註冊先後。
     */
    int tabOrder();

    /**
     * 外掛需要的主程式外掛 API 版本；必須與 {@link PluginManager#HOST_API_VERSION} 相同才會載入，
     * 否則整個外掛被略過並寫入日誌。
     */
    default int apiVersion() {
        return PluginManager.HOST_API_VERSION;
    }

    /** 內容是否隨視窗高度拉長（例如系統日誌）。預設為一般可捲動分頁。 */
    default boolean fillsHeight() {
        return false;
    }

    /**
     * 核心功能外掛：啟動或建立分頁失敗時，主程式不能硬撐下去，例外會往外丟。
     * 第三方外掛維持預設 {@code false}：失敗只會被略過並記錄，不拖垮主程式。
     */
    default boolean essential() {
        return false;
    }

    /** 建立分頁內容。{@link PluginManager#createTabs} 在組裝主視窗時呼叫一次。 */
    JComponent createPanel(PluginContext context);

    /** 主視窗與共用服務就緒後呼叫一次。 */
    default void onStart(PluginContext context) {
    }

    /** 視窗關閉時呼叫一次，用來存檔／停止背景工作。 */
    default void onStop() {
    }
}
