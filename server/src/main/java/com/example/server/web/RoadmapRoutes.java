package com.example.server.web;

import com.example.server.store.RoadmapModels;
import com.example.server.store.RoadmapService;
import io.javalin.Javalin;
import io.javalin.http.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 施工進度。公開讀取，只回解析後的 Issues，不回 GitHub 原文。 */
public final class RoadmapRoutes {

    private final RoadmapService service;

    public RoadmapRoutes(RoadmapService service) {
        this.service = service;
    }

    public void register(Javalin app) {
        app.get("/api/roadmap", this::show);
    }

    private void show(Context ctx) {
        RoadmapService.View view = service.get(System.currentTimeMillis());
        List<Map<String, Object>> issues = new ArrayList<>();
        for (int i = 0; i < view.issues.size(); i++) {
            RoadmapModels.Issue issue = view.issues.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("number", issue.number);
            row.put("title", issue.title);
            row.put("state", issue.state);
            row.put("updatedAt", issue.updatedAt);
            row.put("htmlUrl", issue.htmlUrl);
            issues.add(row);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("stale", view.stale);
        body.put("fetchedAt", view.fetchedAt);
        body.put("source", view.source);
        body.put("openCount", view.openCount);
        body.put("closedCount", view.closedCount);
        body.put("issues", issues);
        body.put("message", view.message);
        ctx.json(body);
    }
}
