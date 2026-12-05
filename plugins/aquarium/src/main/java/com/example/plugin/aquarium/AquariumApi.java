package com.example.plugin.aquarium;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/**
 * 共養魚缸的 HTTP 客戶端：只讀 {@code /api/aquarium/state}、送 {@code /api/aquarium/events}（餵食）。
 * 匿名公開路由，不送 Token 也不送任何本機資訊；clientId 是每次啟動隨機產生的暫時代號。
 */
public final class AquariumApi {

    static final Duration TIMEOUT = Duration.ofSeconds(8);

    private final String base;
    private final HttpClient http;
    private final String clientId = "sys-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);

    private AquariumApi(String base, HttpClient http) {
        this.base = base;
        this.http = http;
    }

    /** 網址不是 http(s) 或空白時回傳 null（代表沒有可連的伺服器）。 */
    public static AquariumApi forUrl(String url) {
        if (url == null) {
            return null;
        }
        String u = url.trim().replaceAll("/+$", "");
        String lower = u.toLowerCase(Locale.ROOT);
        if (!(lower.startsWith("http://") || lower.startsWith("https://")) || URI.create(u).getHost() == null) {
            return null;
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        return new AquariumApi(u, http);
    }

    public String baseUrl() {
        return base;
    }

    public String clientId() {
        return clientId;
    }

    public AquariumState fetchState() throws IOException {
        HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/state"))
                .timeout(TIMEOUT).header("Accept", "application/json").GET().build());
        if (r.statusCode() != 200) {
            throw new IOException("HTTP " + r.statusCode());
        }
        try {
            return AquariumState.parse(r.body());
        } catch (RuntimeException e) {
            throw new IOException("魚缸狀態格式錯誤", e);
        }
    }

    /** 灑飼料；x、y 為 0~1。回傳是否成功（被限流或失敗都安靜回 false）。 */
    public boolean feed(double x, double y) {
        return post("feed", x, y, "flake");
    }

    public boolean bubble(double x, double y) {
        return post("bubble", x, y, null);
    }

    private boolean post(String type, double x, double y, String food) {
        String body = String.format(Locale.ROOT, "{\"clientId\":\"%s\",\"type\":\"%s\",\"x\":%.4f,\"y\":%.4f%s}",
                clientId, type, clamp(x), clamp(y), food == null ? "" : ",\"foodType\":\"" + food + "\"");
        try {
            HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/events"))
                    .timeout(TIMEOUT).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build());
            return r.statusCode() == 204 || r.statusCode() == 200;
        } catch (IOException e) {
            return false;
        }
    }

    private HttpResponse<String> send(HttpRequest req) throws IOException {
        try {
            return http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
