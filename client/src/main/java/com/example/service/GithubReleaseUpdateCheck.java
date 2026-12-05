package com.example.service;

import com.example.ClientUpdatePolicy;
import com.example.GithubReleaseNotes;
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
import java.util.Locale;

/**
 * 不經雲端伺服器，直接問公開的 GitHub Releases 有沒有新版桌面端（#1296）。
 * 不需登入或 Token；只讀公開 API，不送任何本機資訊。
 */
public final class GithubReleaseUpdateCheck {

    static final String DEFAULT_API_BASE = "https://api.github.com";
    static final Duration TIMEOUT = Duration.ofSeconds(10);

    /** 查詢結果：notice 為 null 表示 GitHub 上找不到可用的 jar。 */
    public static final class Result {
        public final UpdateNotice notice;
        /** 最新 Release 附的 {@code plugins.json} 下載位址（#1361）；舊版 Release 沒有時為 null。 */
        public final String pluginsManifestUrl;

        Result(UpdateNotice notice) {
            this(notice, null);
        }

        Result(UpdateNotice notice, String pluginsManifestUrl) {
            this.notice = notice;
            this.pluginsManifestUrl = pluginsManifestUrl;
        }
    }

    /** 給使用者看的錯誤（已是白話）。 */
    public static final class CheckException extends IOException {
        public CheckException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public interface Transport {
        /** 回傳 HTTP 狀態碼與本文。 */
        HttpResponse<String> get(URI uri) throws IOException, InterruptedException;
    }

    private final Transport transport;
    private final String apiBase;

    public GithubReleaseUpdateCheck() {
        this(defaultTransport(), DEFAULT_API_BASE);
    }

    /** 測試用：不連網的 transport。 */
    public static GithubReleaseUpdateCheck withTransport(Transport transport) {
        return new GithubReleaseUpdateCheck(transport, DEFAULT_API_BASE);
    }

    GithubReleaseUpdateCheck(Transport transport, String apiBase) {
        this.transport = transport;
        this.apiBase = apiBase == null || apiBase.isBlank() ? DEFAULT_API_BASE : apiBase.replaceAll("/+$", "");
    }

    private static Transport defaultTransport() {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        return uri -> http.send(HttpRequest.newBuilder(uri)
                        .timeout(TIMEOUT)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "SysHelper-UpdateCheck")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** 先讀近期 Release 清單（可整理跨版本說明），失敗再退回 {@code /releases/latest}。 */
    public Result check(String currentVersion) throws CheckException {
        String repo = ClientUpdatePolicy.GITHUB_REPO;
        try {
            JsonElement list = getJson("/repos/" + repo + "/releases?per_page=20");
            UpdateNotice fromList = parseReleaseList(list, currentVersion);
            if (fromList != null) {
                return new Result(fromList, pluginsManifestUrl(latestReleaseWithJar(list)));
            }
        } catch (CheckException ex) {
            if (isRateLimit(ex)) {
                throw ex;
            }
            // 退回 /latest
        }
        JsonElement latest = getJson("/repos/" + repo + "/releases/latest");
        if (latest == null || !latest.isJsonObject()) {
            return new Result(null);
        }
        JsonObject latestObj = latest.getAsJsonObject();
        return new Result(parseRelease(latestObj, currentVersion, List.of()), pluginsManifestUrl(latestObj));
    }

    private static boolean isRateLimit(CheckException ex) {
        return ex.getMessage() != null && ex.getMessage().contains("次數上限");
    }

    private JsonElement getJson(String path) throws CheckException {
        HttpResponse<String> response;
        try {
            response = transport.get(URI.create(apiBase + path));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new CheckException("檢查已中斷", ex);
        } catch (IOException ex) {
            throw new CheckException("無法連線至 GitHub 檢查更新，請確認網路或公司防火牆。", ex);
        }
        int status = response.statusCode();
        if (status == 403 || status == 429) {
            throw new CheckException("GitHub 暫時拒絕查詢（達到次數上限），請稍後再試。", null);
        }
        if (status != 200) {
            throw new CheckException("GitHub 回應異常（" + status + "），請稍後再試。", null);
        }
        try {
            return JsonParser.parseString(response.body() == null ? "" : response.body());
        } catch (RuntimeException ex) {
            throw new CheckException("GitHub 回應格式無法解析，請稍後再試。", ex);
        }
    }

    /** {@code GET /releases}：取最新一筆非 draft／pre-release 且有 jar 的版本，說明整理跨版本。 */
    static UpdateNotice parseReleaseList(JsonElement element, String currentVersion) {
        if (element == null || !element.isJsonArray()) {
            return null;
        }
        List<GithubReleaseNotes.Release> history = new ArrayList<>();
        JsonObject latest = null;
        for (JsonElement item : element.getAsJsonArray()) {
            if (item == null || !item.isJsonObject()) {
                continue;
            }
            JsonObject obj = item.getAsJsonObject();
            if (bool(obj, "draft") || bool(obj, "prerelease")) {
                continue;
            }
            String version = versionFromTag(text(obj, "tag_name"));
            if (!version.matches("\\d+\\.\\d+\\.\\d+")) {
                continue;
            }
            history.add(GithubReleaseNotes.Release.published(version, text(obj, "body")));
            if (latest == null && pickJarAsset(obj) != null) {
                latest = obj;
            }
        }
        return latest == null ? null : parseRelease(latest, currentVersion, history);
    }

    /** 清單中最新一筆非 draft／pre-release、版號合法且有 jar 的 Release；沒有回 null。 */
    static JsonObject latestReleaseWithJar(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return null;
        }
        for (JsonElement item : element.getAsJsonArray()) {
            if (item == null || !item.isJsonObject()) {
                continue;
            }
            JsonObject obj = item.getAsJsonObject();
            if (bool(obj, "draft") || bool(obj, "prerelease")) {
                continue;
            }
            if (!versionFromTag(text(obj, "tag_name")).matches("\\d+\\.\\d+\\.\\d+")) {
                continue;
            }
            if (pickJarAsset(obj) != null) {
                return obj;
            }
        }
        return null;
    }

    /** Release 附的 {@code plugins.json} 位址（#1361）；沒有或不在允許清單時回 null。 */
    static String pluginsManifestUrl(JsonObject release) {
        JsonObject asset = assetNamed(release, ClientUpdatePolicy.PLUGINS_MANIFEST_FILENAME);
        if (asset == null) {
            return null;
        }
        String url = text(asset, "browser_download_url");
        return ClientUpdatePolicy.isAllowedClientUpdateUrl(url) ? url : null;
    }

    /**
     * 這版更新器要下載的主程式 jar：Release 同時有外掛清單與 {@code SysHelper-core.jar} 時挑後者
     * （外掛另外逐一同步，主程式不必再帶一份種子），否則照 {@link #pickJarAsset}。
     */
    static JsonObject pickUpdateAsset(JsonObject release) {
        if (assetNamed(release, ClientUpdatePolicy.PLUGINS_MANIFEST_FILENAME) != null) {
            JsonObject core = assetNamed(release, ClientUpdatePolicy.CORE_RELEASE_JAR_FILENAME);
            if (core != null) {
                return core;
            }
        }
        return pickJarAsset(release);
    }

    private static JsonObject assetNamed(JsonObject release, String name) {
        if (release == null || !release.has("assets") || !release.get("assets").isJsonArray()) {
            return null;
        }
        for (JsonElement el : release.getAsJsonArray("assets")) {
            if (el != null && el.isJsonObject() && name.equals(text(el.getAsJsonObject(), "name"))) {
                return el.getAsJsonObject();
            }
        }
        return null;
    }

    /** 單筆 Release → 更新通知；版號不合法或沒有可執行 jar 時回 null。 */
    static UpdateNotice parseRelease(JsonObject release, String currentVersion,
                                                      List<GithubReleaseNotes.Release> history) {
        if (release == null || bool(release, "draft") || bool(release, "prerelease")) {
            return null;
        }
        String version = versionFromTag(text(release, "tag_name"));
        if (!version.matches("\\d+\\.\\d+\\.\\d+")) {
            version = versionFromTag(text(release, "name"));
        }
        if (!version.matches("\\d+\\.\\d+\\.\\d+")) {
            return null;
        }
        JsonObject asset = pickUpdateAsset(release);
        if (asset == null) {
            return null;
        }
        long size = asset.has("size") && !asset.get("size").isJsonNull() ? asset.get("size").getAsLong() : 0L;
        String url = text(asset, "browser_download_url");
        String sha = assetSha256(asset);
        if (size <= 0 || sha.isEmpty() || !ClientUpdatePolicy.isAllowedClientUpdateUrl(url)) {
            return null;
        }
        List<GithubReleaseNotes.Release> notesSource = history == null || history.isEmpty()
                ? List.of(GithubReleaseNotes.Release.published(version, text(release, "body")))
                : history;
        String notes = GithubReleaseNotes.format(currentVersion, version, notesSource);
        return new UpdateNotice(
                version, "", text(release, "published_at"), sha, size, url, List.of(), 0, notes);
    }

    /**
     * 依 {@link ClientUpdatePolicy#RELEASE_JAR_FILENAMES} 優先序挑可執行 jar；
     * 都沒有時才退回任何 .jar（排除 sources／javadoc）。
     */
    static JsonObject pickJarAsset(JsonObject release) {
        if (release == null || !release.has("assets") || !release.get("assets").isJsonArray()) {
            return null;
        }
        JsonArray assets = release.getAsJsonArray("assets");
        for (String preferred : ClientUpdatePolicy.RELEASE_JAR_FILENAMES) {
            for (JsonElement el : assets) {
                if (el != null && el.isJsonObject() && preferred.equals(text(el.getAsJsonObject(), "name"))) {
                    return el.getAsJsonObject();
                }
            }
        }
        for (JsonElement el : assets) {
            if (el == null || !el.isJsonObject()) {
                continue;
            }
            String name = text(el.getAsJsonObject(), "name").toLowerCase(Locale.ROOT);
            if (name.endsWith(".jar") && !name.contains("sources") && !name.contains("javadoc")
                    && !name.startsWith(ClientUpdatePolicy.PLUGIN_JAR_PREFIX)
                    && !name.equals(ClientUpdatePolicy.CORE_RELEASE_JAR_FILENAME.toLowerCase(Locale.ROOT))) {
                return el.getAsJsonObject();
            }
        }
        return null;
    }

    /** {@code v4.4.16}、{@code V4.4.16}、{@code SysHelper 4.4.16} → {@code 4.4.16}；抓不到回原字串。 */
    static String versionFromTag(String raw) {
        if (raw == null) {
            return "";
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+\\.\\d+\\.\\d+)").matcher(raw);
        return m.find() ? m.group(1) : raw.trim();
    }

    private static String assetSha256(JsonObject asset) {
        String raw = text(asset, "digest");
        if (raw.startsWith("sha256:")) {
            raw = raw.substring("sha256:".length());
        }
        return com.example.BuildInfo.normalizeDigest(raw);
    }

    private static boolean bool(JsonObject obj, String key) {
        try {
            return obj != null && obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).getAsBoolean();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static String text(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return "";
        }
        try {
            return obj.get(key).getAsString();
        } catch (RuntimeException ex) {
            return "";
        }
    }
}
