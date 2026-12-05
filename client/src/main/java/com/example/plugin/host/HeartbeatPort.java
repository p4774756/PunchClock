package com.example.plugin.host;

import java.util.function.Consumer;

/**
 * 雲端心跳的出入口（#1368）。心跳本身（連線、好友在線、聊天、收送檔）在好友與傳檔外掛裡；
 * 排程外掛與更新檢查只需要「現在連著嗎」和「立刻回報一次」。
 * 外掛沒裝時用 {@link #NONE}：什麼都不連、什麼都不做。
 */
public interface HeartbeatPort {

    /** 沒有好友外掛：不連線、不回報。 */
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
