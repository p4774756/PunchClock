package com.example.plugin.shatteredpd;

/** GitHub Release 上的一個附檔。 */
final class ReleaseAsset {
    final String name;
    final String url;
    final long size;
    /** GitHub 提供的校驗碼（例如 {@code sha256:…}）；沒有時為空字串。 */
    final String digest;

    ReleaseAsset(String name, String url, long size) {
        this(name, url, size, "");
    }

    ReleaseAsset(String name, String url, long size, String digest) {
        this.name = name == null ? "" : name;
        this.url = url == null ? "" : url;
        this.size = size;
        this.digest = digest == null ? "" : digest;
    }

    /** sha256 十六進位小寫；沒有 sha256 校驗碼時回傳 null。 */
    String sha256() {
        String d = digest.trim();
        if (d.regionMatches(true, 0, "sha256:", 0, 7)) {
            String hex = d.substring(7).trim().toLowerCase(java.util.Locale.ROOT);
            return hex.matches("[0-9a-f]{64}") ? hex : null;
        }
        return null;
    }

    @Override
    public String toString() {
        return name;
    }
}
