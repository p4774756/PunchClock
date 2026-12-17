package com.example.service;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.Map;

/**
 * 心跳與 SSE 被伺服器拒絕時的日誌文字。
 *
 * <p>401 代表連線密鑰／Token 不對；403 多半是這個裝置 ID 已經屬於其他帳號（伺服器回 {@code DEVICE_OWNED}），
 * 兩者要分開說明，不要把 403 也寫成「密鑰不符？」。</p>
 */
final class ServerRejectionText {

    private static final Gson GSON = new Gson();
    private static final Type MAP_TYPE = new TypeToken<Map<String, Object>>() { }.getType();
    /** 伺服器回應內容最多讀這麼多字，避免異常的大回應塞進日誌。 */
    private static final int MAX_BODY_CHARS = 4096;
    private static final int MAX_MESSAGE_CHARS = 200;

    static final String DEVICE_OWNED_FALLBACK = "這個裝置 ID 可能已屬於其他帳號，請在設定裡換一個裝置 ID";

    private ServerRejectionText() {
    }

    /** HTTP POST 心跳收到非 200 時，失敗期間第一行要寫的日誌。 */
    static String heartbeatErrorLine(int statusCode, String body) {
        if (statusCode == 401) {
            return "[警告] [HTTP POST 心跳] 驗證失敗（401），請確認連線密鑰／Token 是否正確";
        }
        if (statusCode == 403) {
            String message = serverMessage(body);
            return "[警告] [HTTP POST 心跳] 伺服器拒絕連線（403）："
                    + (message.isEmpty() ? DEVICE_OWNED_FALLBACK : message);
        }
        return "[警告] [HTTP POST 心跳] 伺服器回應異常，狀態碼：" + statusCode;
    }

    /** SSE 收到 401／403 而退回輪詢時的狀態說明。 */
    static String sseRejectedDetail(int statusCode, String body) {
        if (statusCode == 401) {
            return "伺服器拒絕 SSE 連線（401，密鑰／Token 不符），改用輪詢";
        }
        if (statusCode == 403) {
            String message = serverMessage(body);
            if (message.isEmpty()) {
                message = "此裝置 ID 可能已屬於其他帳號，請在設定裡換一個裝置 ID";
            }
            return "伺服器拒絕 SSE 連線（403）：" + message + "，改用輪詢";
        }
        return "伺服器拒絕 SSE 連線（狀態碼 " + statusCode + "），改用輪詢";
    }

    /** 從 JSON 回應取出 {@code message}；不是 JSON、沒有 message 或解析失敗都回空字串。 */
    static String serverMessage(String body) {
        if (body == null) {
            return "";
        }
        String trimmed = body.trim();
        if (trimmed.isEmpty() || trimmed.charAt(0) != '{') {
            return "";
        }
        if (trimmed.length() > MAX_BODY_CHARS) {
            trimmed = trimmed.substring(0, MAX_BODY_CHARS);
        }
        try {
            Map<String, Object> map = GSON.fromJson(trimmed, MAP_TYPE);
            if (map == null) {
                return "";
            }
            Object message = map.get("message");
            if (!(message instanceof String)) {
                return "";
            }
            String text = ((String) message).replaceAll("\\s+", " ").trim();
            if (text.length() > MAX_MESSAGE_CHARS) {
                text = text.substring(0, MAX_MESSAGE_CHARS) + "…";
            }
            return text;
        } catch (RuntimeException ex) {
            return "";
        }
    }
}
