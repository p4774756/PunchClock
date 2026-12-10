package com.example.plugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

/**
 * 私人雲端遊戲庫（#1665）：外掛把遊戲檔（DOS 的 ZIP、GB／GBC 的 ROM 或 ZIP）傳一次到自家伺服器的
 * {@code /api/cloud-games/{platform}}，每台電腦直接下載快取開玩。核心負責伺服器網址、密鑰與連線設定。
 *
 * <p>上傳下載都是串流（不會整包讀進記憶體），可帶進度回呼 {@code (已傳 bytes, 總 bytes；不知道為 -1)}，
 * 回呼在背景執行緒呼叫。沒啟用雲端連線或離線時 {@link #isAvailable()} 為 {@code false}，其他方法丟 {@link IOException}；
 * 外掛應該靜默隱藏或停用雲端遊戲庫，不要跳窗。所有方法（{@link #isAvailable()} 除外）都會連網，
 * <b>不要在 Swing 事件緒呼叫</b>（用 {@link PluginContext#runInBackground}）。
 */
public interface CloudGames {

    /** DOS 遊戲（ZIP）。 */
    String PLATFORM_DOS = "dos";
    /** GB／GBC 遊戲（.gb／.gbc 或內含 ROM 的 ZIP）。 */
    String PLATFORM_GB = "gb";

    /** 遊戲代號：英數與 {@code . _ -}，1～64 字，不能是 {@code .} 或 {@code ..}。 */
    Pattern GAME_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /** 單款遊戲上限與全部平台加總上限（伺服器預設值）。 */
    long MAX_GAME_BYTES = 50L * 1024 * 1024;
    long MAX_TOTAL_BYTES = 500L * 1024 * 1024;

    static boolean isValidPlatform(String platform) {
        return PLATFORM_DOS.equals(platform) || PLATFORM_GB.equals(platform);
    }

    static boolean isValidId(String id) {
        return id != null && GAME_ID.matcher(id).matches() && !id.equals(".") && !id.equals("..");
    }

    /**
     * 由檔名產生遊戲代號（確定性）：去掉副檔名、轉小寫、非英數 {@code . _ -} 換成 {@code _}；
     * 純中文等轉完是空的就用 {@code g-<sha256 前 12 碼>}。同一個檔名在任何電腦都得到同一個代號。
     */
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

    /** 目前能不能用雲端（有開雲端連線且設好網址與密鑰）。不連網，可在事件緒呼叫。 */
    boolean isAvailable();

    /** 列出某個平台的遊戲。 */
    List<CloudGameInfo> list(String platform) throws IOException;

    /**
     * 串流下載到 {@code target}（先寫暫存檔、完整收到才改名，不會留下半個檔案）。
     *
     * @param progress 進度回呼，可為 {@code null}
     * @return 下載到的摘要；雲端沒有這款遊戲時回傳 {@code null}
     */
    CloudGameInfo download(String platform, String id, Path target, BiConsumer<Long, Long> progress) throws IOException;

    /**
     * 串流上傳（覆蓋同代號）。
     *
     * @param name     顯示名稱（可中文），可為 {@code null}
     * @param progress 進度回呼，可為 {@code null}
     */
    CloudGameInfo upload(String platform, String id, String name, Path source, BiConsumer<Long, Long> progress)
            throws IOException;

    /** 刪除；原本就沒有時回傳 {@code false}。 */
    boolean delete(String platform, String id) throws IOException;

    /** 不能用雲端時的替代品（舊主程式、沒開連線、測試）。 */
    static CloudGames unavailable() {
        return Unavailable.INSTANCE;
    }

    /** {@link #unavailable()} 的實作。 */
    final class Unavailable implements CloudGames {
        static final Unavailable INSTANCE = new Unavailable();

        private Unavailable() {
        }

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public List<CloudGameInfo> list(String platform) throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public CloudGameInfo download(String platform, String id, Path target, BiConsumer<Long, Long> progress)
                throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public CloudGameInfo upload(String platform, String id, String name, Path source,
                                    BiConsumer<Long, Long> progress) throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public boolean delete(String platform, String id) throws IOException {
            throw new IOException("未啟用雲端連線");
        }
    }
}
