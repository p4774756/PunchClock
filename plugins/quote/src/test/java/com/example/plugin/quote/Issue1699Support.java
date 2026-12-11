package com.example.plugin.quote;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** #1699 測試用：產生多年歷史的假 K 棒（前半段有極端高點，後半段在較低價區間盤整）。 */
final class Issue1699Support {
    private Issue1699Support() {
    }

    /** 每根一天（週一至週五不管，直接每 86400 秒一根）；從 2020-01-01 UTC 起。 */
    static List<Candle> series(int n, double base, long seed) {
        Random r = new Random(seed);
        List<Candle> out = new ArrayList<>();
        long t = 1_577_836_800L;
        double price = base;
        for (int i = 0; i < n; i++) {
            // 前 1/3 拉到 3 倍高點再回落，之後在 base 附近小幅震盪
            double target = i < n / 3 ? base * (1 + 2.0 * i / (n / 3.0)) : (i < n / 2 ? base * 3 - (i - n / 3.0) * base * 12.0 / n : base);
            price = price + (target - price) * 0.2 + (r.nextDouble() - 0.5) * base * 0.03;
            double open = price;
            double close = price + (r.nextDouble() - 0.5) * base * 0.04;
            double high = Math.max(open, close) + r.nextDouble() * base * 0.015;
            double low = Math.min(open, close) - r.nextDouble() * base * 0.015;
            out.add(new Candle(t, open, high, low, close, 1_000_000L + r.nextInt(9_000_000) * (i < n / 3 ? 5L : 1L)));
            t += 86_400L;
        }
        return out;
    }
}
