package com.example.ui;

import com.example.plugin.PluginCatalog;

/**
 * 「設定 → 外掛」列表的顯示過濾（依外掛狀態）：全部／已安裝／未安裝／有更新。
 * 選擇存在設定檔的 {@code pluginListFilter}（代號見 {@link #id()}），預設「全部」。
 */
public enum PluginStateFilter {
    ALL("all", "全部"),
    INSTALLED("installed", "已安裝"),
    NOT_INSTALLED("not-installed", "未安裝"),
    UPDATABLE("updates", "有更新");

    private final String id;
    private final String label;

    PluginStateFilter(String id, String label) {
        this.id = id;
        this.label = label;
    }

    /** 存進設定檔的代號。 */
    public String id() {
        return id;
    }

    /** 下拉選單上的文字。 */
    public String label() {
        return label;
    }

    /** 依代號（或畫面文字）找過濾；認不得（舊設定檔沒有這欄）一律「全部」。 */
    public static PluginStateFilter fromId(String value) {
        if (value != null) {
            String v = value.trim();
            for (PluginStateFilter f : values()) {
                if (f.id.equalsIgnoreCase(v) || f.label.equals(v)) {
                    return f;
                }
            }
        }
        return ALL;
    }

    /** 這個列種類算不算「已安裝」：本機已有（含已載入）的外掛；官方可下載、已移除、新發現未安裝的都不算。 */
    public static boolean isInstalled(PluginCatalog.RowKind kind) {
        return kind == PluginCatalog.RowKind.ACTIVE;
    }

    /** 這一列在此過濾下是否顯示。 */
    public boolean matches(PluginCatalog.RowKind kind, boolean hasUpdate) {
        switch (this) {
            case INSTALLED:
                return isInstalled(kind);
            case NOT_INSTALLED:
                return !isInstalled(kind);
            case UPDATABLE:
                return isInstalled(kind) && hasUpdate;
            default:
                return true;
        }
    }
}
