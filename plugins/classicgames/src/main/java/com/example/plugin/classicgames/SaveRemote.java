package com.example.plugin.classicgames;

import java.io.IOException;

/**
 * 外掛這邊看到的雲端存檔（#1661）。只用 JDK 型別，舊主程式沒有雲端存檔 API 時用 {@link #NONE}（主程式 API 一律用反射呼叫，見 {@link CoreSaveRemote}），
 * 外掛照樣能載入、只是沒有雲端功能。所有方法（{@link #available()} 除外）都會連網，不要在事件緒呼叫。
 */
interface SaveRemote {

    /** 雲端槽位摘要。 */
    final class Meta {
        final long sizeBytes;
        final long updatedAt;
        final String sha256;

        Meta(long sizeBytes, long updatedAt, String sha256) {
            this.sizeBytes = sizeBytes;
            this.updatedAt = updatedAt;
            this.sha256 = sha256 == null ? "" : sha256;
        }
    }

    /** 有開雲端連線（不連網）。 */
    boolean available();

    /** 雲端槽位摘要；沒有回傳 null。 */
    Meta info(String slot) throws IOException;

    /** 下載；沒有回傳 null。 */
    byte[] download(String slot) throws IOException;

    /** 上傳，回傳伺服器記下的摘要。 */
    Meta upload(String slot, byte[] zip) throws IOException;

    SaveRemote NONE = new SaveRemote() {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public Meta info(String slot) throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public byte[] download(String slot) throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public Meta upload(String slot, byte[] zip) throws IOException {
            throw new IOException("未啟用雲端連線");
        }
    };

    /** 改用指定「存檔槽」（同事各用各的槽；兩台電腦輸入同一個槽就能接著玩）。 */
    default SaveRemote forProfile(String name) {
        return this;
    }

    String DEFAULT_PROFILE = "default";

    /**
     * 存檔槽名稱 → 伺服器帳號代號（與主程式 {@code CloudSaves.accountKey} 相同的規則）：空白為 default；
     * 純英數 {@code . _ -}（1～32 字）轉小寫直接用；其他（例如「小明」）轉成 {@code u-<sha256 前 16 碼>}。
     */
    static String profileKey(String name) {
        String n = name == null ? "" : java.text.Normalizer.normalize(name.trim(), java.text.Normalizer.Form.NFC);
        if (n.isEmpty()) {
            return DEFAULT_PROFILE;
        }
        if (n.matches("[A-Za-z0-9._-]{1,32}") && !n.equals(".") && !n.equals("..")) {
            return n.toLowerCase(java.util.Locale.ROOT);
        }
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(n.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("u-");
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 從主程式取得雲端存檔；舊主程式（沒有 API）回傳 {@link #NONE}。 */
    static SaveRemote from(com.example.plugin.PluginContext context) {
        if (context == null) {
            return NONE;
        }
        return CoreSaveRemote.of(context);
    }
}
