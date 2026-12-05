package com.example.plugin.peers;

import com.example.PeerFileRules;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * #1282 直傳進度的文字：已傳／總大小、速率、預估剩餘時間。純邏輯，方便單元測試。
 */
public final class TransferStats {

    /** 取最近這段時間內的樣本算速率，避免瞬間抖動。 */
    static final long WINDOW_MS = 4_000L;
    /** 樣本跨度不到這個值就先不顯示速率（剛開始傳）。 */
    static final long MIN_SPAN_MS = 500L;

    private final ArrayDeque<long[]> samples = new ArrayDeque<>();
    private double lastRate;

    public void reset() {
        samples.clear();
        lastRate = 0d;
    }

    /** 記一筆進度，回傳目前速率（bytes/s），還算不出來回 0。 */
    public double record(long done, long nowMs) {
        samples.addLast(new long[]{nowMs, done});
        while (samples.size() > 2 && nowMs - samples.peekFirst()[0] > WINDOW_MS) {
            samples.removeFirst();
        }
        long[] first = samples.peekFirst();
        long span = nowMs - first[0];
        if (span >= MIN_SPAN_MS && done >= first[1]) {
            lastRate = (done - first[1]) * 1000d / span;
        }
        return lastRate;
    }

    public double rate() {
        return lastRate;
    }

    /** 例如 {@code 4.2 MB/s}；沒有速率回空字串。 */
    public static String formatRate(double bytesPerSecond) {
        if (!(bytesPerSecond > 0d)) {
            return "";
        }
        if (bytesPerSecond < 1024d) {
            return String.format(Locale.ROOT, "%.0f B/s", bytesPerSecond);
        }
        if (bytesPerSecond < 1024d * 1024d) {
            return String.format(Locale.ROOT, "%.1f KB/s", bytesPerSecond / 1024d);
        }
        return String.format(Locale.ROOT, "%.1f MB/s", bytesPerSecond / (1024d * 1024d));
    }

    /** 剩餘秒數的人話：55 秒／1 分 5 秒／2 時 3 分。 */
    public static String formatEta(long seconds) {
        long s = Math.max(1L, seconds);
        long h = s / 3600L;
        long m = (s % 3600L) / 60L;
        long sec = s % 60L;
        if (h > 0) {
            return h + " 時 " + m + " 分";
        }
        if (m > 0) {
            return m + " 分 " + sec + " 秒";
        }
        return sec + " 秒";
    }

    /** 單行完整描述：接收中 5% · 12.1 MB / 243.2 MB · 4.2 MB/s · 剩約 55 秒。 */
    public static String statusLine(boolean outbound, long done, long total, double rate) {
        return head(outbound, done, total) + " · " + tail(done, total, rate);
    }

    /** 第一行：接收中 5% · 12.1 MB / 243.2 MB。 */
    public static String head(boolean outbound, long done, long total) {
        int percent = (int) Math.min(100L, (done * 100L) / Math.max(1L, total));
        return (outbound ? "傳送中 " : "接收中 ") + percent + "% · "
                + PeerFileRules.formatSize(done) + " / " + PeerFileRules.formatSize(total);
    }

    /** 第二行：4.2 MB/s · 剩約 55 秒（算不出來時顯示「計算速度中…」）。 */
    public static String tail(long done, long total, double rate) {
        if (!(rate > 0d)) {
            return "計算速度中…";
        }
        long remaining = Math.max(0L, total - done);
        long eta = (long) Math.ceil(remaining / rate);
        return formatRate(rate) + " · 剩約 " + formatEta(eta);
    }
}
