package com.example.plugin.dosbox;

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

    /** 從主程式取得雲端存檔；舊主程式（沒有 API）回傳 {@link #NONE}。 */
    static SaveRemote from(com.example.plugin.PluginContext context) {
        if (context == null) {
            return NONE;
        }
        return CoreSaveRemote.of(context);
    }
}
