package com.example.plugin.quote;

import com.example.plugin.PluginSettings;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/**
 * 自選清單（#1546）：Yahoo 代號一行一個，只存在本機、不上傳。
 * 外掛 API v5 起存在外掛自己的設定檔（#1581）；舊版放在 java.util.prefs，第一次啟動複製過來（舊值保留）。
 */
public final class Watchlist {

    static final String KEY = "symbols";
    static final String LEGACY_PREFS_NODE = "com/example/punchclock/quote";
    private static final int MAX = 50;

    private final Supplier<String> reader;
    private final Consumer<String> writer;
    private final List<String> items = new ArrayList<>();

    /** 正式使用：外掛設定檔；第一次把舊 java.util.prefs 的清單帶過來。 */
    public Watchlist(PluginSettings settings) {
        this(adopted(settings), v -> {
            try {
                settings.putString(KEY, v);
            } catch (IOException e) {
                // 存不了也不影響這次使用；下次啟動回到上次存好的清單
            }
        });
    }

    private static Supplier<String> adopted(PluginSettings settings) {
        settings.adoptOnce("prefs", Watchlist::legacyPrefs);
        return () -> settings.getString(KEY, "");
    }

    static Map<String, String> legacyPrefs() {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            Preferences root = Preferences.userRoot();
            if (root.nodeExists(LEGACY_PREFS_NODE)) {
                String v = root.node(LEGACY_PREFS_NODE).get(KEY, null);
                if (v != null && !v.isBlank()) {
                    out.put(KEY, v);
                }
            }
        } catch (java.util.prefs.BackingStoreException | RuntimeException e) {
            throw new IllegalStateException("讀不到舊設定", e);
        }
        return out;
    }

    Watchlist(Supplier<String> reader, Consumer<String> writer) {
        this.reader = reader;
        this.writer = writer;
        String raw = reader.get();
        if (raw != null) {
            for (String line : raw.split("\n")) {
                String t = line.trim();
                if (!t.isEmpty() && !items.contains(t) && items.size() < MAX) {
                    items.add(t);
                }
            }
        }
    }

    public List<String> list() {
        return Collections.unmodifiableList(items);
    }

    public boolean contains(String symbol) {
        return items.contains(symbol);
    }

    /** 加到最後；已存在或滿了回 false。 */
    public boolean add(String symbol) {
        if (symbol == null || symbol.isEmpty() || items.contains(symbol) || items.size() >= MAX) {
            return false;
        }
        items.add(symbol);
        save();
        return true;
    }

    public void remove(String symbol) {
        if (items.remove(symbol)) {
            save();
        }
    }

    /** 往上（delta=-1）或往下（+1）移一格；回傳新位置，不能移時回原位置。 */
    public int move(String symbol, int delta) {
        int i = items.indexOf(symbol);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= items.size()) {
            return i;
        }
        Collections.swap(items, i, j);
        save();
        return j;
    }

    private void save() {
        writer.accept(String.join("\n", items));
    }
}
