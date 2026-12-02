package com.example.server.store;

import com.example.server.ClientRelease;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 讀 GitHub 近期 Release。優先 {@code /releases?per_page=20} 以便整理跨版本說明；
 * 失敗時退回 {@code /releases/latest}。有 PUNCHCLOCK_GITHUB_TOKEN 才帶 Authorization。
 */
public final class GithubClientReleaseClient implements ClientReleaseService.Fetcher {

    static final String DEFAULT_API_BASE = "https://api.github.com";

    private final HttpClient http;
    private final String apiBase;

    public GithubClientReleaseClient() {
        this(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build(), DEFAULT_API_BASE);
    }

    GithubClientReleaseClient(HttpClient http, String apiBase) {
        this.http = http;
        this.apiBase = apiBase == null || apiBase.isBlank() ? DEFAULT_API_BASE : trimSlash(apiBase);
    }

    @Override
    public ClientRelease fetch(String repo) throws IOException {
        if (repo == null || !repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) {
            throw new IOException("client-release repo");
        }
        try {
            JsonElement list = getJson("/repos/" + repo + "/releases?per_page=20");
            ClientRelease fromList = ClientRelease.fromGithubList(list);
            if (fromList.isAvailable()) {
                return fromList;
            }
        } catch (IOException ignored) {
            // 退回 /releases/latest
        }
        JsonElement parsed = getJson("/repos/" + repo + "/releases/latest");
        if (!parsed.isJsonObject()) {
            throw new IOException("client-release object");
        }
        ClientRelease release = ClientRelease.fromGithub(parsed.getAsJsonObject());
        if (!release.isAvailable()) {
            throw new IOException("client-release jar asset");
        }
        return release;
    }

    private JsonElement getJson(String path) throws IOException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(apiBase + path))
                .timeout(Duration.ofSeconds(8))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "PunchClock")
                .GET();
        GithubTokenHeaders.apply(builder);
        HttpResponse<String> response;
        try {
            response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("client-release interrupted", ex);
        }
        if (response.statusCode() != 200) {
            throw new IOException("client-release http " + response.statusCode());
        }
        try {
            return JsonParser.parseString(response.body() == null ? "" : response.body());
        } catch (RuntimeException ex) {
            throw new IOException("client-release json", ex);
        }
    }

    private static String trimSlash(String base) {
        String trimmed = base.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
