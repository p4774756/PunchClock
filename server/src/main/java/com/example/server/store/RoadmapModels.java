package com.example.server.store;

import java.util.Collections;
import java.util.List;

/** 施工進度（即時 GitHub Issues 清單）。 */
public final class RoadmapModels {

    private RoadmapModels() {
    }

    public static final class Issue {
        public final int number;
        public final String title;
        public final String state;
        public final String updatedAt;
        public final String htmlUrl;

        public Issue(int number, String title, String state, String updatedAt, String htmlUrl) {
            this.number = number;
            this.title = title == null ? "" : title;
            this.state = "closed".equalsIgnoreCase(state) ? "closed" : "open";
            this.updatedAt = updatedAt == null ? "" : updatedAt;
            this.htmlUrl = htmlUrl == null ? "" : htmlUrl;
        }

        public boolean isOpen() {
            return "open".equals(state);
        }
    }

    public static final class Document {
        public final List<Issue> issues;
        public final int openCount;
        public final int closedCount;

        public Document(List<Issue> issues) {
            this.issues = issues == null ? Collections.emptyList() : issues;
            int open = 0;
            int closed = 0;
            for (int i = 0; i < this.issues.size(); i++) {
                if (this.issues.get(i).isOpen()) {
                    open++;
                } else {
                    closed++;
                }
            }
            this.openCount = open;
            this.closedCount = closed;
        }
    }
}
