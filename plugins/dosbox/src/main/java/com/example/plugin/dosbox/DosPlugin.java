package com.example.plugin.dosbox;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 選用外掛「DOS 模擬器」（#1649）：用純 Java 的 jDOSBox（GPL-2.0）在工具頁執行經典 DOS 程式。
 * 預設靜音、不跳窗、不搶焦點，分頁看不到就暫停；不內含任何遊戲檔。
 */
public final class DosPlugin implements SysHelperPlugin {

    public static final String ID = "dosbox";
    public static final String TITLE = "DOS 模擬器";
    public static final String NAV_LABEL = "DOS";
    public static final String TOOLTIP = "執行本機的經典 DOS 程式（掛載資料夾或 ZIP，預設靜音）";
    /** 排在行情（1060）之後、第三方外掛（2000）之前。 */
    static final int TAB_ORDER = 1080;

    private DosPanel panel;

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
        panel = new DosPanel(context.dataDir(), context.settings(), context::log, background(context),
                SaveRemote.from(context), GameRemote.from(context));
        return panel;
    }

    static DosPanel.Background background(PluginContext context) {
        return new DosPanel.Background() {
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
