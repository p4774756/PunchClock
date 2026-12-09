package com.example;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 把 GitHub Release 說明整理成「設定 → 關於」檢查更新看得到的文字。
 * 只差一版時維持單段清單；跨了好幾版就依版本分組（新的在前）。
 */
public final class GithubReleaseNotes {

    public static final int MAX_RELEASES_SHOWN = 10;
    public static final String EMPTY_NOTES = "（未填寫更新說明）";

    private static final Pattern JAR_BOILERPLATE = Pattern.compile(
            "^(SysHelper|SKLbaby|XiaoBaobei)\\.jar（需先安裝.*");
    private static final Pattern RELATIVE_HEADER = Pattern.compile(
            "^相對 v?\\d+\\.\\d+\\.\\d+ 的變更[：:].*");
    private static final Pattern SEMVER = Pattern.compile("^\\d+\\.\\d+\\.\\d+$");

    private GithubReleaseNotes() {}

    /** 一筆 GitHub Release 的說明。{@code version} 為不含 v 的語意化版號。 */
    public static final class Release {
        public final String version;
        public final String body;
        public final boolean draft;
        public final boolean prerelease;

        public Release(String version, String body, boolean draft, boolean prerelease) {
            this.version = version == null ? "" : version.trim();
            this.body = body == null ? "" : body;
            this.draft = draft;
            this.prerelease = prerelease;
        }

        public static Release published(String version, String body) {
            return new Release(version, body, false, false);
        }
    }

    /**
     * 挑出非 draft／非 pre-release、版號嚴格大於目前版本且不大於最新版的項目，
     * 新的在前，最多 {@link #MAX_RELEASES_SHOWN} 筆。
     */
    public static List<Release> select(String currentVersion, String latestVersion, List<Release> releases) {
        if (releases == null || releases.isEmpty()) {
            return List.of();
        }
        String current = normalizeVersion(currentVersion);
        String latest = normalizeVersion(latestVersion);
        List<Release> out = new ArrayList<>();
        for (Release release : releases) {
            if (release == null || release.draft || release.prerelease) {
                continue;
            }
            String version = normalizeVersion(release.version);
            if (!SEMVER.matcher(version).matches()) {
                continue;
            }
            if (!current.isEmpty() && ClientUpdatePolicy.compareSemver(version, current) <= 0) {
                continue;
            }
            if (!latest.isEmpty() && ClientUpdatePolicy.compareSemver(version, latest) > 0) {
                continue;
            }
            out.add(new Release(version, release.body, false, false));
            if (out.size() >= MAX_RELEASES_SHOWN) {
                break;
            }
        }
        return List.copyOf(out);
    }

    /**
     * 產生給「這次修改：」區塊用的本文（不含標題）。
     * 只有一筆時不加版本標題；兩筆以上才依版本分組。
     * 清單抓不到時，改整理 {@code fallbackLines}（通常是最新版已送到客戶端的說明）。
     */
    public static String format(String currentVersion, String latestVersion, List<Release> releases) {
        return format(currentVersion, latestVersion, releases, List.of());
    }

    public static String format(String currentVersion, String latestVersion,
                                List<Release> releases, List<String> fallbackLines) {
        List<Release> selected = select(currentVersion, latestVersion, releases);
        if (selected.size() >= 2) {
            return formatGrouped(selected);
        }
        if (selected.size() == 1) {
            return formatSingleBody(selected.get(0).body);
        }
        return formatFallbackLines(fallbackLines);
    }

    /** 單一段落：去掉重複的 jar 範本與「相對 vX.Y.Z 的變更」標題，保留實際項目。 */
    public static String formatSingleBody(String body) {
        List<String> bullets = extractBullets(body);
        if (bullets.isEmpty()) {
            return body == null || body.isBlank() ? "" : EMPTY_NOTES;
        }
        return String.join("\n", bullets);
    }

    public static String formatFallbackLines(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        StringBuilder body = new StringBuilder();
        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            if (body.length() > 0) {
                body.append('\n');
            }
            body.append(line);
        }
        if (body.length() == 0) {
            return "";
        }
        String formatted = formatSingleBody(body.toString());
        return formatted.isEmpty() ? "" : formatted;
    }

    /** 給關於頁用的完整段落，含「這次修改：」。沒有內容時回空字串。 */
    public static String dialogSection(String formattedNotes) {
        if (formattedNotes == null || formattedNotes.isBlank()) {
            return "";
        }
        return "這次修改：\n" + formattedNotes.trim();
    }

    private static String formatGrouped(List<Release> selected) {
        StringBuilder text = new StringBuilder();
        for (Release release : selected) {
            if (text.length() > 0) {
                text.append("\n\n");
            }
            text.append('v').append(release.version).append('\n');
            String body = formatSingleBody(release.body);
            text.append(body.isEmpty() ? EMPTY_NOTES : body);
        }
        return text.toString();
    }

    static List<String> extractBullets(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        List<String> raw = new ArrayList<>();
        for (String line : body.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || isBoilerplate(trimmed)) {
                continue;
            }
            raw.add(normalizeBullet(trimmed));
        }
        return raw;
    }

    public static boolean isBoilerplate(String line) {
        if (line == null || line.isBlank()) {
            return false;
        }
        String trimmed = line.trim();
        return JAR_BOILERPLATE.matcher(trimmed).matches()
                || RELATIVE_HEADER.matcher(trimmed).matches();
    }

    static String normalizeBullet(String line) {
        String rest = line;
        if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("· ") || line.startsWith("• ")) {
            rest = line.substring(2).trim();
        } else if (line.startsWith("・")) {
            rest = line.substring("・".length()).trim();
        }
        return "・" + rest;
    }

    static String normalizeVersion(String version) {
        if (version == null) {
            return "";
        }
        String trimmed = version.trim();
        if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
            trimmed = trimmed.substring(1);
        }
        return trimmed;
    }
}
// #1577 test
