package com.example.plugin.quote;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Yahoo Finance chart API（#1546）：台股、美股共用；帶 User-Agent，10 秒逾時。 */
public final class YahooQuoteSource implements QuoteSource {

    static final String BASE = "https://query1.finance.yahoo.com/v8/finance/chart/";
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0 Safari/537.36";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .proxy(java.net.ProxySelector.getDefault() == null ? HttpClient.Builder.NO_PROXY : java.net.ProxySelector.getDefault())
            .build();

    static String url(String symbol, String range) {
        return BASE + URLEncoder.encode(symbol, StandardCharsets.UTF_8) + "?interval=1d&range="
                + URLEncoder.encode(range, StandardCharsets.UTF_8) + "&includePrePost=false";
    }

    @Override
    public ChartData daily(String symbol, String range) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url(symbol, range)))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", UA)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> res;
        try {
            res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已中斷");
        }
        int code = res.statusCode();
        if (code == 404) {
            throw new ChartData.NotFoundException("查無此代號：" + symbol);
        }
        if (code != 200) {
            throw new IOException("行情來源暫時無法連線（HTTP " + code + "）");
        }
        return ChartData.parse(res.body());
    }
}
