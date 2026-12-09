package com.example.plugin;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * 外掛自己的簡單設定（#1581，外掛 API v5）：字串、整數、布林的 key/value，存成外掛資料夾裡的
 * {@value #FILE_NAME}（UTF-8 properties）。
 *
 * <p>每次 {@code put}／{@code remove} 立刻寫檔，而且是原子寫入：先寫同資料夾的暫存檔再改名蓋過去，
 * 寫到一半當機也不會留下半個檔案。讀不到或格式壞掉時當作空設定，不丟例外。執行緒安全。
 */
public final class PluginSettings {

    /** 設定檔檔名（放在 {@link PluginContext#dataDir()} 底下）。 */
    public static final String FILE_NAME = "settings.properties";

    private final Path file;
    private final Properties values = new Properties();
    private boolean loaded;

    public PluginSettings(Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    /** 指定資料夾裡的 {@value #FILE_NAME}。 */
    public static PluginSettings inDir(Path dir) {
        return new PluginSettings(Objects.requireNonNull(dir, "dir").resolve(FILE_NAME));
    }

    public Path file() {
        return file;
    }

    public synchronized String getString(String key, String fallback) {
        load();
        String v = values.getProperty(key);
        return v == null ? fallback : v;
    }

    public synchronized int getInt(String key, int fallback) {
        String v = getString(key, null);
        if (v == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public synchronized boolean getBoolean(String key, boolean fallback) {
        String v = getString(key, null);
        if (v == null) {
            return fallback;
        }
        String t = v.trim();
        if ("true".equalsIgnoreCase(t)) {
            return true;
        }
        if ("false".equalsIgnoreCase(t)) {
            return false;
        }
        return fallback;
    }

    public synchronized boolean contains(String key) {
        load();
        return values.containsKey(key);
    }

    /** 目前所有的 key（排序後的唯讀複本）。 */
    public synchronized Set<String> keys() {
        load();
        return Collections.unmodifiableSet(new TreeSet<>(values.stringPropertyNames()));
    }

    /** 存一個字串；{@code value} 為 {@code null} 等同 {@link #remove}。寫檔失敗丟 {@link IOException}，記憶體內的值維持不變。 */
    public synchronized void putString(String key, String value) throws IOException {
        Objects.requireNonNull(key, "key");
        load();
        String before = values.getProperty(key);
        if (value == null) {
            if (before == null) {
                return;
            }
            values.remove(key);
        } else {
            if (value.equals(before)) {
                return;
            }
            values.setProperty(key, value);
        }
        try {
            save();
        } catch (IOException | RuntimeException e) {
            if (before == null) {
                values.remove(key);
            } else {
                values.setProperty(key, before);
            }
            throw e;
        }
    }

    public synchronized void putInt(String key, int value) throws IOException {
        putString(key, Integer.toString(value));
    }

    public synchronized void putBoolean(String key, boolean value) throws IOException {
        putString(key, Boolean.toString(value));
    }

    public synchronized void remove(String key) throws IOException {
        putString(key, null);
    }

    /**
     * 一次寫入多個值（只寫一次檔）。用在第一次從舊位置搬設定過來。
     * {@code null} 值代表刪除該 key。
     */
    public synchronized void putAll(java.util.Map<String, String> entries) throws IOException {
        load();
        Properties before = new Properties();
        before.putAll(values);
        for (java.util.Map.Entry<String, String> e : entries.entrySet()) {
            if (e.getValue() == null) {
                values.remove(e.getKey());
            } else {
                values.setProperty(e.getKey(), e.getValue());
            }
        }
        try {
            save();
        } catch (IOException | RuntimeException ex) {
            values.clear();
            values.putAll(before);
            throw ex;
        }
    }

    /** {@link #adoptOnce} 記錄「已經搬過」用的 key 前綴。 */
    public static final String MIGRATED_PREFIX = "migrated.";

    /**
     * 第一次啟動時把舊位置的設定（例如 {@code java.util.prefs}）搬進來，只做一次：
     * 已經有的 key 不覆蓋，搬完記下 {@code migrated.<source>=true}。舊位置的資料不刪除
     * （使用者退回舊版外掛時照樣讀得到）。讀舊資料失敗時不記號，下次再試。
     *
     * @return 這次是否真的搬了（含舊資料是空的情況）
     */
    public synchronized boolean adoptOnce(String source, java.util.function.Supplier<java.util.Map<String, String>> legacy) {
        String marker = MIGRATED_PREFIX + Objects.requireNonNull(source, "source");
        if (getBoolean(marker, false)) {
            return false;
        }
        java.util.Map<String, String> old;
        try {
            old = legacy.get();
        } catch (RuntimeException e) {
            return false;
        }
        java.util.Map<String, String> todo = new java.util.LinkedHashMap<>();
        if (old != null) {
            for (java.util.Map.Entry<String, String> e : old.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !values.containsKey(e.getKey())) {
                    todo.put(e.getKey(), e.getValue());
                }
            }
        }
        todo.put(marker, "true");
        try {
            putAll(todo);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(in);
        } catch (IOException | IllegalArgumentException e) {
            values.clear();
        }
    }

    private void save() throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, "." + file.getFileName() + "-", ".tmp");
        try {
            try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                Properties sorted = new SortedProperties();
                sorted.putAll(values);
                sorted.store(out, null);
            }
            moveAtomically(tmp, file);
            tmp = null;
        } finally {
            if (tmp != null) {
                Files.deleteIfExists(tmp);
            }
        }
    }

    /** 同資料夾改名；檔案系統不支援原子改名時退回一般取代。 */
    static void moveAtomically(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 依 key 排序輸出，檔案內容穩定、好比對。 */
    private static final class SortedProperties extends Properties {
        private static final long serialVersionUID = 1L;

        @Override
        public synchronized java.util.Set<java.util.Map.Entry<Object, Object>> entrySet() {
            java.util.TreeMap<Object, Object> sorted = new java.util.TreeMap<>(
                    (a, b) -> String.valueOf(a).compareTo(String.valueOf(b)));
            for (java.util.Map.Entry<Object, Object> e : super.entrySet()) {
                sorted.put(e.getKey(), e.getValue());
            }
            return Collections.synchronizedSet(new java.util.LinkedHashSet<>(sorted.entrySet()));
        }
    }
}
