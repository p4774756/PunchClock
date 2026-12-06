package com.example.plugin;

/**
 * 主視窗分頁排序值（放在外掛 API，外部外掛也能引用）。現有分頁順序為：排程任務、設定、好友與傳檔、系統日誌。
 *
 * <p>「設定」與「系統日誌」屬於核心（不是外掛），但仍要和外掛分頁穿插排序，
 * 所以這裡統一管理數值。外部外掛請用 {@link #EXTERNAL_START} 以上的值，排在內建分頁之後。
 */
public final class TabOrder {

    /** #1368 打卡引擎（背景外掛，沒有分頁；只影響「設定 → 外掛」的排列）。 */
    public static final int PUNCH_IN = 90;
    public static final int SCHEDULE = 100;
    public static final int SETTINGS = 200;
    public static final int PEER_TRANSFER = 300;
    public static final int LOG = 400;
    /** 內建「身分證產生器」，排在系統日誌之後、第三方外掛之前。 */
    public static final int TAIWAN_ID = 1000;
    /** 內建「PDF 標籤」（#1276），排在身分證產生器之後。 */
    public static final int PDF_TAGGER = 1010;
    /** 內建「JSON/SQL 格式化」（#1288），排在 PDF 標籤之後。 */
    public static final int FORMATTER = 1020;
    /** 內建「Git 快捷與 Patch」（#1279），排在格式化之後。 */
    public static final int GIT_TOOLS = 1030;
    /** 內建「像素水族箱」（#1295），排在 Git 之後。 */
    public static final int PIXEL_AQUARIUM = 1040;
    /** 「穴位查找」（#1462），排在水族箱之後。 */
    public static final int ACUPOINTS = 1050;
    /** 第三方外掛預設起點，排在所有內建分頁之後。 */
    public static final int EXTERNAL_START = 2000;

    private TabOrder() {
    }
}
