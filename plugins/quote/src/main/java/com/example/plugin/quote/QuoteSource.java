package com.example.plugin.quote;

import java.io.IOException;

/**
 * 行情來源（#1546）。目前用 {@link YahooQuoteSource}；之後若辦公室網路擋外部網域，
 * 可另做一個走 server 代理的實作換上，畫面不用改。
 */
public interface QuoteSource {

    /** 抓日 K（interval=1d），range 為 Yahoo 範圍字串（5d、1y、5y、10y…）。 */
    ChartData daily(String symbol, String range) throws IOException;
}
