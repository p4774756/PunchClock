package com.example.plugin;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 雲端存檔（#1661）：外掛把一包 ZIP 存到自家伺服器的 {@code /api/cloud-saves}，換電腦也能接著玩。
 * 核心負責伺服器網址、密鑰與連線設定（含「信任所有 SSL」），外掛只管打包。
 *
 * <p>沒啟用雲端連線或離線時 {@link #isAvailable()} 為 {@code false}，其他方法丟 {@link IOException}；
 * 外掛應該靜默改用本機存檔，不要跳窗。所有方法都會連網，<b>不要在 Swing 事件緒呼叫</b>
 * （用 {@link PluginContext#runInBackground}）。
 */
public interface CloudSaves {

    /** 槽位名稱：英數與 {@code . _ -}，1～64 字，不能是 {@code .} 或 {@code ..}。 */
    Pattern SLOT_NAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /** 單一槽位上限（伺服器預設值）。 */
    long MAX_SLOT_BYTES = 5L * 1024 * 1024;

    /** 預設存檔槽（帳號）。 */
    String DEFAULT_ACCOUNT = "default";

    /** 可直接使用的存檔槽名稱：英數與 {@code . _ -}，1～32 字。 */
    Pattern READABLE_ACCOUNT = Pattern.compile("[A-Za-z0-9._-]{1,32}");

    /**
     * 使用者輸入的「存檔槽」名稱轉成伺服器帳號代號（確定性）：空白為 {@value #DEFAULT_ACCOUNT}；
     * 純英數 {@code . _ -}（1～32 字）轉小寫直接用；其他（例如中文暱稱「小明」）轉成 {@code u-<sha256 前 16 碼>}。
     * 同一個名稱在任何電腦都得到同一個代號，所以在兩台電腦輸入同一個存檔槽就能接著玩。
     */
    static String accountKey(String name) {
        String n = name == null ? "" : java.text.Normalizer.normalize(name.trim(), java.text.Normalizer.Form.NFC);
        if (n.isEmpty()) {
            return DEFAULT_ACCOUNT;
        }
        if (READABLE_ACCOUNT.matcher(n).matches() && !n.equals(".") && !n.equals("..")) {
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

    static boolean isValidSlot(String slot) {
        return slot != null && SLOT_NAME.matcher(slot).matches() && !slot.equals(".") && !slot.equals("..");
    }

    /** 目前能不能用雲端（有開雲端連線且設好網址與密鑰）。不連網，可在事件緒呼叫。 */
    boolean isAvailable();

    /** 列出這個帳號的所有槽位。 */
    List<CloudSaveInfo> list() throws IOException;

    /** 某個槽位的摘要；沒有就回傳空。 */
    default Optional<CloudSaveInfo> info(String slot) throws IOException {
        for (CloudSaveInfo i : list()) {
            if (i.slot().equals(slot)) {
                return Optional.of(i);
            }
        }
        return Optional.empty();
    }

    /** 下載槽位的 ZIP；雲端沒有這個槽位時回傳 {@code null}。 */
    byte[] download(String slot) throws IOException;

    /** 上傳（覆蓋）槽位的 ZIP，回傳伺服器記下的摘要。 */
    CloudSaveInfo upload(String slot, byte[] zip) throws IOException;

    /** 刪除槽位；原本就沒有時回傳 {@code false}。 */
    boolean delete(String slot) throws IOException;

    /**
     * 改用另一個存檔槽（帳號，見 {@link #accountKey}）的同一組操作。同事各用各的槽就互不覆蓋；
     * 預設實作回傳自己（只有預設槽）。
     */
    default CloudSaves forAccount(String name) {
        return this;
    }

    /** 不能用雲端時的替代品（舊主程式、沒開連線、測試）。 */
    static CloudSaves unavailable() {
        return Unavailable.INSTANCE;
    }

    /** {@link #unavailable()} 的實作。 */
    final class Unavailable implements CloudSaves {
        static final Unavailable INSTANCE = new Unavailable();

        private Unavailable() {
        }

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public List<CloudSaveInfo> list() throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public byte[] download(String slot) throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public CloudSaveInfo upload(String slot, byte[] zip) throws IOException {
            throw new IOException("未啟用雲端連線");
        }

        @Override
        public boolean delete(String slot) throws IOException {
            throw new IOException("未啟用雲端連線");
        }
    }
}
