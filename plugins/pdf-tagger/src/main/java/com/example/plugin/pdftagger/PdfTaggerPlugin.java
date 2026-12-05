package com.example.plugin.pdftagger;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.pdftagger.PdfTaggerPanel;

import javax.swing.JComponent;

/** 內建外掛：PDF 表單標籤工具（#1276），全程本機讀寫，取代網站版 /tools/pdf-tagger。 */
public final class PdfTaggerPlugin implements SysHelperPlugin {

    public static final String ID = "pdf-tagger";
    public static final String TITLE = "PDF 標籤";
    public static final String TOOLTIP = "幫 PDF 表單標 AcroForm 欄位（本機資料夾直接讀寫）";

    private PdfTaggerPanel panel;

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
        return TabOrder.PDF_TAGGER;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        panel = new PdfTaggerPanel(context == null ? null : context::log);
        return panel;
    }

    @Override
    public void onStop() {
        if (panel != null) {
            panel.stopServer();
        }
    }
}
