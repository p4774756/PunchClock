package com.example.plugin.ui;

/**
 * 表格、清單的狀態語意色（#1557，外掛 API v4）。外掛只描述「這格是什麼狀態」，
 * 實際顏色由 {@link StateColors} 依底色算出，選取列也一樣清楚。
 */
public enum StateColor {
    /** 上漲（台股慣例：紅）。 */
    UP,
    /** 下跌（台股慣例：綠）。 */
    DOWN,
    /** 成功、上線、正常。 */
    SUCCESS,
    /** 失敗、離線、錯誤。 */
    FAIL,
    /** 警告、注意。 */
    WARNING,
    /** 平盤、未知、一般。 */
    NEUTRAL
}
