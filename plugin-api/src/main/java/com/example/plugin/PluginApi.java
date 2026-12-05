package com.example.plugin;

/** 外掛 API 版本資訊（#1361）。外掛 jar 與主程式都依賴這個小模組。 */
public final class PluginApi {

    /**
     * 目前的外掛 API 版本。
     * <ul>
     *   <li>v1：{@link SysHelperPlugin}、{@link PluginContext} 初版（內建外掛時期）。</li>
     *   <li>v2：外部 jar 外掛；{@link PluginContext#cloudServerUrl()}。</li>
     * </ul>
     * 只能往上加、不能拿掉方法：主程式會載入 API 版本 {@code 1..VERSION} 的外掛。
     */
    public static final int VERSION = 2;

    /** 外掛 jar 內的清單檔路徑。 */
    public static final String MANIFEST_PATH = "META-INF/syshelper-plugin.properties";

    private PluginApi() {
    }
}
