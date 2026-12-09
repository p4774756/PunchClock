package com.example.plugin.quote;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * 依名稱查股票（#1556）。先用 {@link #local} 立刻回（台股名單在記憶體），
 * 需要時再用 {@link #remote} 問網路（美股）。
 */
public interface NameSearch {

    /** 本機名單的結果；可在任何執行緒呼叫，不連網。 */
    List<StockEntry> local(String query);

    /** 這個輸入要不要再問網路（含英文字母才需要）。 */
    default boolean needsRemote(String query) {
        return false;
    }

    /** 網路查詢（美股）；背景執行緒呼叫。 */
    default List<StockEntry> remote(String query) throws IOException {
        return Collections.emptyList();
    }

    /** 已知的名稱（台股中文簡稱）；沒有就回 null。不可阻塞，表格繪製時會呼叫。 */
    default String nameOf(String symbol) {
        return null;
    }

    /** 載入名單並在過期時更新；背景執行緒呼叫，可能連網。回傳名單是否有變。 */
    default boolean warmUp() {
        return false;
    }
}
