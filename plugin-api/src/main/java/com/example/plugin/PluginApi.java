package com.example.plugin;

/** 外掛 API 版本資訊（#1361）。外掛 jar 與主程式都依賴這個小模組。 */
public final class PluginApi {

    /**
     * 目前的外掛 API 版本。
     * <ul>
     *   <li>v1：{@link SysHelperPlugin}、{@link PluginContext} 初版（內建外掛時期）。</li>
     *   <li>v2：外部 jar 外掛；{@link PluginContext#cloudServerUrl()}。</li>
     *   <li>v3：打卡、排程、好友與傳檔也拆成外掛（#1368）；{@link SysHelperPlugin#hasTab()} 背景外掛、
     *   {@link SysHelperPlugin#statusText()}。</li>
     *   <li>v4：狀態語意色與表格／清單渲染器（#1557，{@code com.example.plugin.ui.StateColors} 等），
     *   選取列自動保持對比 ≥ 4.5。純新增類別，舊外掛不必改；用到的外掛把 apiVersion 設成 4。</li>
     *   <li>v5：{@link PluginContext#dataDir()} 外掛專屬資料夾與 {@link PluginContext#settings()}（{@link PluginSettings}），
     *   {@link PluginContext#runInBackground} 背景工作（{@link BackgroundTask}），
     *   {@link PluginContext#theme()}／{@link PluginContext#addThemeListener} 目前主題（{@link PluginTheme}）（#1581）。
     *   新方法都有預設實作，舊外掛照常載入；用到的外掛把 apiVersion 設成 5。</li>
     *   <li>v5 追加（#1661）：{@link PluginContext#cloudSaves()} 雲端存檔（{@link CloudSaves}）。有預設實作（不能用），
     *   版本號不變；外掛在呼叫時接住 {@link LinkageError}，舊主程式上就只是沒有雲端存檔。</li>
     *   <li>v5 追加（#1665）：{@link PluginContext#cloudGames()} 私人雲端遊戲庫（{@link CloudGames}、{@link CloudGameInfo}），
     *   一樣有預設實作、版本號不變。</li>
     * </ul>
     * 只能往上加、不能拿掉方法：主程式會載入 API 版本 {@code 1..VERSION} 的外掛。
     */
    public static final int VERSION = 5;

    /** 外掛 jar 內的清單檔路徑。 */
    public static final String MANIFEST_PATH = "META-INF/syshelper-plugin.properties";

    private PluginApi() {
    }
}
