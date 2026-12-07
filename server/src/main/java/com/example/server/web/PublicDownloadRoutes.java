package com.example.server.web;

import com.example.ClientUpdatePolicy;
import com.example.server.ClientRelease;
import com.example.server.store.ClientReleaseService;
import io.javalin.Javalin;
import io.javalin.http.Context;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;

/** 訪客下載桌面端 jar；檔案導向 GitHub 最新 Release。 */
public final class PublicDownloadRoutes {

    /** 公開下載的檔名（URL 仍為 /download/app.jar）。 */
    static final String PUBLIC_JAR_FILENAME = ClientUpdatePolicy.RELEASE_JAR_FILENAME;

    private final ClientReleaseService clientReleaseService;

    public PublicDownloadRoutes(ClientReleaseService clientReleaseService) {
        this.clientReleaseService = clientReleaseService == null
                ? ClientReleaseService.fixed(ClientRelease.NONE)
                : clientReleaseService;
    }

    public void register(Javalin app) {
        app.get("/download", this::downloadPage);
        app.get("/download.html", this::downloadPage);
        app.get("/download/app.jar", this::downloadJar);
        app.get("/download/" + ClientUpdatePolicy.CORE_RELEASE_JAR_FILENAME, this::downloadCoreJar);
        app.get("/download/" + ClientUpdatePolicy.WINDOWS_INSTALLER_FILENAME, this::downloadWindowsInstaller);
        app.get("/download/SysHelper.jar", this::downloadJar);
        app.get("/download/SKLbaby.jar", this::downloadJar);
        app.get("/download/XiaoBaobei.jar", this::downloadJar);
    }

    /** 首頁下載浮窗的 jar placeholder（與 download.html 同一套邏輯）。 */
    public static String applyHomeDownloadTokens(String html, ClientRelease release) {
        if (html == null) {
            return "";
        }
        ClientRelease r = release != null ? release : ClientRelease.NONE;
        String version = r.isAvailable() ? r.version() : "";
        String jarUrl = jarDownloadUrl(r);
        String sizeLabel = r.isAvailable() ? formatClientDownloadSizeMb(r.size()) : "";
        return html
                .replace("{{HOME_JAR_HIDDEN}}", "")
                .replace("{{HOME_JAR_MISSING_HIDDEN}}", " hidden")
                .replace("{{HOME_JAR_URL}}", escapeHtml(jarUrl))
                .replace("{{HOME_CLIENT_VERSION}}", escapeHtml(version))
                .replace("{{HOME_CLIENT_VERSION_JS}}", jsStringLiteral(version))
                .replace("{{HOME_VERSION_HIDDEN}}", version.isEmpty() ? " hidden" : "")
                .replace("{{HOME_CLIENT_SIZE}}", escapeHtml(sizeLabel))
                .replace("{{HOME_SIZE_HIDDEN}}", sizeLabel.isEmpty() ? " hidden" : "")
                .replace("{{HOME_JAVA_VERSION}}", "11");
    }

    /** Release jar 大小（MB），整數或一位小數；無效時回傳空字串。 */
    public static String formatClientDownloadSizeMb(long bytes) {
        if (bytes <= 0) {
            return "";
        }
        double mb = bytes / (1024.0 * 1024.0);
        if (Math.abs(mb - Math.rint(mb)) < 1e-9) {
            return String.format(Locale.ROOT, "%.0f MB", mb);
        }
        return String.format(Locale.ROOT, "%.1f MB", mb);
    }

    private void downloadPage(Context ctx) {
        ClientRelease release = clientReleaseService.get(Instant.now().toEpochMilli());
        String version = release.isAvailable() ? release.version() : "";
        // #1430 主按鈕預設給精簡版（只有主程式）；Release 沒附精簡版時退回完整包。
        boolean core = release.isAvailable() && release.hasCore();
        String mainUrl = core ? release.coreDownloadUrl() : jarDownloadUrl(release);
        String mainName = core ? ClientUpdatePolicy.CORE_RELEASE_JAR_FILENAME : PUBLIC_JAR_FILENAME;
        long mainSize = core ? release.coreSize() : release.size();
        String sizeLabel = release.isAvailable() ? formatClientDownloadSizeMb(mainSize) : "";
        String fullSizeLabel = release.isAvailable() ? formatClientDownloadSizeMb(release.size()) : "";
        // #1492 Release 附 Windows 安裝檔時才顯示 Windows 按鈕。
        boolean windows = release.isAvailable() && release.hasWindowsInstaller();
        String windowsSizeLabel = windows ? formatClientDownloadSizeMb(release.windowsSize()) : "";
        String html = readResource("/public/download.html")
                .replace("{{JAR_HIDDEN}}", "")
                .replace("{{MISSING_HIDDEN}}", " hidden")
                .replace("{{VERSION_HIDDEN}}", version.isEmpty() ? " hidden" : "")
                .replace("{{CLIENT_VERSION}}", escapeHtml(version))
                .replace("{{CLIENT_SIZE}}", escapeHtml(sizeLabel))
                .replace("{{SIZE_HIDDEN}}", sizeLabel.isEmpty() ? " hidden" : "")
                .replace("{{JAR_DOWNLOAD_URL}}", escapeHtml(mainUrl))
                .replace("{{JAR_FILENAME}}", escapeHtml(mainName))
                .replace("{{CORE_HIDDEN}}", core ? "" : " hidden")
                .replace("{{FULL_URL}}", escapeHtml(jarDownloadUrl(release)))
                .replace("{{FULL_FILENAME}}", escapeHtml(PUBLIC_JAR_FILENAME))
                .replace("{{FULL_SIZE}}", escapeHtml(fullSizeLabel))
                .replace("{{WIN_HIDDEN}}", windows ? "" : " hidden")
                .replace("{{WIN_URL}}", escapeHtml(windows ? release.windowsDownloadUrl() : ""))
                .replace("{{WIN_SIZE}}", escapeHtml(windowsSizeLabel))
                .replace("{{JAVA_VERSION}}", "11");
        ctx.header("Cache-Control", "no-cache, must-revalidate");
        ctx.html(html);
    }

    private static String jsStringLiteral(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "''";
        }
        return "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n") + "\"";
    }

    private void downloadCoreJar(Context ctx) {
        ClientRelease release = clientReleaseService.get(Instant.now().toEpochMilli());
        ctx.redirect(release.isAvailable() && release.hasCore() ? release.coreDownloadUrl() : jarDownloadUrl(release));
    }

    /** #1492 Windows 安裝檔：有就導向 Release 資產，沒有就回下載頁。 */
    private void downloadWindowsInstaller(Context ctx) {
        ClientRelease release = clientReleaseService.get(Instant.now().toEpochMilli());
        ctx.redirect(release.isAvailable() && release.hasWindowsInstaller() ? release.windowsDownloadUrl() : "/download");
    }

    private void downloadJar(Context ctx) {
        ClientRelease release = clientReleaseService.get(Instant.now().toEpochMilli());
        ctx.redirect(jarDownloadUrl(release));
    }

    /** 有 Release 時連實際資產（可能是 SysHelper.jar 或備援的 SKLbaby.jar）；否則連尚未 404 的前一檔名。 */
    static String jarDownloadUrl(ClientRelease release) {
        ClientRelease r = release != null ? release : ClientRelease.NONE;
        return r.isAvailable() ? r.downloadUrl() : ClientUpdatePolicy.unresolvedLatestJarUrl();
    }

    private static String readResource(String path) {

        try (InputStream in = PublicDownloadRoutes.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read resource: " + path, e);
        }
    }

    private static String escapeHtml(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}