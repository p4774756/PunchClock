package com.example.server.web;

import com.example.BuildInfo;
import com.example.server.util.HtmlEscape;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 網站標題列版本資訊（#1323）。版號用部署的 git commit 短碼（Render 執行時提供 {@code RENDER_GIT_COMMIT}），
 * 每次部署自動變；時間改成「更新於 N 小時前」，完整部署時間放 title（台北）。
 */
public final class SiteVersion {

    static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm");
    static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("MM/dd HH:mm");

    private SiteVersion() {
    }

    /** RENDER_GIT_COMMIT 的前 7 碼；不是十六進位就當沒有。 */
    public static String shortCommit(Map<String, String> env) {
        String raw = env == null ? null : env.get("RENDER_GIT_COMMIT");
        if (raw == null) {
            return "";
        }
        String c = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (c.length() < 7 || !c.matches("[0-9a-f]+")) {
            return "";
        }
        return c.substring(0, 7);
    }

    /** RENDER_GIT_COMMIT 的完整 sha（小寫十六進位 40 碼）；格式不對就當沒有。 */
    public static String fullCommit(Map<String, String> env) {
        String raw = env == null ? null : env.get("RENDER_GIT_COMMIT");
        if (raw == null) {
            return "";
        }
        String c = raw.trim().toLowerCase(java.util.Locale.ROOT);
        return c.matches("[0-9a-f]{7,64}") ? c : "";
    }

    /**
     * #1578 部署確認用：GET /api/site-version 的內容。只有公開的 commit sha 與建置時間，沒有任何秘密；
     * 本機開發沒有 commit 時 commit 為空字串。
     */
    public static Map<String, String> versionJson(Map<String, String> env, String buildIso) {
        return Map.of(
                "commit", fullCommit(env),
                "buildTime", buildIso == null ? "" : buildIso);
    }

    /** 「網站 c7479ab」；本機開發沒有 commit 時退回「網站 v4.0.0」。 */
    public static String label(String version, String commit) {
        if (commit != null && !commit.isEmpty()) {
            return "網站 " + commit;
        }
        String v = version == null || version.isBlank() ? BuildInfo.DEV_VERSION : version.trim();
        return "網站 v" + v;
    }

    public static String title(String version, String commit) {
        String v = version == null || version.isBlank() ? BuildInfo.DEV_VERSION : version.trim();
        return "網站版本 " + v + (commit == null || commit.isEmpty() ? "" : " · commit " + commit);
    }

    /** 標題列整段 HTML（含 data-rel-time，前端每分鐘刷新相對時間）。 */
    public static String headerHtml(String version, String commit, String buildIso) {
        StringBuilder sb = new StringBuilder();
        sb.append("<span class=\"site-version-tag\" title=\"").append(HtmlEscape.escape(title(version, commit)))
                .append("\">").append(HtmlEscape.escape(label(version, commit))).append("</span>");
        Instant built = parse(buildIso);
        sb.append(" · ");
        if (built == null) {
            sb.append("<span class=\"site-version-time\">開發版</span>");
            return sb.toString();
        }
        ZonedDateTime tpe = built.atZone(BuildInfo.TAIPEI);
        String full = FULL.format(tpe);
        sb.append("<time class=\"site-version-time\" data-rel-time datetime=\"").append(HtmlEscape.escape(built.toString()))
                .append("\" data-rel-prefix=\"更新於 \" data-rel-title=\"部署於 \" title=\"部署於 ")
                .append(HtmlEscape.escape(full)).append(" 台北\">")
                .append("更新於 ").append(HtmlEscape.escape(relative(built, Instant.now()))).append("</time>");
        return sb.toString();
    }

    /** 與前端 relative-time.js 同規則：剛剛、N 分鐘前、N 小時前、N 天前。 */
    public static String relative(Instant then, Instant now) {
        long diff = Math.max(0, now.toEpochMilli() - then.toEpochMilli());
        long min = diff / 60000L;
        if (min < 1) {
            return "剛剛";
        }
        if (min < 60) {
            return min + " 分鐘前";
        }
        long hours = min / 60;
        if (hours < 24) {
            return hours + " 小時前";
        }
        return (hours / 24) + " 天前";
    }

    static Instant parse(String iso) {
        if (iso == null || iso.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(iso.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
