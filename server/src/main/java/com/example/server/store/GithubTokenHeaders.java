package com.example.server.store;

import java.net.http.HttpRequest;

/**
 * 共用：有 PUNCHCLOCK_GITHUB_TOKEN 或 GITHUB_TOKEN 才加 Authorization。
 * Token 不可寫入 JSON／log。公開 repo 不強制需要 token。
 */
public final class GithubTokenHeaders {

    private GithubTokenHeaders() {
    }

    public static void apply(HttpRequest.Builder builder) {
        apply(builder, System.getenv("PUNCHCLOCK_GITHUB_TOKEN"), System.getenv("GITHUB_TOKEN"));
    }

    /** 測試用：先看 punchclock token，沒有再看 GITHUB_TOKEN。 */
    static void apply(HttpRequest.Builder builder, String punchclockToken, String githubToken) {
        if (builder == null) {
            return;
        }
        String token = firstNonBlank(punchclockToken, githubToken);
        if (token == null) {
            return;
        }
        String value = token.trim();
        if (!value.regionMatches(true, 0, "Bearer ", 0, 7)
                && !value.regionMatches(true, 0, "token ", 0, 6)) {
            value = "Bearer " + value;
        }
        builder.header("Authorization", value);
    }

    static String firstNonBlank(String punchclockToken, String githubToken) {
        if (punchclockToken != null && !punchclockToken.isBlank()) {
            return punchclockToken;
        }
        if (githubToken != null && !githubToken.isBlank()) {
            return githubToken;
        }
        return null;
    }
}
