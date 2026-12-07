package com.example;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** 桌面端是否該向 client 廣告更新，jar 下載網址與 SHA-256。 */
public final class ClientUpdatePolicy {

    public static final String GITHUB_REPO = "p4774756/PunchClock";
    /** 目前正式發行的桌面 jar 檔名。 */
    public static final String RELEASE_JAR_FILENAME = "SysHelper.jar";
    /**
     * 前一版發行檔名，僅供 v4.4.11 與更早的內建更新器下載（內容與 {@link #RELEASE_JAR_FILENAME} 相同）。
     * 全員升上新版後 Release 可不再附此資產。
     */
    public static final String PREVIOUS_RELEASE_JAR_FILENAME = "SKLbaby.jar";
    /** 更早的發行檔名。 */
    public static final String LEGACY_RELEASE_JAR_FILENAME = "XiaoBaobei.jar";
    /**
     * #1361 不含外掛種子的主程式 jar。只有新版更新器（會另外同步外掛）才下載它；
     * 舊版更新器照舊挑 {@link #RELEASE_JAR_FILENAME}（內含種子外掛），升級後功能不會少。
     */
    public static final String CORE_RELEASE_JAR_FILENAME = "SysHelper-core.jar";
    /** #1492 Release 附的 Windows 安裝檔（內附 Java，只裝給目前使用者）。 */
    public static final String WINDOWS_INSTALLER_FILENAME = "SysHelper-win.exe";
    /** #1361 Release 附的外掛清單（id、版本、url、sha256、size）。 */
    public static final String PLUGINS_MANIFEST_FILENAME = "plugins.json";
    /** #1361 外掛 jar 檔名前綴；挑主程式 jar 時要排除。 */
    public static final String PLUGIN_JAR_PREFIX = "syshelper-plugin-";
    /** 由新到舊，解析 GitHub Release 資產時依此優先序挑選。 */
    public static final List<String> RELEASE_JAR_FILENAMES = List.of(
            RELEASE_JAR_FILENAME,
            PREVIOUS_RELEASE_JAR_FILENAME,
            LEGACY_RELEASE_JAR_FILENAME);
    public static final String GITHUB_JAR_DOWNLOAD_PREFIX =
            "https://github.com/" + GITHUB_REPO + "/releases/download/";
    public static final String GITHUB_LATEST_JAR_URL =
            "https://github.com/" + GITHUB_REPO + "/releases/latest/download/" + RELEASE_JAR_FILENAME;
    public static final String GITHUB_LATEST_PREVIOUS_JAR_URL =
            "https://github.com/" + GITHUB_REPO + "/releases/latest/download/" + PREVIOUS_RELEASE_JAR_FILENAME;

    /**
     * 無 Release 中繼資料時的備援下載位址。
     * {@link #GITHUB_LATEST_JAR_URL} 在尚未打出 {@code SysHelper.jar} 的版前會 404，
     * 所以改連前一檔名 {@code SKLbaby.jar}。
     */
    public static String unresolvedLatestJarUrl() {
        return GITHUB_LATEST_PREVIOUS_JAR_URL;
    }

  private static final Pattern SEMVER = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)");

    private ClientUpdatePolicy() {}

    /**
     * 只有 GitHub Release 的 jar 網址比本機新才廣告。{@code dev}（IDE 直接跑）或版號格式不符者不廣告。
     */
    public static boolean shouldOffer(String clientVersion, String releaseVersion) {
        if (clientVersion == null || clientVersion.isBlank()
                || BuildInfo.DEV_VERSION.equals(clientVersion.trim())) {
            return false;
        }
        if (releaseVersion == null || releaseVersion.isBlank()) {
            return false;
        }
        return compareSemver(clientVersion.trim(), releaseVersion.trim()) < 0;
    }

    /** 語意化版號比較：負數表示 a 較舊、零相同、正數 a 較新。無法解析時回傳 0（視為相同，不更新）。 */
    public static int compareSemver(String a, String b) {
        int[] av = parseSemver(a);
        int[] bv = parseSemver(b);
        if (av == null || bv == null) {
            return 0;
        }
        for (int i = 0; i < 3; i++) {
            int diff = av[i] - bv[i];
            if (diff != 0) {
                return Integer.compare(av[i], bv[i]);
            }
        }
        return 0;
    }

    /**
     * 允許從 GitHub Release 下載的 jar 起始網址，或 302 目標為 GitHub／githubusercontent 主機。
     */
    public static boolean isAllowedClientUpdateUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String trimmed = url.trim();
        if (trimmed.startsWith(GITHUB_JAR_DOWNLOAD_PREFIX)) {
            return true;
        }
        try {
            return isAllowedGithubHost(URI.create(trimmed).getHost());
        } catch (Exception ex) {
            return false;
        }
    }

    public static boolean isAllowedGithubHost(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        return "github.com".equals(h) || h.endsWith(".githubusercontent.com");
    }

    public static String sha256(Path path) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256", e);
        }
        byte[] buf = new byte[8192];
        try (InputStream in = Files.newInputStream(path)) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                digest.update(buf, 0, n);
            }
        }
        return hex(digest.digest());
    }

    public static boolean sha256Matches(Path path, String expected) throws IOException {
        String want = BuildInfo.normalizeDigest(expected);
        return !want.isEmpty() && want.equals(sha256(path));
    }

    private static int[] parseSemver(String raw) {
        if (raw == null) {
            return null;
        }
        var m = SEMVER.matcher(raw.trim());
        if (!m.matches()) {
            return null;
        }
        return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }
}