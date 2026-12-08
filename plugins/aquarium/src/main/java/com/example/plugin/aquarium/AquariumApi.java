package com.example.plugin.aquarium;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/**
 * 共養魚缸的 HTTP 客戶端：讀 {@code /api/aquarium/state}、送 {@code /api/aquarium/events}（餵食）與 {@code /api/aquarium/fish}（放魚）。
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

    /** 灑指定種類的飼料（flake／shrimp／algae，與網頁共養缸同一組白名單）。 */
    public boolean feed(double x, double y, String foodType) {
        return post("feed", x, y, foodType == null ? "flake" : foodType);
    }

    /** #1440 放魚的回應：status 是 HTTP 狀態碼（201 成功、409 滿了、429 太快）；state 只在成功時有。 */
    public static final class ReleaseResult {
        public final int status;
        public final String message;
        public final AquariumState state;

        ReleaseResult(int status, String message, AquariumState state) {
            this.status = status;
            this.message = message == null ? "" : message;
            this.state = state;
        }

        public boolean ok() {
            return status == 201 || status == 200;
        }
    }

    /**
     * 放一隻想養的幼魚（{@code POST /api/aquarium/fish}；#1489 起只有整缸上限，沒有單一物種上限）。
     * 連不上回傳 null；這是阻塞呼叫，請在背景執行緒用。
     */
    public ReleaseResult release(String species) {
        return release(species, Double.NaN, Double.NaN);
    }

    /** 放魚並附可選的點位（0..1）；NaN 代表不送座標（舊版行為）。 */
    public ReleaseResult release(String species, double nx, double ny) {
        JsonObject o = new JsonObject();
        o.addProperty("species", species);
        o.addProperty("clientId", clientId);
        if (Double.isFinite(nx) && Double.isFinite(ny)) {
            o.addProperty("x", clamp(nx));
            o.addProperty("y", clamp(ny));
        }
        try {
            HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/fish"))
                    .timeout(TIMEOUT).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(o.toString(), StandardCharsets.UTF_8)).build());
            return parseRelease(r.statusCode(), r.body());
        } catch (IOException e) {
            return null;
        }
    }

    static ReleaseResult parseRelease(int status, String body) {
        String message = "";
        AquariumState state = null;
        try {
            JsonElement e = JsonParser.parseString(body == null ? "" : body);
            if (e.isJsonObject()) {
                JsonObject b = e.getAsJsonObject();
                if (b.has("message") && b.get("message").isJsonPrimitive()) {
                    message = b.get("message").getAsString();
                }
                if ((status == 201 || status == 200) && b.has("state") && b.get("state").isJsonObject()) {
                    state = AquariumState.parse(b.get("state").toString());
                }
            }
        } catch (RuntimeException ignored) {
            // 沒有可用的 JSON 本文也沒關係
        }
        return new ReleaseResult(status, message, state);
    }

    /** #1405 潛水艇駕駛動作的回應；status 是 HTTP 狀態碼，body 可能為 null。 */
    public static final class SubResult {
        public final int status;
        public final JsonObject body;

        SubResult(int status, JsonObject body) {
            this.status = status;
            this.body = body;
        }
    }

    /**
     * 送出 claim／pose／release（同網頁 {@code POST /api/aquarium/sub}）。連不上回傳 null。
     * 這是阻塞呼叫，請在背景執行緒用。
     */
    public SubResult subAction(String action, JsonObject payload) {
        JsonObject o = payload == null ? new JsonObject() : payload.deepCopy();
        o.addProperty("clientId", clientId);
        o.addProperty("action", action);
        try {
            HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/sub"))
                    .timeout(TIMEOUT).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(o.toString(), StandardCharsets.UTF_8)).build());
            JsonObject body = null;
            try {
                JsonElement e = JsonParser.parseString(r.body());
                body = e.isJsonObject() ? e.getAsJsonObject() : null;
            } catch (RuntimeException ignored) {
                // 沒有 JSON 本文也沒關係
            }
            return new SubResult(r.statusCode(), body);
        } catch (IOException e) {
            return null;
        }
    }

    /** 開啟 SSE 串流（{@code GET /api/aquarium/stream}）；呼叫端負責讀取與關閉。 */
    public HttpResponse<InputStream> openStream() throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/api/aquarium/stream?clientId=" + clientId))
                .timeout(TIMEOUT).header("Accept", "text/event-stream").GET().build();
        try {
            return http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    public boolean bubble(double x, double y) {
        return post("bubble", x, y, null);
    }

    /** #1467 逗魚（同網頁 poke），x、y 為 0~1；失敗安靜回 false。 */
    public boolean poke(double x, double y) {
        return post("poke", x, y, null);
    }

    /** #1468 發射泡泡魚雷：x、y 為艇鼻位置（0~1），dir 為 -1／1；要先開出自己的潛水艇，失敗安靜回 false。 */
    public boolean torpedo(double x, double y, int dir) {
        String body = String.format(Locale.ROOT, "{\"clientId\":\"%s\",\"type\":\"torpedo\",\"x\":%.4f,\"y\":%.4f,\"dir\":%d}",
                clientId, clamp(x), clamp(y), dir < 0 ? -1 : 1);
        try {
            HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/events"))
                    .timeout(TIMEOUT).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build());
            return r.statusCode() == 204 || r.statusCode() == 200;
        } catch (IOException e) {
            return false;
        }
    }

    /** #1467 刷青苔（同網頁 scrub），x、y 為 0~1；失敗安靜回 false。 */
    public boolean scrub(double x, double y) {
        return post("scrub", x, y, null);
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
