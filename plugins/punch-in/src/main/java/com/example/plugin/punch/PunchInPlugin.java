package com.example.plugin.punch;

import com.example.service.*;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.host.CoreServices;

import javax.swing.JComponent;

/**
 * #1368 打卡外掛：用 Playwright 開瀏覽器、等按鈕出現後點下去。
 *
 * <p>沒有自己的分頁（排程與打卡紀錄在「排程任務」外掛）；啟動時把打卡引擎登記到
 * {@link CoreServices}，排程外掛時間到了就透過它打卡。這顆外掛被移除或載入失敗時，
 * 主程式只在狀態列安靜顯示「打卡未運作」。
 */
public final class PunchInPlugin implements SysHelperPlugin {

    public static final String ID = "punch-in";
    public static final String TITLE = "打卡";
    public static final String TOOLTIP = "時間到自動開瀏覽器點打卡按鈕（Playwright）；排程在「排程任務」設定";

    private AutomationService engine;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return TITLE;
    }

    @Override
    public String tooltip() {
        return TOOLTIP;
    }

    @Override
    public int tabOrder() {
        return com.example.plugin.TabOrder.PUNCH_IN;
    }

    @Override
    public int apiVersion() {
        return 3;
    }

    @Override
    public boolean hasTab() {
        return false;
    }

    @Override
    public String statusText() {
        return engine == null ? "" : "背景執行中（瀏覽器驅動第一次打卡時才下載）";
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        return null;
    }

    @Override
    public void onStart(PluginContext context) {
        if (engine == null) {
            engine = new AutomationService();
        }
        CoreServices.registerCheckInEngine(engine);
    }

    @Override
    public void onStop() {
        AutomationService current = engine;
        if (current == null) {
            return;
        }
        CoreServices.unregisterCheckInEngine(current);
        try {
            current.shutdown();
        } catch (RuntimeException ignored) {
            // 關視窗時收瀏覽器失敗不影響結束
        }
    }
}
