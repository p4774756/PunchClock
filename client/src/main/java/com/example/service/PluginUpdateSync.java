package com.example.service;

import com.example.BuildInfo;
import com.example.ClientUpdatePolicy;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginUpdater;
import com.example.plugin.PluginsManifest;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 外掛清單與外掛 jar 的下載（#1361）：下載 {@code plugins.json}，只下載有變動的外掛 jar（校驗 sha256），
 * 下次啟動套用。#1512 起由設定「外掛」頁的「檢查更新」／「更新」觸發，版本頁只更新主程式。全程安靜，只寫日誌。
 */
public final class PluginUpdateSync {

    static final Duration TIMEOUT = Duration.ofSeconds(20);
    static final int MAX_MANIFEST_BYTES = 256 * 1024;

    /** 取文字（plugins.json）。 */
    public interface TextFetcher {
        String fetch(URI uri) throws IOException, InterruptedException;
    }

    /** 下載並解析過的 {@code plugins.json}。 */
    public static final class ManifestFetch {
        public final PluginsManifest manifest;
        public final String rawJson;

        ManifestFetch(PluginsManifest manifest, String rawJson) {
            this.manifest = manifest;
            this.rawJson = rawJson;
        }
    }

    /** 同步結果。 */
    public static final class Report {
        public final PluginsManifest manifest;
        public final PluginUpdater.Outcome outcome;
        public final String error;
        public final String rawJson;

        Report(PluginsManifest manifest, PluginUpdater.Outcome outcome, String error, String rawJson) {
            this.manifest = manifest;
            this.outcome = outcome;
            this.error = error;
            this.rawJson = rawJson;
        }

        public List<String> updated() {
            return outcome == null ? List.of() : outcome.updated;
        }
    }

    /** #1488 雲端代抓外掛清單的路徑（伺服器 {@code ClientPluginRoutes}）。 */
    public static final String CLOUD_MANIFEST_PATH = "/api/client-update/plugins.json";
    /** #1488 雲端代抓外掛 jar 的路徑前綴，後接 jar 檔名。 */
    public static final String CLOUD_PLUGIN_PATH_PREFIX = "/api/client-update/plugins/";

    private final PluginFolder folder;
    private final TextFetcher fetcher;
    private final PluginUpdater.Downloader downloader;
    private final Consumer<String> log;
    /** #1488 開雲端時的雲端（或區網中繼）網址；null 表示直連 GitHub。 */
    private final String cloudBase;

    public PluginUpdateSync(PluginFolder folder, Consumer<String> log) {
        this(folder, defaultFetcher(), defaultDownloader(), log);
    }

    PluginUpdateSync(PluginFolder folder, TextFetcher fetcher, PluginUpdater.Downloader downloader,
                     Consumer<String> log) {
        this(folder, fetcher, downloader, log, null);
    }

    private PluginUpdateSync(PluginFolder folder, TextFetcher fetcher, PluginUpdater.Downloader downloader,
                             Consumer<String> log, String cloudBase) {
        this.folder = Objects.requireNonNull(folder, "folder");
        this.fetcher = Objects.requireNonNull(fetcher, "fetcher");
        this.downloader = Objects.requireNonNull(downloader, "downloader");
        this.log = log == null ? s -> { } : log;
        this.cloudBase = cloudBase;
    }

    /**
     * #1488 開雲端：外掛清單與外掛 jar 都向雲端（或區網中繼）要，不直接連 GitHub。
     * 清單內的 GitHub 網址只用來取檔名，實際下載改走 {@link #CLOUD_PLUGIN_PATH_PREFIX}；sha256 照樣驗。
     *
     * @param client 與心跳相同設定的 HttpClient（含「信任所有 SSL」）
     */
    public static PluginUpdateSync viaCloud(PluginFolder folder, Consumer<String> log, HttpClient client,
                                            String cloudBase) {
        return viaCloud(folder, log, cloudFetcher(client), cloudDownloader(client), cloudBase);
    }

    static PluginUpdateSync viaCloud(PluginFolder folder, Consumer<String> log, TextFetcher fetcher,
                                     PluginUpdater.Downloader downloader, String cloudBase) {
        String base = normalizeBase(cloudBase);
        if (base.isEmpty()) {
            throw new IllegalArgumentException("雲端網址未設定");
        }
        PluginUpdater.Downloader routed = uri -> downloader.open(cloudPluginUri(base, uri));
        return new PluginUpdateSync(folder, fetcher, routed, log, base);
    }

    /** 這個同步器走雲端時回 true。 */
    public boolean viaCloud() {
        return cloudBase != null;
    }

    /** 雲端外掛清單網址；沒走雲端時回 null。 */
    public String cloudManifestUrl() {
        return cloudBase == null ? null : cloudBase + CLOUD_MANIFEST_PATH;
    }

    /** GitHub 外掛網址 → 雲端代抓網址（只取檔名）。 */
    static URI cloudPluginUri(String base, URI githubUri) throws IOException {
        String path = githubUri == null || githubUri.getPath() == null ? "" : githubUri.getPath();
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (!name.startsWith(ClientUpdatePolicy.PLUGIN_JAR_PREFIX) || !name.endsWith(".jar")
                || !name.matches("[A-Za-z0-9._-]+")) {
            throw new IOException("外掛檔名不正確");
        }
        return URI.create(base + CLOUD_PLUGIN_PATH_PREFIX + name);
    }

    public static String normalizeBase(String raw) {
        if (raw == null) {
            return "";
        }
        String base = raw.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            return "";
        }
        return base;
    }

    private boolean isAllowedManifestUrl(String manifestUrl) {
        if (cloudBase != null) {
            return (cloudBase + CLOUD_MANIFEST_PATH).equals(manifestUrl);
        }
        return ClientUpdatePolicy.isAllowedClientUpdateUrl(manifestUrl);
    }

    /** 只下載並解析清單（不動外掛）。失敗丟例外。 */
    public PluginsManifest fetchManifest(String manifestUrl) throws IOException, InterruptedException {
        return fetchManifestWithBody(manifestUrl).manifest;
    }

    /** 下載清單並保留原始 JSON（供寫入本機快取）。失敗丟例外。 */
    public ManifestFetch fetchManifestWithBody(String manifestUrl) throws IOException, InterruptedException {
        if (!isAllowedManifestUrl(manifestUrl)) {
            throw new IOException("外掛清單位址不在允許清單");
        }
        String body = fetcher.fetch(URI.create(manifestUrl));
        if (body == null || body.length() > MAX_MANIFEST_BYTES) {
            throw new IOException("外掛清單內容不正確");
        }
        try {
            return new ManifestFetch(PluginsManifest.parse(body), body);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /**
     * 下載清單並同步外掛；不丟例外，錯誤放在 {@link Report#error}。
     *
     * @param targetCoreVersion 外掛要搭配的主程式版本（主程式也要更新時傳新版號）
     */
    public Report run(String manifestUrl, String targetCoreVersion) {
        ManifestFetch fetched;
        try {
            fetched = fetchManifestWithBody(manifestUrl);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Report(null, null, "已中斷", null);
        } catch (IOException | RuntimeException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.accept("[外掛] 無法取得外掛清單：" + message);
            return new Report(null, null, message, null);
        }
        return sync(fetched.manifest, targetCoreVersion, fetched.rawJson);
    }

    public Report sync(PluginsManifest manifest, String targetCoreVersion) {
        return sync(manifest, targetCoreVersion, null);
    }

    public Report sync(PluginsManifest manifest, String targetCoreVersion, String rawJson) {
        PluginUpdater.Outcome outcome = new PluginUpdater(folder, downloader, log).sync(manifest, targetCoreVersion);
        return new Report(manifest, outcome, null, rawJson);
    }

    /** #1512 本機已安裝、清單有新版的外掛（只比對，不下載）。 */
    public java.util.List<PluginsManifest.Entry> availableUpdates(PluginsManifest manifest, String coreVersion) {
        return new PluginUpdater(folder, downloader, log).availableUpdates(manifest, coreVersion);
    }

    /** #1581 新版需要較新主程式（或外掛 API）的已安裝外掛。 */
    public java.util.List<PluginsManifest.Entry> needsNewerCore(PluginsManifest manifest, String coreVersion) {
        return new PluginUpdater(folder, downloader, log).needsNewerCore(manifest, coreVersion);
    }

    /** #1512 外掛頁「更新」：下載單一外掛，下次啟動套用。 */
    public void update(PluginsManifest.Entry entry) throws IOException, InterruptedException {
        new PluginUpdater(folder, downloader, log).update(entry);
    }

    /** 下載單一外掛到帶版號 jar 檔（免重啟熱更新用，避免覆蓋 Windows 鎖住的舊 jar）。 */
    public java.nio.file.Path downloadForHotReload(PluginsManifest.Entry entry) throws IOException, InterruptedException {
        return new PluginUpdater(folder, downloader, log).downloadForHotReload(entry);
    }

    /** 設定頁「下載安裝」單一官方外掛。 */
    public void downloadOfficial(PluginsManifest.Entry entry) throws IOException, InterruptedException {
        new PluginUpdater(folder, downloader, log).downloadOfficial(entry);
    }

    /**
     * 清單說主程式原始碼跟本機一樣 → 這版只改了外掛，不必重抓主程式。
     * 任一方沒有摘要（開發版、舊 Release）時回 false，照版號提示更新。
     */
    public static boolean coreUnchanged(PluginsManifest manifest, String remoteCoreVersion, String localDigest) {
        if (manifest == null) {
            return false;
        }
        String remote = BuildInfo.normalizeDigest(manifest.coreSourceDigest());
        String local = BuildInfo.normalizeDigest(localDigest);
        if (remote.isEmpty() || local.isEmpty() || !remote.equals(local)) {
            return false;
        }
        return remoteCoreVersion == null || remoteCoreVersion.isBlank()
                || remoteCoreVersion.trim().equals(manifest.coreVersion());
    }

    /** 共用同一個 HttpClient；每次檢查／下載都新建會留下等 GC 才回收的 selector 與執行緒。 */
    private static final class SharedHttpClient {
        static final HttpClient INSTANCE = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    private static HttpClient http() {
        return SharedHttpClient.INSTANCE;
    }

    /** 測試用：確認多次呼叫拿到同一個實例。 */
    static HttpClient sharedHttpClientForTests() {
        return http();
    }

    private static TextFetcher defaultFetcher() {
        return uri -> {
            HttpResponse<String> response = http().send(HttpRequest.newBuilder(uri)
                            .timeout(TIMEOUT)
                            .header("User-Agent", "SysHelper-PluginUpdate")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            return response.body();
        };
    }

    private static TextFetcher cloudFetcher(HttpClient client) {
        Objects.requireNonNull(client, "client");
        return uri -> {
            HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri)
                            .timeout(TIMEOUT)
                            .header("User-Agent", "SysHelper-PluginUpdate")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IOException("雲端回應 HTTP " + response.statusCode());
            }
            return response.body();
        };
    }

    private static PluginUpdater.Downloader cloudDownloader(HttpClient client) {
        Objects.requireNonNull(client, "client");
        return uri -> {
            HttpResponse<InputStream> response = client.send(HttpRequest.newBuilder(uri)
                            .timeout(Duration.ofMinutes(5))
                            .header("User-Agent", "SysHelper-PluginUpdate")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                response.body().close();
                throw new IOException("雲端回應 HTTP " + response.statusCode());
            }
            return response.body();
        };
    }

    private static PluginUpdater.Downloader defaultDownloader() {
        return uri -> {
            HttpResponse<InputStream> response = http().send(HttpRequest.newBuilder(uri)
                            .timeout(Duration.ofMinutes(5))
                            .header("User-Agent", "SysHelper-PluginUpdate")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                response.body().close();
                throw new IOException("HTTP " + response.statusCode());
            }
            return response.body();
        };
    }
}
