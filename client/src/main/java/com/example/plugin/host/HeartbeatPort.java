package com.example.plugin.host;

import java.util.function.Consumer;

/**
 * 雲端心跳的出入口（#1368）。心跳與即時推送在主程式，由設定頁「啟用連線」決定要不要連；
 * 排程外掛與更新檢查只需要「現在連著嗎」和「立刻回報一次」。
 * 尚未連線時 {@link #active()} 為 false，{@link #sendHeartbeat} 不會送出。
 */
public interface HeartbeatPort {

    /** 尚未連線：不回報。 */
    HeartbeatPort NONE = new HeartbeatPort() {
        @Override
        public boolean active() {
            return false;
        }

        @Override
        public void sendHeartbeat(Consumer<String> logger, Consumer<Boolean> statusCallback) {
            if (statusCallback != null) {
                statusCallback.accept(Boolean.FALSE);
            }
        }
    };

    /** 心跳目前有在跑（已連雲端）。 */
    boolean active();

    /** 立刻回報一次；statusCallback 收到是否成功，可為 null。 */
    void sendHeartbeat(Consumer<String> logger, Consumer<Boolean> statusCallback);
}
