package com.example.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 底部狀態列組字（#1448）：核心的雲端狀態與好友外掛回報的狀態各說各的，
 * 兩邊都可能出現同一句（例如「雲端未啟用」），這裡合併時每一種狀態只留一次。
 * 連線屬核心，外掛只補充自己多出來的資訊。
 */
public final class MainStatusText {

    static final String SEPARATOR = "  ·  ";

    private MainStatusText() {
    }

    /**
     * @param cloud 核心的雲端狀態（不可為 null）
     * @param plugin 外掛回報的狀態；可為 null 或空，內部可用「 · 」分成多段
     */
    public static String compose(String cloud, String plugin) {
        String core = cloud == null ? "" : cloud.trim();
        if (plugin == null || plugin.isBlank()) {
            return core;
        }
        List<String> coreParts = split(core);
        List<String> extra = new ArrayList<>();
        for (String part : split(plugin)) {
            if (coreParts.contains(part) || extra.contains(part)) {
                continue;
            }
            // 核心只說「連線中…」，外掛說得更詳細（「連線中…（等待…）」）時，用詳細的那句取代，不重複
            int same = indexOfPrefixOf(coreParts, part);
            if (same >= 0) {
                coreParts.set(same, part);
                continue;
            }
            extra.add(part);
        }
        String head = String.join(" · ", coreParts);
        return extra.isEmpty() ? head : head + SEPARATOR + String.join(" · ", extra);
    }

    private static int indexOfPrefixOf(List<String> coreParts, String longer) {
        for (int i = 0; i < coreParts.size(); i++) {
            String c = coreParts.get(i);
            if (!c.isEmpty() && c.endsWith("…") && longer.startsWith(c) && longer.length() > c.length()) {
                return i;
            }
        }
        return -1;
    }

    private static List<String> split(String text) {
        List<String> parts = new ArrayList<>();
        for (String raw : text.split("·")) {
            String t = raw.trim();
            if (!t.isEmpty()) {
                parts.add(t);
            }
        }
        return parts;
    }
}
