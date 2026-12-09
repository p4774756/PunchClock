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
     * </ul>
     * 只能往上加、不能拿掉方法：主程式會載入 API 版本 {@code 1..VERSION} 的外掛。
     */
    public static final int VERSION = 4;

    /** 外掛 jar 內的清單檔路徑。 */
    public static final String MANIFEST_PATH = "META-INF/syshelper-plugin.properties";

    private PluginApi() {
    }
}
// #1580 test
