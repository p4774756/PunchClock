package com.example.service;

import org.junit.Test;

import java.time.Clock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 心跳與 SSE 收到 401／403 時的日誌文字。 */
public class ServerRejectionTextTest {

    private static final String OWNED_BODY =
            "{\"success\":false,\"code\":\"DEVICE_OWNED\",\"message\":\"這個裝置 ID 已經屬於其他帳號，請在設定裡換一個裝置 ID\"}";

    @Test
    public void heartbeat403WithJsonBodyShowsServerMessage() {
        assertEquals("[警告] [HTTP POST 心跳] 伺服器拒絕連線（403）：這個裝置 ID 已經屬於其他帳號，請在設定裡換一個裝置 ID",
                ServerRejectionText.heartbeatErrorLine(403, OWNED_BODY));
        String sseOnly = "{\"success\":false,\"code\":\"DEVICE_OWNED\",\"message\":\"這個裝置 ID 已經屬於其他帳號\"}";
        assertEquals("[警告] [HTTP POST 心跳] 伺服器拒絕連線（403）：這個裝置 ID 已經屬於其他帳號",
                ServerRejectionText.heartbeatErrorLine(403, sseOnly));
    }

    @Test
    public void heartbeat403WithoutReadableBodyFallsBack() {
        String expected = "[警告] [HTTP POST 心跳] 伺服器拒絕連線（403）：" + ServerRejectionText.DEVICE_OWNED_FALLBACK;
        assertEquals(expected, ServerRejectionText.heartbeatErrorLine(403, null));
        assertEquals(expected, ServerRejectionText.heartbeatErrorLine(403, ""));
        assertEquals(expected, ServerRejectionText.heartbeatErrorLine(403, "<html>403 Forbidden</html>"));
        assertEquals(expected, ServerRejectionText.heartbeatErrorLine(403, "{not json"));
        assertEquals(expected, ServerRejectionText.heartbeatErrorLine(403, "{\"success\":false}"));
        assertEquals(expected, ServerRejectionText.heartbeatErrorLine(403, "{\"message\":42}"));
        assertEquals(expected, ServerRejectionText.heartbeatErrorLine(403, "[1,2]"));
    }

    @Test
    public void heartbeat401SaysTokenMismatch() {
        String line = ServerRejectionText.heartbeatErrorLine(401, "{\"message\":\"Unauthorized\"}");
        assertEquals("[警告] [HTTP POST 心跳] 驗證失敗（401），請確認連線密鑰／Token 是否正確", line);
        assertFalse(line.contains("裝置 ID"));
    }

    @Test
    public void heartbeatOtherErrorsKeepOldWording() {
        assertEquals("[警告] [HTTP POST 心跳] 伺服器回應異常，狀態碼：500",
                ServerRejectionText.heartbeatErrorLine(500, OWNED_BODY));
        assertEquals("[警告] [HTTP POST 心跳] 伺服器回應異常，狀態碼：404",
                ServerRejectionText.heartbeatErrorLine(404, null));
    }

    @Test
    public void failurePolicyUsesDetailedLinesAndStillDedups() {
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(Clock.systemDefaultZone(), () -> true);
        assertEquals("[警告] [HTTP POST 心跳] 伺服器拒絕連線（403）：這個裝置 ID 已經屬於其他帳號，請在設定裡換一個裝置 ID",
                policy.onHttpError(403, OWNED_BODY).orElse(""));
        assertFalse("同一段失敗期間不重複寫", policy.onHttpError(403, OWNED_BODY).isPresent());

        HeartbeatFailurePolicy legacy = new HeartbeatFailurePolicy(Clock.systemDefaultZone(), () -> true);
        assertEquals("[警告] [HTTP POST 心跳] 伺服器拒絕連線（403）：" + ServerRejectionText.DEVICE_OWNED_FALLBACK, legacy.onHttpError(403).orElse(""));

        HeartbeatFailurePolicy unauthorized = new HeartbeatFailurePolicy(Clock.systemDefaultZone(), () -> true);
        assertTrue(unauthorized.onHttpError(401, null).orElse("").contains("驗證失敗（401）"));
    }

    @Test
    public void sse403ShowsDeviceOwnedReasonNotSecretMismatch() {
        String detail = ServerRejectionText.sseRejectedDetail(403,
                "{\"success\":false,\"code\":\"DEVICE_OWNED\",\"message\":\"這個裝置 ID 已經屬於其他帳號\"}");
        assertEquals("伺服器拒絕 SSE 連線（403）：這個裝置 ID 已經屬於其他帳號，改用輪詢", detail);
        assertFalse(detail.contains("密鑰"));

        String fallback = "伺服器拒絕 SSE 連線（403）：此裝置 ID 可能已屬於其他帳號，請在設定裡換一個裝置 ID，改用輪詢";
        assertEquals(fallback, ServerRejectionText.sseRejectedDetail(403, null));
        assertEquals(fallback, ServerRejectionText.sseRejectedDetail(403, "oops"));
    }

    @Test
    public void sse401KeepsSecretMismatchWording() {
        String detail = ServerRejectionText.sseRejectedDetail(401, null);
        assertTrue(detail.contains("密鑰／Token 不符"));
        assertFalse(detail.contains("裝置 ID"));
        assertTrue(ServerRejectionText.sseRejectedDetail(418, null).contains("418"));
    }

    @Test
    public void serverMessageIsTrimmedAndBounded() {
        assertEquals("a b", ServerRejectionText.serverMessage("{\"message\":\"  a\\n b \"}"));
        String longMsg = "字".repeat(300);
        String out = ServerRejectionText.serverMessage("{\"message\":\"" + longMsg + "\"}");
        assertEquals(201, out.length());
        assertTrue(out.endsWith("…"));
    }
}
