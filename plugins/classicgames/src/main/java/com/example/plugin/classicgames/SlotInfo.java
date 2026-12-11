package com.example.plugin.classicgames;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 雲端存檔槽的顯示資訊（#1709）：選單標籤（{@code 存檔一（12/11 16:44 · 2 檔）}）與選中槽位下方的摘要。
 * 時間、大小來自雲端槽位摘要；檔名來自存檔 ZIP 的條目（舊存檔或還沒讀到時為 null，只顯示時間與大小）。
 */
final class SlotInfo {

    /** 這個槽位沒有雲端存檔。 */
    static final SlotInfo EMPTY = new SlotInfo(false, 0, 0, null);
    static final String EMPTY_TEXT = "此槽位目前沒有雲端存檔";
    /** 摘要最多列出幾個檔名。 */
    static final int MAX_NAMES = 2;

    final boolean present;
    final long updatedAt;
    final long sizeBytes;
    /** 存檔檔名（相對路徑）；不知道時為 null。 */
    final List<String> names;

    private SlotInfo(boolean present, long updatedAt, long sizeBytes, List<String> names) {
        this.present = present;
        this.updatedAt = updatedAt;
        this.sizeBytes = sizeBytes;
        this.names = names == null || names.isEmpty() ? null : Collections.unmodifiableList(new ArrayList<>(names));
    }

    static SlotInfo of(long updatedAt, long sizeBytes, List<String> names) {
        return new SlotInfo(true, updatedAt, sizeBytes, names);
    }

    static SlotInfo of(SaveRemote.Meta m, List<String> names) {
        return of(m.updatedAt, m.sizeBytes, names);
    }

    SlotInfo withNames(List<String> n) {
        return present ? new SlotInfo(true, updatedAt, sizeBytes, n) : this;
    }

    /** 選單標籤：{@code 存檔一（12/11 16:44 · 2 檔）}；沒有檔名資料時改顯示大小，空槽顯示「（空）」。 */
    static String label(String base, SlotInfo info, ZoneId zone, long now) {
        if (info == null) {
            return base;
        }
        if (!info.present) {
            return base + "（空）";
        }
        return base + "（" + timeText(info.updatedAt, zone, now) + " · "
                + (info.names == null ? sizeText(info.sizeBytes) : info.names.size() + " 檔") + "）";
    }

    /** 選中槽位下方的一行摘要。 */
    static String summary(SlotInfo info, ZoneId zone, long now) {
        if (info == null) {
            return " ";
        }
        if (!info.present) {
            return EMPTY_TEXT;
        }
        StringBuilder sb = new StringBuilder("最後更新 ").append(timeText(info.updatedAt, zone, now))
                .append(" · ").append(sizeText(info.sizeBytes));
        if (info.names != null) {
            sb.append(" · ");
            int shown = Math.min(MAX_NAMES, info.names.size());
            for (int i = 0; i < shown; i++) {
                if (i > 0) {
                    sb.append('、');
                }
                sb.append(shortName(info.names.get(i)));
            }
            if (info.names.size() > shown) {
                sb.append(" 等 ").append(info.names.size()).append(" 個檔");
            }
        }
        return sb.toString();
    }

    /** 本地時間：今年顯示 {@code 12/11 16:44}，其他年份加上年份。 */
    static String timeText(long epochMs, ZoneId zone, long now) {
        ZonedDateTime t = Instant.ofEpochMilli(epochMs).atZone(zone);
        ZonedDateTime n = Instant.ofEpochMilli(now).atZone(zone);
        return t.format(DateTimeFormatter.ofPattern(t.getYear() == n.getYear() ? "MM/dd HH:mm" : "yyyy/MM/dd HH:mm",
                Locale.ROOT));
    }

    static String sizeText(long bytes) {
        if (bytes < 1024) {
            return Math.max(0, bytes) + " B";
        }
        if (bytes < 1024 * 1024) {
            return Math.max(1, Math.round(bytes / 1024.0)) + " KB";
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
    }

    private static String shortName(String path) {
        String p = path.replace('\\', '/');
        int i = p.lastIndexOf('/');
        return i >= 0 ? p.substring(i + 1) : p;
    }

    /** 讀 ZIP 裡遊戲認得的存檔檔名（只讀條目名稱，不解壓內容）；讀不出來回傳空清單。 */
    static List<String> zipNames(byte[] zip, Predicate<String> isSave) {
        List<String> out = new ArrayList<>();
        if (zip == null) {
            return out;
        }
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                String name = e.getName().replace('\\', '/');
                if (!e.isDirectory() && isSave.test(name)) {
                    out.add(name);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // 壞掉的 ZIP：當作沒有檔名資料
        }
        Collections.sort(out);
        return out;
    }
}
