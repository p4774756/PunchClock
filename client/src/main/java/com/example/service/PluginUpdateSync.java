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
 * 「檢查更新」時順便同步外掛（#1361）：下載 Release 的 {@code plugins.json}，
 * 只下載有變動的外掛 jar（校驗 sha256），下次啟動套用。全程安靜，只寫日誌。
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

    private final PluginFolder folder;
    private final TextFetcher fetcher;
    private final PluginUpdater.Downloader downloader;
    private final Consumer<String> log;

    public PluginUpdateSync(PluginFolder folder, Consumer<String> log) {
        this(folder, defaultFetcher(), defaultDownloader(), log);
    }

    PluginUpdateSync(PluginFolder folder, TextFetcher fetcher, PluginUpdater.Downloader downloader,
                     Consumer<String> log) {
        this.folder = Objects.requireNonNull(folder, "folder");
        this.fetcher = Objects.requireNonNull(fetcher, "fetcher");
        this.downloader = Objects.requireNonNull(downloader, "downloader");
        this.log = log == null ? s -> { } : log;
    }

    /** 只下載並解析清單（不動外掛）。失敗丟例外。 */
    public PluginsManifest fetchManifest(String manifestUrl) throws IOException, InterruptedException {
        return fetchManifestWithBody(manifestUrl).manifest;
    }

    /** 下載清單並保留原始 JSON（供寫入本機快取）。失敗丟例外。 */
    public ManifestFetch fetchManifestWithBody(String manifestUrl) throws IOException, InterruptedException {
        if (!ClientUpdatePolicy.isAllowedClientUpdateUrl(manifestUrl)) {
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

    private static HttpClient http() {
        return HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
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
