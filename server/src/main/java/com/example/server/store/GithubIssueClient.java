package com.example.server.store;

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

/**
 * 讀 GitHub Issues（state=all、最近更新 100 筆），過濾 Pull Request。
 * 可選 PUNCHCLOCK_GITHUB_TOKEN 或 GITHUB_TOKEN，沒有也能讀公開 repo。
 */
public final class GithubIssueClient implements RoadmapService.Fetcher {

    static final String ISSUES_QUERY = "?state=all&per_page=100&sort=updated&direction=desc";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Override
    public RoadmapModels.Document fetch(String repo) throws IOException {
        if (repo == null || !repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) {
            throw new IOException("roadmap repo");
        }
        String body = getArray("/repos/" + repo + "/issues" + ISSUES_QUERY);
        return new RoadmapModels.Document(parseIssues(body, repo));
    }

    /** 解析 GitHub issues 陣列，略過帶 {@code pull_request} 的項目。 */
    public static List<RoadmapModels.Issue> parseIssues(String json, String repo) throws IOException {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json == null ? "" : json);
        } catch (RuntimeException ex) {
            throw new IOException("roadmap array", ex);
        }
        if (!parsed.isJsonArray()) {
            throw new IOException("roadmap array");
        }
        return parseIssues(parsed.getAsJsonArray(), repo);
    }

    static List<RoadmapModels.Issue> parseIssues(JsonArray arr, String repo) throws IOException {
        List<RoadmapModels.Issue> out = new ArrayList<>();
        if (arr == null) {
            return out;
        }
        String safeRepo = repo == null || repo.isBlank() ? RoadmapService.DEFAULT_REPO : repo.trim();
        for (JsonElement el : arr) {
            if (el == null || !el.isJsonObject()) {
                continue;
            }
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("pull_request") && !obj.get("pull_request").isJsonNull()) {
                continue;
            }
            if (!obj.has("number") || obj.get("number").isJsonNull()) {
                continue;
            }
            int number;
            try {
                number = obj.get("number").getAsInt();
            } catch (RuntimeException ex) {
                continue;
            }
            String title = text(obj, "title");
            String state = text(obj, "state");
            String updatedAt = text(obj, "updated_at");
            String htmlUrl = text(obj, "html_url");
            if (htmlUrl.isEmpty()) {
                htmlUrl = "https://github.com/" + safeRepo + "/issues/" + number;
            }
            out.add(new RoadmapModels.Issue(number, title, state, updatedAt, htmlUrl));
        }
        return out;
    }

    private String getArray(String path) throws IOException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("https://api.github.com" + path))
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
            throw new IOException("roadmap interrupted", ex);
        }
        if (response.statusCode() != 200) {
            throw new IOException("roadmap http " + response.statusCode());
        }
        JsonElement parsed = JsonParser.parseString(response.body());
        if (!parsed.isJsonArray()) {
            throw new IOException("roadmap array");
        }
        return response.body();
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
