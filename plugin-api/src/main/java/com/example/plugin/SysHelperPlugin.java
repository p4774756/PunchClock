package com.example.plugin;

import javax.swing.JComponent;

/**
 * SysHelper 桌面端的功能外掛：一個外掛提供一個主分頁，以及可選的啟動／停止流程。
 *
 * <p>工具類外掛（身分證、PDF 標籤、格式化、Git、水族箱…）各自是獨立的 {@code .jar}（#1361），
 * 放在使用者資料夾的 {@code plugins/} 底下。外掛 jar 要：
 * <ul>
 *   <li>實作這個介面（要有無參數建構子），並在
 *   {@code META-INF/services/com.example.plugin.SysHelperPlugin} 登記（{@link java.util.ServiceLoader}）；</li>
 *   <li>附上 {@code META-INF/syshelper-plugin.properties}（id、name、version、minCoreVersion、apiVersion），
 *   主程式先讀這份清單判斷相容性，不相容就不載入任何類別。</li>
 * </ul>
 *
 * <p>生命週期（皆在 Swing 事件緒 / 主程式啟動緒呼叫）：
 * 主程式建立分頁 → {@link #createPanel} → 主程式啟動 →
 * {@link #onStart} … 視窗關閉 → {@link #onStop}。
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
     * 外掛需要的外掛 API 版本。主程式只載入 {@code 1..主程式版本} 之間的外掛，較新的外掛會被略過並寫入日誌。
     *
     * <p>預設實作在執行時由主程式的介面提供，回傳主程式自己的版本，所以不覆寫的外掛在舊主程式上照樣載入。
     * 覆寫時請回傳固定數字（與清單的 {@code apiVersion} 一致），<b>不要</b>回傳 {@code PluginApi.VERSION}：
     * 那是編譯期常數，API 升版後重新編譯，外掛在舊主程式上就會被略過（#1581）。
     */
    default int apiVersion() {
        return PluginApi.VERSION;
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

    /**
     * 有沒有自己的分頁。背景外掛（例如打卡引擎）回傳 {@code false}：主程式不呼叫 {@link #createPanel}，
     * 只在「設定 → 外掛」列出，照常 {@link #onStart}／{@link #onStop}。外掛 API v3 起提供。
     */
    default boolean hasTab() {
        return true;
    }

    /**
     * 「設定 → 外掛」該列的一行狀態（例如「瀏覽器驅動已就緒」）；沒有則回傳空字串。外掛 API v3 起提供。
     */
    default String statusText() {
        return "";
    }

    /** 建立分頁內容。主程式組裝主視窗時呼叫一次（{@link #hasTab()} 為 {@code false} 時不呼叫）。 */
    JComponent createPanel(PluginContext context);

    /** 主視窗與共用服務就緒後呼叫一次。 */
    default void onStart(PluginContext context) {
    }

    /** 視窗關閉時呼叫一次，用來存檔／停止背景工作。 */
    default void onStop() {
    }
}
