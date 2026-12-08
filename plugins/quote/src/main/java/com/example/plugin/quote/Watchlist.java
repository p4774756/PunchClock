package com.example.plugin.quote;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/** 自選清單（#1546）：Yahoo 代號一行一個，存在本機 java.util.prefs，不上傳。 */
public final class Watchlist {

    private static final String KEY = "symbols";
    private static final int MAX = 50;

    private final Supplier<String> reader;
    private final Consumer<String> writer;
    private final List<String> items = new ArrayList<>();

    public Watchlist() {
        this(() -> prefs().get(KEY, ""), v -> prefs().put(KEY, v));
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

    private static Preferences prefs() {
        return Preferences.userRoot().node("com/example/punchclock/quote");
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
