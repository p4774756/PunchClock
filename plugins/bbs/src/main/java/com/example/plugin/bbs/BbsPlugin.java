package com.example.plugin.bbs;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「BBS 終端機」（#1656）：80×24 ANSI 終端機，預設可連自家 BBS 站（伺服器 {@code /ws/bbs}）與 PTT，
 * 也能自訂 WebSocket／Telnet 站台。預設靜音、不跳窗、不搶焦點，不會自己連線。
 */
public final class BbsPlugin implements SysHelperPlugin {

    public static final String ID = "bbs";
    public static final String TITLE = "BBS 終端機";
    public static final String NAV_LABEL = "BBS";
    public static final String TOOLTIP = "80×24 彩色文字終端機，連自家 BBS 站或 PTT（預設靜音）";
    /** 排在 DOS 模擬器（1080）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1090;

    private BbsPanel panel;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return TITLE;
    }

    @Override
    public String navLabel() {
        return NAV_LABEL;
    }

    @Override
    public String tooltip() {
        return TOOLTIP;
    }

    @Override
    public int tabOrder() {
        return TAB_ORDER;
    }

    @Override
    public boolean fillsHeight() {
        return true;
    }

    /** 用到外掛 API v5（外掛設定、背景工作）。 */
    @Override
    public int apiVersion() {
        return 5;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        panel = new BbsPanel(context.settings(), context.cloudServerUrl(), context::log, background(context));
        return panel;
    }

    static BbsPanel.Background background(PluginContext context) {
        return new BbsPanel.Background() {
            @Override
            public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
                context.runInBackground(work, onDone, onError);
            }
        };
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.dispose();
            panel = null;
        }
    }
}
