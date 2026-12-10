package com.example.plugin.dosbox;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * 外掛這邊看到的私人雲端遊戲庫（#1665）。只用 JDK 型別；主程式的 {@code PluginContext.cloudGames()} 一律用反射呼叫
 * （見 {@link CoreGameRemote}），舊主程式沒有這個 API 時用 {@link #NONE}，外掛照樣能載入、只是沒有雲端遊戲庫。
 * 所有方法（{@link #available()} 除外）都會連網，不要在事件緒呼叫。
 */
interface GameRemote {

    String PLATFORM = "dos";

    /** 雲端遊戲摘要。 */
    final class Game {
        final String id;
        final String name;
        final String ext;
        final long sizeBytes;
        final String sha256;
        final long updatedAt;

        Game(String id, String name, String ext, long sizeBytes, String sha256, long updatedAt) {
            this.id = id;
            this.name = name == null || name.isBlank() ? id : name;
            this.ext = ext == null ? "" : ext;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256 == null ? "" : sha256;
            this.updatedAt = updatedAt;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** 有開雲端連線（不連網）。 */
    boolean available();

    List<Game> list() throws IOException;

    /** 串流下載到 {@code target}；雲端沒有這款遊戲時回傳 null。 */
    Game download(String id, Path target, BiConsumer<Long, Long> progress) throws IOException;

    Game upload(String id, String name, Path source, BiConsumer<Long, Long> progress) throws IOException;

    boolean delete(String id) throws IOException;

    GameRemote NONE = new GameRemote() {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public List<Game> list() throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public Game download(String id, Path target, BiConsumer<Long, Long> progress) throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public Game upload(String id, String name, Path source, BiConsumer<Long, Long> progress) throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public boolean delete(String id) throws IOException {
            throw new IOException("未啟用雲端連線");
        }
    };

    /** 從主程式取得雲端遊戲庫；舊主程式（沒有 API）回傳 {@link #NONE}。 */
    static GameRemote from(com.example.plugin.PluginContext context) {
        if (context == null) {
            return NONE;
        }
        return CoreGameRemote.of(context, PLATFORM);
    }

    /** 與主程式 {@code CloudGames.suggestId} 相同的規則：由檔名產生確定性的遊戲代號。 */
    static String suggestId(String fileName) {
        String n = fileName == null ? "" : java.text.Normalizer.normalize(fileName.trim(), java.text.Normalizer.Form.NFC);
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) {
            n = n.substring(slash + 1);
        }
        int dot = n.lastIndexOf('.');
        String stem = dot > 0 ? n.substring(0, dot) : n;
        String key = stem.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_")
                .replaceAll("_+", "_").replaceAll("^[._]+", "").replaceAll("[._]+$", "");
        boolean meaningful = key.replace("_", "").length() >= Math.max(1, Math.min(3, stem.length()));
        if (key.isEmpty() || !meaningful) {
            try {
                byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(stem.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder("g-");
                for (int i = 0; i < 6; i++) {
                    sb.append(String.format("%02x", h[i]));
                }
                return sb.toString();
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
        return key.length() > 64 ? key.substring(0, 64) : key;
    }
}
