package com.example.service;

import com.example.plugin.CloudSaveInfo;
import com.example.plugin.CloudSaves;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 核心給外掛的雲端存檔（#1661）：沿用心跳的伺服器網址、Bearer 密鑰與 {@link HttpClient}（含「信任所有 SSL」）。
 * 沒開雲端連線、沒有網址或密鑰時 {@link #isAvailable()} 為 false；所有錯誤只丟 {@link IOException}，不跳任何視窗。
 */
public final class CloudSaveClient implements CloudSaves {

    static final String PATH = "/api/cloud-saves";
    static final String ACCOUNT_HEADER = "X-Cloud-Save-Account";
    static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final Supplier<String> serverUrl;
    private final Supplier<String> token;
    private final Supplier<HttpClient> http;
    /** 存檔槽（伺服器帳號代號，已正規化），送在 {@code X-Cloud-Save-Account}。 */
    private final String account;

    /**
     * @param serverUrl 目前的雲端網址；沒開雲端時回傳 null
     * @param token     心跳密鑰
     * @param http      共用的 HttpClient
     */
    public CloudSaveClient(Supplier<String> serverUrl, Supplier<String> token, Supplier<HttpClient> http) {
        this(serverUrl, token, http, CloudSaves.DEFAULT_ACCOUNT);
    }

    private CloudSaveClient(Supplier<String> serverUrl, Supplier<String> token, Supplier<HttpClient> http,
                            String account) {
        this.serverUrl = serverUrl;
        this.token = token;
        this.http = http;
        this.account = account;
    }

    /** 存檔槽名稱（中文等會轉成 {@code u-<雜湊>}，見 {@link CloudSaves#accountKey}）。 */
    @Override
    public CloudSaves forAccount(String name) {
        return new CloudSaveClient(serverUrl, token, http, CloudSaves.accountKey(name));
    }

    String account() {
        return account;
    }

    @Override
    public boolean isAvailable() {
        return base() != null && !blank(safe(token)) && safeHttp() != null;
    }

    @Override
    public List<CloudSaveInfo> list() throws IOException {
        HttpResponse<byte[]> r = send(request(PATH).GET());
        if (r.statusCode() != 200) {
            throw failure(r);
        }
        List<CloudSaveInfo> out = new ArrayList<>();
        JsonObject body = parse(r);
        JsonArray slots = body.has("slots") && body.get("slots").isJsonArray() ? body.getAsJsonArray("slots")
                : new JsonArray();
        for (JsonElement e : slots) {
            if (e.isJsonObject()) {
                out.add(info(e.getAsJsonObject()));
            }
        }
        return out;
    }

    @Override
    public byte[] download(String slot) throws IOException {
        HttpResponse<byte[]> r = send(request(slotPath(slot)).GET());
        if (r.statusCode() == 404) {
            return null;
        }
        if (r.statusCode() != 200) {
            throw failure(r);
        }
        return r.body();
    }

    @Override
    public CloudSaveInfo upload(String slot, byte[] zip) throws IOException {
        if (zip == null || zip.length == 0) {
            throw new IOException("存檔內容是空的");
        }
        HttpResponse<byte[]> r = send(request(slotPath(slot))
                .header("Content-Type", "application/zip")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(zip)));
        if (r.statusCode() != 200) {
            throw failure(r);
        }
        return info(parse(r));
    }

    @Override
    public boolean delete(String slot) throws IOException {
        HttpResponse<byte[]> r = send(request(slotPath(slot)).DELETE());
        if (r.statusCode() == 404) {
            return false;
        }
        if (r.statusCode() != 200 && r.statusCode() != 204) {
            throw failure(r);
        }
        return true;
    }

    // ---- 內部 ----

    private String base() {
        String url = safe(serverUrl);
        if (blank(url)) {
            return null;
        }
        url = url.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url.isEmpty() ? null : url;
    }

    private static String slotPath(String slot) throws IOException {
        if (!CloudSaves.isValidSlot(slot)) {
            throw new IOException("槽位名稱不合法：" + slot);
        }
        return PATH + "/" + slot;
    }

    private HttpRequest.Builder request(String path) throws IOException {
        String b = base();
        String t = safe(token);
        if (b == null || blank(t)) {
            throw new IOException("未啟用雲端連線");
        }
        try {
            return HttpRequest.newBuilder(URI.create(b + path))
                    .timeout(TIMEOUT)
                    .header("Authorization", "Bearer " + t.trim())
                    .header(ACCOUNT_HEADER, account);
        } catch (IllegalArgumentException e) {
            throw new IOException("雲端網址不正確：" + b, e);
        }
    }

    private HttpResponse<byte[]> send(HttpRequest.Builder b) throws IOException {
        HttpClient client = safeHttp();
        if (client == null) {
            throw new IOException("未啟用雲端連線");
        }
        try {
            return client.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已取消", e);
        }
    }

    private static JsonObject parse(HttpResponse<byte[]> r) throws IOException {
        try {
            JsonElement e = JsonParser.parseString(new String(r.body(), StandardCharsets.UTF_8));
            if (e.isJsonObject()) {
                return e.getAsJsonObject();
            }
        } catch (RuntimeException ignored) {
            // 落到下面
        }
        throw new IOException("雲端回應格式不正確");
    }

    private static CloudSaveInfo info(JsonObject o) throws IOException {
        if (!o.has("slot")) {
            throw new IOException("雲端回應格式不正確");
        }
        return new CloudSaveInfo(o.get("slot").getAsString(),
                o.has("sizeBytes") ? o.get("sizeBytes").getAsLong() : 0,
                o.has("updatedAt") ? o.get("updatedAt").getAsLong() : 0,
                o.has("sha256") ? o.get("sha256").getAsString() : "");
    }

    private static IOException failure(HttpResponse<byte[]> r) {
        String message = "";
        try {
            JsonElement e = JsonParser.parseString(new String(r.body(), StandardCharsets.UTF_8));
            if (e.isJsonObject() && e.getAsJsonObject().has("message")) {
                message = e.getAsJsonObject().get("message").getAsString();
            }
        } catch (RuntimeException ignored) {
            // 沒有訊息
        }
        switch (r.statusCode()) {
            case 401:
                return new IOException("雲端密鑰不正確");
            case 404:
                return new IOException("伺服器還不支援雲端存檔");
            case 413:
                return new IOException(message.isEmpty() ? "存檔太大" : message);
            case 429:
                return new IOException("操作太頻繁，請稍後再試");
            default:
                return new IOException(message.isEmpty() ? "雲端回應 " + r.statusCode() : message);
        }
    }

    private HttpClient safeHttp() {
        try {
            return http == null ? null : http.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String safe(Supplier<String> s) {
        try {
            return s == null ? null : s.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
