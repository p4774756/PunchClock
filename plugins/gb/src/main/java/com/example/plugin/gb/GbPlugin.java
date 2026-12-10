package com.example.plugin.gb;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「GB 模擬器」（#1668）：用純 Java 的 Coffee GB（MIT）在工具頁玩 GB／GBC 遊戲。
 * 預設靜音、不跳窗、不搶焦點，分頁看不到或主視窗失去焦點就暫停；不內含任何遊戲或開機 ROM。
 */
public final class GbPlugin implements SysHelperPlugin {

    public static final String ID = "gb";
    public static final String TITLE = "GB 模擬器";
    public static final String NAV_LABEL = "GB";
    public static final String TOOLTIP = "執行本機的 GB／GBC 遊戲（.gb、.gbc 或 ZIP，預設靜音）";
    /** 排在 DOS 模擬器（1080）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1085;

    private GbPanel panel;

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

    /** 用到外掛 API v5（外掛資料夾、設定、背景工作）。 */
    @Override
    public int apiVersion() {
        return 5;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        panel = new GbPanel(context.dataDir(), context.settings(), context::log, background(context),
                SaveRemote.from(context), GameRemote.from(context));
        return panel;
    }

    static GbPanel.Background background(PluginContext context) {
        return new GbPanel.Background() {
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
        }
    }
}
