package com.example.plugin.bbs;

import java.io.IOException;

/** BBS 連線（#1656）：WebSocket 或 Telnet。收到的資料與斷線都透過 {@link Listener} 回報（在網路執行緒）。 */
interface Transport {

    interface Listener {
        /** 二進位資料（依目前編碼解碼）。 */
        void onBytes(byte[] data);

        /** 文字資料（WebSocket 文字 frame，已是字元）。 */
        void onText(String text);

        /** 連線結束；{@code reason} 為人看得懂的原因。只會呼叫一次。 */
        void onClosed(String reason);
    }

    /** 送資料給 BBS。 */
    void send(byte[] data) throws IOException;

    /** 閒置保活（WebSocket ping／Telnet NOP），不影響 BBS 畫面。 */
    void keepAlive();

    /** 關閉連線並結束背景執行緒；可重複呼叫。 */
    void close();

    boolean isOpen();
}
