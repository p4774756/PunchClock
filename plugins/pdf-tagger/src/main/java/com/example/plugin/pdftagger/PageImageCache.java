package com.example.plugin.pdftagger;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 頁面預覽 PNG 的共用 LRU 快取（只在記憶體，#1536 追加）。
 * 鍵是「檔案路徑 + 修改時間 + 大小 + 頁碼 + 解析度」，所以檔案被改過或存回原檔後，舊圖自然不會再被命中；
 * 另外在存檔時主動移除該檔的舊圖，釋放記憶體。
 */
final class PageImageCache {

    static final class Key {
        final String path;
        final long mtime;
        final long size;
        final int page;
        final int dpi;

        Key(String path, long mtime, long size, int page, int dpi) {
            this.path = path;
            this.mtime = mtime;
            this.size = size;
            this.page = page;
            this.dpi = dpi;
        }

        String etag() {
            return "\"" + Integer.toHexString(Objects.hash(path, mtime, size, page, dpi))
                    + "-" + Long.toHexString(mtime) + "-" + Long.toHexString(size) + "-" + page + "-" + dpi + "\"";
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            Key k = (Key) o;
            return mtime == k.mtime && size == k.size && page == k.page && dpi == k.dpi && path.equals(k.path);
        }

        @Override
        public int hashCode() {
            return Objects.hash(path, mtime, size, page, dpi);
        }
    }

    static final int DEFAULT_MAX_IMAGES = 64;
    static final long DEFAULT_MAX_BYTES = 96L * 1024 * 1024;

    private final int maxImages;
    private final long maxBytes;
    private final LinkedHashMap<Key, byte[]> map = new LinkedHashMap<>(16, 0.75f, true);
    private long bytes;
    private long hits;
    private long misses;

    PageImageCache() {
        this(DEFAULT_MAX_IMAGES, DEFAULT_MAX_BYTES);
    }

    PageImageCache(int maxImages, long maxBytes) {
        this.maxImages = maxImages;
        this.maxBytes = maxBytes;
    }

    synchronized byte[] get(Key key) {
        byte[] v = map.get(key);
        if (v != null) {
            hits++;
        } else {
            misses++;
        }
        return v;
    }

    synchronized void put(Key key, byte[] png) {
        byte[] old = map.put(key, png);
        if (old != null) {
            bytes -= old.length;
        }
        bytes += png.length;
        Iterator<Map.Entry<Key, byte[]>> it = map.entrySet().iterator();
        while (it.hasNext() && (map.size() > maxImages || bytes > maxBytes)) {
            Map.Entry<Key, byte[]> eldest = it.next();
            if (eldest.getKey().equals(key) && map.size() == 1) {
                break;
            }
            bytes -= eldest.getValue().length;
            it.remove();
        }
    }

    /** 移除某個檔案的所有預覽（存回原檔後呼叫）。 */
    synchronized void invalidatePath(String path) {
        Iterator<Map.Entry<Key, byte[]>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Key, byte[]> e = it.next();
            if (e.getKey().path.equals(path)) {
                bytes -= e.getValue().length;
                it.remove();
            }
        }
    }

    synchronized void clear() {
        map.clear();
        bytes = 0;
    }

    synchronized int size() {
        return map.size();
    }

    synchronized long bytes() {
        return bytes;
    }

    synchronized long hits() {
        return hits;
    }

    synchronized long misses() {
        return misses;
    }
}
