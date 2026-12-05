package com.example.service;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * 內網迷你伺服器的設定規則（埠號、Token）。伺服器本身（LanHubService）在好友與傳檔外掛裡，
 * 設定檔的讀寫留在主程式，所以這幾個規則放核心（#1368）。
 */
public final class LanHubSettings {

    public static final int DEFAULT_PORT = 17380;
    public static final int MIN_TOKEN_LENGTH = 8;

    private LanHubSettings() {
    }

    /** 產生一組隨機 Token（給設定頁第一次啟用時用）。 */
    public static String generateToken() {
        byte[] b = new byte[12];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    public static boolean isValidToken(String t) {
        return t != null && t.trim().length() >= MIN_TOKEN_LENGTH && t.trim().equals(t);
    }

    public static int clampPort(int p) {
        return p < 1024 || p > 65535 ? DEFAULT_PORT : p;
    }
}
