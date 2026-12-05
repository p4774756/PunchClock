package com.example.service;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.http.HttpClient;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Locale;

/**
 * 連雲端伺服器共用的 HTTP 小工具（逾時、HttpClient、信任所有憑證的除錯選項）。
 * 好友心跳外掛、主程式更新下載、插圖圖庫與打卡外掛下載 Playwright 都會用，所以留在核心。
 */
public final class CloudHttp {

    public static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    /** 單檔可達 400 MB，較慢網路需要比一般心跳更長的逾時。 */
    public static final Duration FILE_TRANSFER_TIMEOUT = Duration.ofMinutes(30);

    private CloudHttp() {
    }

    public static HttpClient buildHttpClient(boolean trustAllSsl) {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(CONNECT_TIMEOUT);
        if (trustAllSsl) {
            SSLContext sc = trustAllSslContext();
            if (sc != null) {
                builder.sslContext(sc);
            }
        }
        return builder.build();
    }

    /** 不驗證憑證的 SSLContext（公司 SSL 攔截除錯用）；初始化失敗回 null。 */
    public static SSLContext trustAllSslContext() {
        try {
            TrustManager[] trustAllCerts = new TrustManager[]{
                new X509TrustManager() {
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                    public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                    public void checkServerTrusted(X509Certificate[] certs, String authType) {}
                }
            };
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, trustAllCerts, new java.security.SecureRandom());
            return sc;
        } catch (Exception e) {
            System.err.println("初始化 SSL 繞過失敗: " + e.getMessage());
            return null;
        }
    }

    public static String describeTransferFailure(Throwable ex) {
        Throwable t = ex;
        while (t != null && t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String msg = t == null || t.getMessage() == null || t.getMessage().isBlank()
                ? String.valueOf(ex)
                : t.getMessage().trim();
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("header parser received no bytes") || lower.contains("received no bytes")) {
            return "連線在伺服器回應前被關閉（常見：雲端記憶體不足崩潰、服務重啟或上傳中斷）。請看 Render log。"
                    + " 原始錯誤：" + msg;
        }
        return msg;
    }
}
