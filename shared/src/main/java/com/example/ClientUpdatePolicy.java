package com.example;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Pattern;

/** 桌面端是否該向 client 廣告更新，jar 下載網址與 SHA-256。 */
public final class ClientUpdatePolicy {

    public static final String GITHUB_REPO = "p4774756/PunchClock";
    /** 目前正式發行的桌面 jar 檔名。 */
    public static final String RELEASE_JAR_FILENAME = "SysHelper.jar";
    /**
     * #1361 不含外掛種子的主程式 jar；更新一律下載它（#1488），外掛另照 {@code plugins.json} 同步。
     */
    public static final String CORE_RELEASE_JAR_FILENAME = "SysHelper-core.jar";
    /** #1492 Release 附的 Windows 安裝檔（內附 Java，只裝給目前使用者）。 */
    public static final String WINDOWS_INSTALLER_FILENAME = "SysHelper-win.exe";
    /** #1361 Release 附的外掛清單（id、版本、url、sha256、size）。 */
    public static final String PLUGINS_MANIFEST_FILENAME = "plugins.json";
    /** #1361 外掛 jar 檔名前綴；挑主程式 jar 時要排除。 */
    public static final String PLUGIN_JAR_PREFIX = "syshelper-plugin-";
    public static final String GITHUB_JAR_DOWNLOAD_PREFIX =
            "https://github.com/" + GITHUB_REPO + "/releases/download/";
    public static final String GITHUB_LATEST_JAR_URL =
            "https://github.com/" + GITHUB_REPO + "/releases/latest/download/" + RELEASE_JAR_FILENAME;
    /** #1543 外掛獨立發版用的固定 Release（不標 latest），放最新的 {@code plugins.json} 與外掛 jar。 */
    public static final String PLUGINS_RELEASE_TAG = "plugins";
    /** #1543 固定外掛 Release 的清單網址；抓不到時退回最新主程式 Release 附的清單。 */
    public static final String PLUGINS_RELEASE_MANIFEST_URL =
            GITHUB_JAR_DOWNLOAD_PREFIX + PLUGINS_RELEASE_TAG + "/" + PLUGINS_MANIFEST_FILENAME;

    /** 無 Release 中繼資料時的備援下載位址：最新 Release 的 {@code SysHelper.jar}（#1457 不再退回舊檔名）。 */
    public static String unresolvedLatestJarUrl() {
        return GITHUB_LATEST_JAR_URL;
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

    /** 4.4.21 起更新器會在換主程式時一併補外掛；更舊的版本把外掛內建在主程式裡，只能給完整包。 */
    public static final String FIRST_PLUGIN_AWARE_CLIENT = "4.4.21";

    /** 這個舊版桌面端更新時可以只拿主程式 jar（它自己會補外掛）。版號無法解析時一律給完整包。 */
    public static boolean canUpdateWithCoreOnly(String clientVersion) {
        if (clientVersion == null || parseSemver(clientVersion.trim()) == null) {
            return false;
        }
        return compareSemver(clientVersion.trim(), FIRST_PLUGIN_AWARE_CLIENT) >= 0;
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