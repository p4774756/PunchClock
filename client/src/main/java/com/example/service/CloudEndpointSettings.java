package com.example.service;

import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;

/**
 * 雲端連線的共用設定（#1368 從 {@code PlaywrightNodeSupport} 拆出來留在主程式）：
 * 目前的 Server 網址、是否信任所有 SSL、這個網址是不是同事的中繼 Proxy。
 * 打卡外掛下載瀏覽器驅動、傳檔走中繼、中繼 Proxy 代抓都讀這裡。
 */
public final class CloudEndpointSettings {

    /** Playwright 官方下載站（中繼 Proxy 代抓瀏覽器驅動時的上游）。 */
    public static final String PLAYWRIGHT_DOWNLOAD_HOST =
            "https://cdn.playwright.dev/dbazure/download/playwright";
    public static final int HTTP_TEMP_REDIRECT = 307;
    public static final int HTTP_PERM_REDIRECT = 308;

    private static volatile boolean trustAllSsl = false;
    private static volatile String serverUrl = "";

    private CloudEndpointSettings() {
    }

    public static void setTrustAllSsl(boolean trust) {
        trustAllSsl = trust;
    }

    public static boolean isTrustAllSsl() {
        return trustAllSsl;
    }

    /** 使用者設定的 Server 網址（去掉結尾斜線）。 */
    public static void setServerUrl(String url) {
        serverUrl = formatServerUrl(url);
    }

    public static String serverUrl() {
        return serverUrl;
    }

    public static String formatServerUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        if (trimmed.endsWith("/")) {
            return trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    /** 目前的 Server 網址若像是同事的中繼 Proxy 就回傳它，否則 {@code null}。 */
    public static String preferredRelayBase() {
        return preferredRelayBase(serverUrl);
    }

    public static String preferredRelayBase(String configured) {
        String base = formatServerUrl(configured);
        if (base.isEmpty()) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (uri.getScheme() == null || uri.getHost() == null) {
            return null;
        }
        if (!isLikelyRelayServer(uri)) {
            return null;
        }
        return base;
    }

    public static boolean isLikelyRelayServer(URI uri) {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (isCloudHost(host)) {
            return false;
        }
        if (isPrivateOrLocalHost(host)) {
            return true;
        }
        // 同事通常把中繼設成 http://區網IP:埠；不要把 https 雲端站當成中繼。
        return "http".equals(scheme);
    }

    public static boolean isCloudHost(String host) {
        return host.equals("onrender.com")
                || host.endsWith(".onrender.com")
                || host.equals("github.com")
                || host.endsWith(".github.com")
                || host.equals("githubusercontent.com")
                || host.endsWith(".githubusercontent.com")
                || host.equals("maven.org")
                || host.endsWith(".maven.org")
                || host.equals("playwright.dev")
                || host.endsWith(".playwright.dev")
                || host.equals("playwright.azureedge.net")
                || host.endsWith(".azureedge.net");
    }

    public static boolean isPrivateOrLocalHost(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        if ("localhost".equalsIgnoreCase(host) || host.endsWith(".local")) {
            return true;
        }
        try {
            InetAddress addr = InetAddress.getByName(host);
            return addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress();
        } catch (Exception ex) {
            return false;
        }
    }

    public static boolean isRedirectStatus(int code) {
        return code == HttpURLConnection.HTTP_MOVED_PERM
                || code == HttpURLConnection.HTTP_MOVED_TEMP
                || code == HttpURLConnection.HTTP_SEE_OTHER
                || code == HTTP_TEMP_REDIRECT
                || code == HTTP_PERM_REDIRECT;
    }
}
