package com.example.plugin.quote;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;

import javax.swing.JComponent;

/** 選用外掛「行情」（#1546）：自選股票漲跌與 K 線，只在分頁看得到時抓資料，不跳窗、不出聲。 */
public final class QuotePlugin implements SysHelperPlugin {

    public static final String ID = "quote";
    public static final String TITLE = "行情";
    public static final String NAV_LABEL = "行情";
    public static final String TOOLTIP = "自選股票漲跌、日／週／月 K 線與指標說明（台股、美股、日股、韓股、大盤指數）";
    /** 排在穴位查找（1050）之後、第三方外掛（2000）之前；用常數值，不必改核心的 TabOrder。 */
    static final int TAB_ORDER = 1060;

    private QuotePanel panel;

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

    /** 用到外掛 API v5（外掛資料夾與設定，#1581）。 */
    @Override
    public int apiVersion() {
        return 5;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        java.nio.file.Path cache = DefaultNameSearch.adoptCache(context.dataDir(), DefaultNameSearch.legacyCacheFile());
        panel = new QuotePanel(new Watchlist(context.settings()), new RealtimeQuoteSource(new YahooQuoteSource()),
                new DefaultNameSearch(cache), new DefaultFundamentals(), () -> System.currentTimeMillis() / 1000L);
        return panel;
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.stop();
        }
    }
}
