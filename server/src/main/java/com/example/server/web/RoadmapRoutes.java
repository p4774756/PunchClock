package com.example.server.web;

import com.example.server.store.DevMachineStore;
import com.example.server.store.RoadmapModels;
import com.example.server.store.RoadmapProgress;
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
    private final DevMachineStore machines;

    public RoadmapRoutes(RoadmapService service) {
        this(service, null);
    }

    public RoadmapRoutes(RoadmapService service, DevMachineStore machines) {
        this.service = service;
        this.machines = machines;
    }

    public void register(Javalin app) {
        app.get("/api/roadmap", this::show);
    }

    private void show(Context ctx) {
        long now = System.currentTimeMillis();
        RoadmapService.View view = service.get(now);
        RoadmapModels.Document annotated = RoadmapProgress.annotate(
                new RoadmapModels.Document(view.issues, view.openPrLinkedIssues),
                RoadmapProgress.fromHeartbeats(machines, now));
        List<Map<String, Object>> issues = new ArrayList<>();
        for (int i = 0; i < annotated.issues.size(); i++) {
            RoadmapModels.Issue issue = annotated.issues.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("number", issue.number);
            row.put("title", issue.title);
            row.put("state", issue.state);
            row.put("status", issue.status);
            row.put("active", issue.active);
            row.put("updatedAt", issue.updatedAt);
            row.put("htmlUrl", issue.htmlUrl);
            if (issue.order != null) {
                row.put("order", issue.order);
            }
            issues.add(row);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("stale", view.stale);
        body.put("fetchedAt", view.fetchedAt);
        body.put("source", view.source);
        body.put("openCount", annotated.openCount);
        body.put("closedCount", annotated.closedCount);
        body.put("inProgressCount", annotated.inProgressCount);
        body.put("queuedCount", annotated.queuedCount);
        body.put("issues", issues);
        body.put("message", view.message);
        ctx.json(body);
    }
}
