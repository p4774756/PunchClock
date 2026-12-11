package com.example.plugin.quote;

import java.io.IOException;

/** 基本面來源（#1690）；背景執行緒呼叫，可能連網。查不到就回空資料，不要丟例外給畫面。 */
interface FundamentalsSource {

    Fundamentals fetch(String symbol) throws IOException;
}
