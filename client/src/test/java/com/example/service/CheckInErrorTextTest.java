package com.example.service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CheckInErrorTextTest {

    private static final String EDGE_RAW = "Error { message='Chromium distribution 'msedge' is not found at "
            + "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe\n"
            + "Run \"npx playwright install msedge\"' name='Error' stack='...' }";

    @Test
    public void missingEdgeSaysSoInChineseAndKeepsTheRawErrorAsTechnicalDetail() {
        // 引擎把原始例外截成 100 字再包一層，完整原文在 cause
        RuntimeException wrapped = new RuntimeException(
                "[失敗] 執行過程中發生錯誤：" + EDGE_RAW.substring(0, 100) + "...", new RuntimeException(EDGE_RAW));
        CheckInErrorText.Result result = CheckInErrorText.describe(wrapped);
        assertEquals("找不到 Microsoft Edge，請安裝 Edge，或到排程設定改用其他瀏覽器", result.friendly());
        assertTrue(result.technical().contains("npx playwright install msedge"));
        // 被截短的外層訊息不重複出現
        assertEquals(1, result.technical().split("Chromium distribution", -1).length - 1);
        assertFalse(result.friendly().contains("Error {"));
    }

    @Test
    public void missingChromeAndOtherBrowsers() {
        assertEquals("找不到 Google Chrome，請安裝 Chrome，或到排程設定改用其他瀏覽器",
                CheckInErrorText.friendly("Chromium distribution 'chrome' is not found at /opt/google"));
        assertTrue(CheckInErrorText.friendly("Executable doesn't exist at /x/firefox. Run playwright install")
                .contains("瀏覽器尚未準備好"));
    }

    @Test
    public void timeoutAndMissingElementAndNetwork() {
        assertEquals("網頁載入逾時，請確認網路正常後再試",
                CheckInErrorText.friendly("[失敗] 網頁載入逾時（45 秒）。廣告多的網站可改選 Edge / Chrome（本機）。"));
        assertEquals("網頁操作逾時，請確認網路與網址正常後再試",
                CheckInErrorText.friendly("Timeout 30000ms exceeded."));
        assertEquals("在網頁上找不到目標按鈕，請確認網址與按鈕 ID 是否正確",
                CheckInErrorText.friendly("[失敗] 逾時：找不到可見的目標按鈕（#go）"));
        assertEquals("尚未設定目標按鈕 ID，請到排程設定補上",
                CheckInErrorText.friendly("[失敗] 未設定目標按鈕 ID"));
        assertTrue(CheckInErrorText.friendly("net::ERR_NAME_NOT_RESOLVED at https://example.com/")
                .contains("net::ERR_NAME_NOT_RESOLVED"));
    }

    @Test
    public void unknownErrorsStayShortAndHideUrls() {
        String friendly = CheckInErrorText.friendly("boom at https://secret.example.com/path?token=1 " + "x".repeat(200));
        assertTrue(friendly.startsWith("執行時發生錯誤："));
        assertFalse(friendly.contains("secret.example.com"));
        assertTrue(friendly.length() < 90);
        assertFalse(CheckInErrorText.describe(new RuntimeException("see https://secret.example.com/a")).technical()
                .contains("secret.example.com"));
    }

    @Test
    public void engineReturningFalseUsesTheLastFailureLog() {
        assertEquals("在網頁上找不到目標按鈕，請確認網址與按鈕 ID 是否正確",
                CheckInErrorText.describeLog("[失敗] 逾時：找不到可見的目標按鈕（#go）").friendly());
        assertEquals("這次沒有完成，詳情請看系統日誌", CheckInErrorText.describeLog(null).friendly());
    }

    @Test
    public void technicalDetailIsCapped() {
        assertTrue(CheckInErrorText.describe(new RuntimeException("y".repeat(5000))).technical().length() <= 1501);
    }
}
