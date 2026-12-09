package com.example.server.web;

import com.example.BuildInfo;
import com.example.ClientUpdatePolicy;
import com.example.server.ClientRelease;
import com.example.server.store.ClientReleaseService;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import io.javalin.http.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * #1488 開雲端的桌面端改從雲端取外掛清單與外掛 jar，不直接連 GitHub。
 * 伺服器向最新 Release 抓 {@code plugins.json} 與清單內的外掛 jar，驗過 sha256 後轉給桌面端；
 * 只轉清單裡列出的檔案，不是任意網址代理。
 *
 * <p>#1543 外掛獨立發版：清單先抓固定的 {@code plugins} Release，抓不到或內容不對才退回最新主程式 Release
 * 附的清單。固定網址不會因發版而變，所以清單改用 {@link #MANIFEST_TTL_MS} 時效快取；兩邊都失敗時沿用上次成功的清單。
 */
public final class ClientPluginRoutes {

    public static final String MANIFEST_PATH = "/api/client-update/plugins.json";
    public static final String PLUGIN_PATH_PREFIX = "/api/client-update/plugins/";

    static final int MAX_MANIFEST_BYTES = 256 * 1024;
    static final long MAX_PLUGIN_BYTES = 32L * 1024 * 1024;
    /** 記憶體快取上限（外掛 jar 合計）。 */
    static final long MAX_CACHE_BYTES = 24L * 1024 * 1024;
    /** #1543 清單快取時效：外掛發版後幾分鐘內就看得到。 */
    static final long MANIFEST_TTL_MS = 3L * 60L * 1000L;
    private static final Pattern PLUGIN_FILE = Pattern.compile(
            Pattern.quote(ClientUpdatePolicy.PLUGIN_JAR_PREFIX) + "[a-z0-9][a-z0-9._-]{0,80}\\.jar");

    /** 從 GitHub 抓檔案（測試可換）。 */
    public interface Fetcher {
        byte[] fetch(String url, long maxBytes) throws IOException, InterruptedException;
    }

    private final ClientReleaseService releases;
    private final Fetcher fetcher;
    private final String fixedManifestUrl;
    private final java.util.function.LongSupplier clock;
    private final Object lock = new Object();
    private String cachedManifestUrl = "";
    private long cachedManifestAt;
    private String cachedManifestBody = "";
    private Map<String, JsonObject> cachedEntries = Map.of();
    private final LinkedHashMap<String, byte[]> jarCache = new LinkedHashMap<>(16, 0.75f, true);
    private long jarCacheBytes;

    public ClientPluginRoutes(ClientReleaseService releases) {
        this(releases, defaultFetcher());
    }

    public ClientPluginRoutes(ClientReleaseService releases, Fetcher fetcher) {
        this(releases, fetcher, ClientUpdatePolicy.PLUGINS_RELEASE_MANIFEST_URL, System::currentTimeMillis);
    }

    /** 測試用：可換固定清單網址與時鐘。 */
    ClientPluginRoutes(ClientReleaseService releases, Fetcher fetcher, String fixedManifestUrl,
                       java.util.function.LongSupplier clock) {
        this.releases = releases == null ? ClientReleaseService.fixed(ClientRelease.NONE) : releases;
        this.fetcher = fetcher;
        this.fixedManifestUrl = fixedManifestUrl == null ? "" : fixedManifestUrl.trim();
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    public void register(Javalin app) {
        app.get(MANIFEST_PATH, this::manifest);
        app.get(PLUGIN_PATH_PREFIX + "{file}", this::plugin);
    }

    private void manifest(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        String body;
        try {
            body = loadManifest().body;
        } catch (NotFound ex) {
            ctx.status(404).json(Map.of("success", false, "message", ex.getMessage()));
            return;
        } catch (Exception ex) {
            ctx.status(502).json(Map.of("success", false, "message", "暫時無法取得外掛清單"));
            return;
        }
        ctx.contentType("application/json; charset=utf-8");
        ctx.result(body);
    }

    private void plugin(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        String file = ctx.pathParam("file");
        if (file == null || !PLUGIN_FILE.matcher(file).matches()) {
            ctx.status(404).json(Map.of("success", false, "message", "找不到這個外掛"));
            return;
        }
        byte[] bytes;
        try {
            bytes = loadPlugin(file);
        } catch (NotFound ex) {
            ctx.status(404).json(Map.of("success", false, "message", ex.getMessage()));
            return;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            ctx.status(502).json(Map.of("success", false, "message", "暫時無法下載外掛"));
            return;
        } catch (Exception ex) {
            ctx.status(502).json(Map.of("success", false, "message", "暫時無法下載外掛"));
            return;
        }
        // 手動 Content-Length 時不可讓 Javalin 再 gzip，否則標頭是原始大小、內容卻被壓縮而下載被截斷（#1558）。
        ctx.minSizeForCompression(Integer.MAX_VALUE);
        ctx.contentType("application/java-archive");
        ctx.header("Content-Length", String.valueOf(bytes.length));
        ctx.header("Content-Disposition", "attachment; filename=\"" + file + "\"");
        ctx.result(bytes);
    }

    private static final class Manifest {
        final String body;
        final Map<String, JsonObject> entries;

        Manifest(String body, Map<String, JsonObject> entries) {
            this.body = body;
            this.entries = entries;
        }
    }

    private static final class NotFound extends IOException {
        NotFound(String message) {
            super(message);
        }
    }

    private Manifest loadManifest() throws IOException, InterruptedException {
        long now = clock.getAsLong();
        synchronized (lock) {
            if (!cachedManifestBody.isEmpty() && now - cachedManifestAt < MANIFEST_TTL_MS) {
                return new Manifest(cachedManifestBody, cachedEntries);
            }
        }
        // #1543 先抓固定的 plugins Release。
        if (ClientUpdatePolicy.isAllowedClientUpdateUrl(fixedManifestUrl)) {
            try {
                return fetchAndCache(fixedManifestUrl, now);
            } catch (InterruptedException ex) {
                throw ex;
            } catch (Exception ignored) {
                // 退回最新主程式 Release 附的清單
            }
        }
        try {
            ClientRelease release = releases.get(Instant.now().toEpochMilli());
            if (!release.isAvailable() || !release.hasPluginsManifest()) {
                throw new NotFound("最新版沒有外掛清單");
            }
            String url = release.pluginsManifestUrl();
            if (!ClientUpdatePolicy.isAllowedClientUpdateUrl(url)) {
                throw new NotFound("外掛清單位址不正確");
            }
            return fetchAndCache(url, now);
        } catch (IOException ex) {
            synchronized (lock) {
                if (!cachedManifestBody.isEmpty()) {
                    // 兩邊都失敗：沿用上次成功的清單，下次時效到了再試
                    cachedManifestAt = now;
                    return new Manifest(cachedManifestBody, cachedEntries);
                }
            }
            throw ex;
        }
    }

    private Manifest fetchAndCache(String url, long now) throws IOException, InterruptedException {
        byte[] raw = fetcher.fetch(url, MAX_MANIFEST_BYTES);
        String body = new String(raw, StandardCharsets.UTF_8);
        Map<String, JsonObject> entries = parseEntries(body);
        synchronized (lock) {
            cachedManifestUrl = url;
            cachedManifestAt = now;
            cachedManifestBody = body;
            cachedEntries = entries;
        }
        return new Manifest(body, entries);
    }

    /** 測試用：目前快取的清單來源網址。 */
    String cachedManifestUrlForTests() {
        synchronized (lock) {
            return cachedManifestUrl;
        }
    }

    /** 清單裡的外掛：檔名 → 項目（含 url、sha256、size）。 */
    static Map<String, JsonObject> parseEntries(String body) throws IOException {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(body == null ? "" : body);
        } catch (RuntimeException ex) {
            throw new IOException("plugins.json", ex);
        }
        if (!parsed.isJsonObject() || !parsed.getAsJsonObject().has("plugins")
                || !parsed.getAsJsonObject().get("plugins").isJsonArray()) {
            throw new IOException("plugins.json");
        }
        JsonArray plugins = parsed.getAsJsonObject().getAsJsonArray("plugins");
        Map<String, JsonObject> out = new LinkedHashMap<>();
        for (JsonElement el : plugins) {
            if (el == null || !el.isJsonObject()) {
                continue;
            }
            JsonObject entry = el.getAsJsonObject();
            String url = text(entry, "url");
            String name = lastSegment(url);
            if (!text(entry, "file").isEmpty()) {
                name = text(entry, "file");
            }
            if (PLUGIN_FILE.matcher(name).matches() && name.equals(lastSegment(url))) {
                out.put(name, entry);
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private byte[] loadPlugin(String file) throws IOException, InterruptedException {
        Manifest manifest = loadManifest();
        JsonObject entry = manifest.entries.get(file);
        if (entry == null) {
            throw new NotFound("找不到這個外掛");
        }
        String url = text(entry, "url");
        String sha = BuildInfo.normalizeDigest(text(entry, "sha256"));
        if (!ClientUpdatePolicy.isAllowedClientUpdateUrl(url) || sha.isEmpty()) {
            throw new NotFound("外掛清單內容不正確");
        }
        synchronized (lock) {
            byte[] hit = jarCache.get(sha);
            if (hit != null) {
                return hit;
            }
        }
        byte[] bytes = fetcher.fetch(url, MAX_PLUGIN_BYTES);
        if (!sha.equals(sha256(bytes))) {
            throw new IOException("外掛 sha256 不符");
        }
        remember(sha, bytes);
        return bytes;
    }

    private void remember(String sha, byte[] bytes) {
        if (bytes.length > MAX_CACHE_BYTES) {
            return;
        }
        synchronized (lock) {
            if (jarCache.put(sha, bytes) == null) {
                jarCacheBytes += bytes.length;
            }
            var it = jarCache.entrySet().iterator();
            while (jarCacheBytes > MAX_CACHE_BYTES && it.hasNext()) {
                Map.Entry<String, byte[]> eldest = it.next();
                if (eldest.getKey().equals(sha)) {
                    continue;
                }
                jarCacheBytes -= eldest.getValue().length;
                it.remove();
            }
        }
    }

    static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (Exception ex) {
            return "";
        }
    }

    private static String lastSegment(String url) {
        if (url == null) {
            return "";
        }
        int slash = url.lastIndexOf('/');
        return slash < 0 ? url : url.substring(slash + 1);
    }

    private static String text(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return "";
        }
        try {
            return obj.get(key).getAsString().trim();
        } catch (RuntimeException ex) {
            return "";
        }
    }

    private static Fetcher defaultFetcher() {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        return (url, maxBytes) -> {
            HttpResponse<InputStream> response = http.send(HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(60))
                            .header("User-Agent", "PunchClock")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200) {
                    throw new IOException("http " + response.statusCode());
                }
                URI finalUri = response.uri();
                if (finalUri == null || !ClientUpdatePolicy.isAllowedGithubHost(finalUri.getHost())) {
                    throw new IOException("redirect host");
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16 * 1024];
                long total = 0;
                int n;
                while ((n = in.read(buf)) >= 0) {
                    total += n;
                    if (total > maxBytes) {
                        throw new IOException("too large");
                    }
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            }
        };
    }
}
