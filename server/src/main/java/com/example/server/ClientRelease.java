package com.example.server;

import com.example.BuildInfo;
import com.example.ClientUpdatePolicy;
import com.example.GithubReleaseNotes;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** GitHub 最新 Release 上的桌面 jar 中繼資料（{@link ClientUpdatePolicy#RELEASE_JAR_FILENAME}）。 */
public final class ClientRelease {

    public static final String JAR_ASSET = ClientUpdatePolicy.RELEASE_JAR_FILENAME;

    public static final ClientRelease NONE = new ClientRelease("", "", "", 0L, "", List.of());

    private final String version;
    /** GitHub {@code published_at}，ISO-8601。 */
    private final String releaseTime;
    private final String sha256;
    private final long size;
    private final String downloadUrl;
    private final List<String> changeLines;
    /** 最近幾個正式 Release 的全文（新的在前）；可能為空。 */
    private final List<GithubReleaseNotes.Release> history;
    /** #1430 不含外掛的主程式 jar（{@link ClientUpdatePolicy#CORE_RELEASE_JAR_FILENAME}）；沒有時為空字串／0。 */
    private final String coreDownloadUrl;
    private final long coreSize;
    /** #1488 主程式 jar 的 sha256（GitHub asset digest）；沒有時為空字串，心跳就不改給主程式。 */
    private final String coreSha256;
    /** #1488 同一個 Release 附的 {@code plugins.json} 下載位址；沒有時為空字串。 */
    private final String pluginsManifestUrl;
    /** #1492 Windows 安裝檔（{@link ClientUpdatePolicy#WINDOWS_INSTALLER_FILENAME}）；沒有時為空字串／0。 */
    private final String windowsDownloadUrl;
    private final long windowsSize;

    public ClientRelease(String version, String releaseTime, String sha256, long size, String downloadUrl,
                         List<String> changeLines) {
        this(version, releaseTime, sha256, size, downloadUrl, changeLines, List.of());
    }

    public ClientRelease(String version, String releaseTime, String sha256, long size, String downloadUrl,
                         List<String> changeLines, List<GithubReleaseNotes.Release> history) {
        this(version, releaseTime, sha256, size, downloadUrl, changeLines, history, "", 0L);
    }

    public ClientRelease(String version, String releaseTime, String sha256, long size, String downloadUrl,
                         List<String> changeLines, List<GithubReleaseNotes.Release> history,
                         String coreDownloadUrl, long coreSize) {
        this(version, releaseTime, sha256, size, downloadUrl, changeLines, history, coreDownloadUrl, coreSize,
                "", "");
    }

    public ClientRelease(String version, String releaseTime, String sha256, long size, String downloadUrl,
                         List<String> changeLines, List<GithubReleaseNotes.Release> history,
                         String coreDownloadUrl, long coreSize, String coreSha256, String pluginsManifestUrl) {
        this(version, releaseTime, sha256, size, downloadUrl, changeLines, history, coreDownloadUrl, coreSize,
                coreSha256, pluginsManifestUrl, "", 0L);
    }

    public ClientRelease(String version, String releaseTime, String sha256, long size, String downloadUrl,
                         List<String> changeLines, List<GithubReleaseNotes.Release> history,
                         String coreDownloadUrl, long coreSize, String coreSha256, String pluginsManifestUrl,
                         String windowsDownloadUrl, long windowsSize) {
        this.version = version == null ? "" : version;
        this.releaseTime = releaseTime == null ? "" : releaseTime;
        this.sha256 = sha256 == null ? "" : sha256;
        this.size = size;
        this.downloadUrl = downloadUrl == null ? "" : downloadUrl;
        this.changeLines = changeLines == null ? List.of() : List.copyOf(changeLines);
        this.history = history == null ? List.of() : List.copyOf(history);
        boolean coreOk = coreDownloadUrl != null && !coreDownloadUrl.isBlank() && coreSize > 0;
        this.coreDownloadUrl = coreOk ? coreDownloadUrl : "";
        this.coreSize = coreOk ? coreSize : 0L;
        this.coreSha256 = coreOk ? BuildInfo.normalizeDigest(coreSha256) : "";
        this.pluginsManifestUrl = pluginsManifestUrl == null ? "" : pluginsManifestUrl.trim();
        boolean windowsOk = windowsDownloadUrl != null && !windowsDownloadUrl.isBlank() && windowsSize > 0;
        this.windowsDownloadUrl = windowsOk ? windowsDownloadUrl.trim() : "";
        this.windowsSize = windowsOk ? windowsSize : 0L;
    }

    public ClientRelease withHistory(List<GithubReleaseNotes.Release> history) {
        return new ClientRelease(version, releaseTime, sha256, size, downloadUrl, changeLines, history,
                coreDownloadUrl, coreSize, coreSha256, pluginsManifestUrl, windowsDownloadUrl, windowsSize);
    }

    /** 附上同一個 Release 的主程式精簡 jar（下載頁預設按鈕用）。 */
    public ClientRelease withCore(String coreDownloadUrl, long coreSize) {
        return withCore(coreDownloadUrl, coreSize, "");
    }

    /** #1488 附上主程式 jar 與它的 sha256（心跳更新一律給主程式）。 */
    public ClientRelease withCore(String coreDownloadUrl, long coreSize, String coreSha256) {
        return new ClientRelease(version, releaseTime, sha256, size, downloadUrl, changeLines, history,
                coreDownloadUrl, coreSize, coreSha256, pluginsManifestUrl, windowsDownloadUrl, windowsSize);
    }

    /** #1488 附上同一個 Release 的 {@code plugins.json} 位址（雲端代抓外掛用）。 */
    public ClientRelease withPluginsManifest(String url) {
        return new ClientRelease(version, releaseTime, sha256, size, downloadUrl, changeLines, history,
                coreDownloadUrl, coreSize, coreSha256, url, windowsDownloadUrl, windowsSize);
    }

    /** #1492 附上同一個 Release 的 Windows 安裝檔（下載頁 Windows 按鈕用）。 */
    public ClientRelease withWindowsInstaller(String url, long installerSize) {
        return new ClientRelease(version, releaseTime, sha256, size, downloadUrl, changeLines, history,
                coreDownloadUrl, coreSize, coreSha256, pluginsManifestUrl, url, installerSize);
    }

    public static ClientRelease fromGithub(JsonObject release) {
        if (release == null) {
            return NONE;
        }
        String version = versionFromTag(text(release, "tag_name"));
        if (!version.matches("\\d+\\.\\d+\\.\\d+")) {
            return NONE;
        }
        String published = text(release, "published_at");
        String body = text(release, "body");
        List<String> changes = firstLines(body, 8);
        if (!release.has("assets") || !release.get("assets").isJsonArray()) {
            return NONE;
        }
        JsonArray assets = release.getAsJsonArray("assets");
        // #1457 只認現行的 SysHelper.jar；沒有就視為沒有可下載的完整版，不再退回舊檔名。
        ClientRelease found = releaseFromJarAsset(assets, version, published, changes, JAR_ASSET);
        if (!found.isAvailable()) {
            return NONE;
        }
        return withWindowsAsset(withPluginsManifestAsset(withCoreAsset(found, assets), assets), assets)
                .withHistory(List.of(noteFrom(release)));
    }

    /**
     * 解析 {@code GET /releases} 陣列：選最新一筆可用的正式版 jar，並帶上近期說明。
     * 沒有可用 jar 時回 {@link #NONE}。
     */
    public static ClientRelease fromGithubList(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return NONE;
        }
        JsonArray array = element.getAsJsonArray();
        ClientRelease latest = NONE;
        List<GithubReleaseNotes.Release> history = new ArrayList<>();
        for (JsonElement item : array) {
            if (item == null || !item.isJsonObject()) {
                continue;
            }
            JsonObject obj = item.getAsJsonObject();
            GithubReleaseNotes.Release note = noteFrom(obj);
            if (note != null && !note.draft && !note.prerelease) {
                history.add(note);
            }
            if (!latest.isAvailable() && note != null && !note.draft && !note.prerelease) {
                ClientRelease candidate = fromGithub(obj);
                if (candidate.isAvailable()) {
                    latest = candidate;
                }
            }
        }
        return latest.isAvailable() ? latest.withHistory(history) : NONE;
    }

    static GithubReleaseNotes.Release noteFrom(JsonObject release) {
        if (release == null) {
            return null;
        }
        String version = versionFromTag(text(release, "tag_name"));
        if (!version.matches("\\d+\\.\\d+\\.\\d+")) {
            return null;
        }
        return new GithubReleaseNotes.Release(
                version, text(release, "body"), bool(release, "draft"), bool(release, "prerelease"));
    }

    /** 找同一版 Release 的 {@code SysHelper-core.jar}；沒有就維持原樣（下載頁退回完整包）。 */
    private static ClientRelease withCoreAsset(ClientRelease base, JsonArray assets) {
        for (JsonElement el : assets) {
            if (el == null || !el.isJsonObject()) {
                continue;
            }
            JsonObject asset = el.getAsJsonObject();
            if (!ClientUpdatePolicy.CORE_RELEASE_JAR_FILENAME.equals(text(asset, "name"))) {
                continue;
            }
            long size = asset.has("size") && !asset.get("size").isJsonNull() ? asset.get("size").getAsLong() : 0L;
            return base.withCore(text(asset, "browser_download_url"), size, assetSha256(asset));
        }
        return base;
    }

    /** #1492 找同一版 Release 的 Windows 安裝檔；只收 GitHub Release 下載位址。 */
    private static ClientRelease withWindowsAsset(ClientRelease base, JsonArray assets) {
        for (JsonElement el : assets) {
            if (el == null || !el.isJsonObject()) {
                continue;
            }
            JsonObject asset = el.getAsJsonObject();
            if (!ClientUpdatePolicy.WINDOWS_INSTALLER_FILENAME.equals(text(asset, "name"))) {
                continue;
            }
            long size = asset.has("size") && !asset.get("size").isJsonNull() ? asset.get("size").getAsLong() : 0L;
            String url = text(asset, "browser_download_url");
            return ClientUpdatePolicy.isAllowedClientUpdateUrl(url) ? base.withWindowsInstaller(url, size) : base;
        }
        return base;
    }

    /** #1488 找同一版 Release 的 {@code plugins.json}；只收 GitHub Release 下載位址。 */
    private static ClientRelease withPluginsManifestAsset(ClientRelease base, JsonArray assets) {
        for (JsonElement el : assets) {
            if (el == null || !el.isJsonObject()) {
                continue;
            }
            JsonObject asset = el.getAsJsonObject();
            if (!ClientUpdatePolicy.PLUGINS_MANIFEST_FILENAME.equals(text(asset, "name"))) {
                continue;
            }
            String url = text(asset, "browser_download_url");
            return ClientUpdatePolicy.isAllowedClientUpdateUrl(url) ? base.withPluginsManifest(url) : base;
        }
        return base;
    }

    private static ClientRelease releaseFromJarAsset(JsonArray assets, String version, String published,
                                                     List<String> changes, String jarName) {
        for (JsonElement el : assets) {
            if (el == null || !el.isJsonObject()) {
                continue;
            }
            JsonObject asset = el.getAsJsonObject();
            if (!jarName.equals(text(asset, "name"))) {
                continue;
            }
            long size = asset.has("size") && !asset.get("size").isJsonNull() ? asset.get("size").getAsLong() : 0L;
            String url = text(asset, "browser_download_url");
            String hash = assetSha256(asset);
            if (size <= 0 || url.isEmpty() || hash.isEmpty()) {
                return NONE;
            }
            return new ClientRelease(version, published, hash, size, url, changes);
        }
        return NONE;
    }

    public boolean isAvailable() {
        return version.matches("\\d+\\.\\d+\\.\\d+")
                && !sha256.isEmpty()
                && size > 0
                && !downloadUrl.isEmpty();
    }

    public String version() {
        return version;
    }

    public String releaseTime() {
        return releaseTime;
    }

    public String sha256() {
        return sha256;
    }

    public long size() {
        return size;
    }

    public String downloadUrl() {
        return downloadUrl;
    }

    /** 主程式精簡 jar 是否可下載。 */
    public boolean hasCore() {
        return !coreDownloadUrl.isEmpty() && coreSize > 0;
    }

    public String coreDownloadUrl() {
        return coreDownloadUrl;
    }

    public long coreSize() {
        return coreSize;
    }

    public String coreSha256() {
        return coreSha256;
    }

    /** #1488 主程式 jar 可當更新檔（有網址、大小、sha256）。 */
    public boolean hasCoreUpdate() {
        return hasCore() && !coreSha256.isEmpty();
    }

    /** #1488 心跳更新給的檔案網址：有主程式就給主程式，否則退回完整包。 */
    public String updateDownloadUrl() {
        return hasCoreUpdate() ? coreDownloadUrl : downloadUrl;
    }

    public long updateSize() {
        return hasCoreUpdate() ? coreSize : size;
    }

    public String updateSha256() {
        return hasCoreUpdate() ? coreSha256 : sha256;
    }

    /** 這個版本的桌面端要拿主程式 jar 嗎？舊版（外掛內建在主程式）拿了會失去所有外掛，改給完整包。 */
    private boolean coreFor(String clientVersion) {
        return hasCoreUpdate() && ClientUpdatePolicy.canUpdateWithCoreOnly(clientVersion);
    }

    public String updateDownloadUrl(String clientVersion) {
        return coreFor(clientVersion) ? coreDownloadUrl : downloadUrl;
    }

    public long updateSize(String clientVersion) {
        return coreFor(clientVersion) ? coreSize : size;
    }

    public String updateSha256(String clientVersion) {
        return coreFor(clientVersion) ? coreSha256 : sha256;
    }

    public String pluginsManifestUrl() {
        return pluginsManifestUrl;
    }

    public boolean hasPluginsManifest() {
        return !pluginsManifestUrl.isEmpty();
    }

    /** #1492 Release 有 Windows 安裝檔。 */
    public boolean hasWindowsInstaller() {
        return !windowsDownloadUrl.isEmpty() && windowsSize > 0;
    }

    public String windowsDownloadUrl() {
        return windowsDownloadUrl;
    }

    public long windowsSize() {
        return windowsSize;
    }

    public List<String> changeLines() {
        return changeLines;
    }

    public List<GithubReleaseNotes.Release> history() {
        return history;
    }

    /** 依客戶端目前版本整理跨版本更新說明；抓不到時退回已解析的 {@link #changeLines()}。 */
    public String releaseNotesFor(String clientVersion) {
        return GithubReleaseNotes.format(clientVersion, version, history, changeLines);
    }

    static String versionFromTag(String tag) {
        if (tag == null || tag.isBlank()) {
            return "";
        }
        String t = tag.trim();
        return t.startsWith("v") || t.startsWith("V") ? t.substring(1) : t;
    }

    static List<String> firstLines(String body, int max) {
        if (body == null || body.isBlank() || max <= 0) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String line : body.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            out.add(trimmed);
            if (out.size() >= max) {
                break;
            }
        }
        return out.isEmpty() ? List.of() : Collections.unmodifiableList(out);
    }

    private static String assetSha256(JsonObject asset) {
        String raw = text(asset, "digest");
        if (raw.startsWith("sha256:")) {
            raw = raw.substring("sha256:".length());
        }
        return BuildInfo.normalizeDigest(raw);
    }

    private static boolean bool(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return false;
        }
        try {
            return obj.get(key).getAsBoolean();
        } catch (Exception ex) {
            return false;
        }
    }

    private static String text(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return "";
        }
        return obj.get(key).getAsString();
    }
}