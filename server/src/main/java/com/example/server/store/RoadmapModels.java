package com.example.server.store;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 施工進度（即時 GitHub Issues 清單）。 */
public final class RoadmapModels {

    public static final String STATUS_IN_PROGRESS = "in_progress";
    public static final String STATUS_QUEUED = "queued";
    public static final String STATUS_CLOSED = "closed";

    private RoadmapModels() {
    }

    public static final class Issue {
        public final int number;
        public final String title;
        public final String state;
        public final String updatedAt;
        public final String htmlUrl;
        /** open issue：in_progress 或 queued；已關閉為 closed。 */
        public final String status;
        public final boolean active;

        public Issue(int number, String title, String state, String updatedAt, String htmlUrl) {
            this(number, title, state, updatedAt, htmlUrl, null, null);
        }

        public Issue(int number, String title, String state, String updatedAt, String htmlUrl,
                     String status, Boolean active) {
            this.number = number;
            this.title = title == null ? "" : title;
            this.state = "closed".equalsIgnoreCase(state) ? "closed" : "open";
            this.updatedAt = updatedAt == null ? "" : updatedAt;
            this.htmlUrl = htmlUrl == null ? "" : htmlUrl;
            if ("closed".equals(this.state)) {
                this.status = STATUS_CLOSED;
                this.active = false;
            } else if (STATUS_IN_PROGRESS.equals(status) || Boolean.TRUE.equals(active)) {
                this.status = STATUS_IN_PROGRESS;
                this.active = true;
            } else {
                this.status = STATUS_QUEUED;
                this.active = false;
            }
        }

        public boolean isOpen() {
            return "open".equals(state);
        }

        public Issue withActive(boolean inProgress) {
            if (!isOpen()) {
                if (STATUS_CLOSED.equals(status) && !active) {
                    return this;
                }
                return new Issue(number, title, state, updatedAt, htmlUrl, STATUS_CLOSED, false);
            }
            if (this.active == inProgress
                    && (inProgress ? STATUS_IN_PROGRESS : STATUS_QUEUED).equals(status)) {
                return this;
            }
            return new Issue(number, title, state, updatedAt, htmlUrl,
                    inProgress ? STATUS_IN_PROGRESS : STATUS_QUEUED, inProgress);
        }
    }

    public static final class Document {
        public final List<Issue> issues;
        public final int openCount;
        public final int closedCount;
        public final int inProgressCount;
        public final int queuedCount;
        /** 同一批 /issues 回應中，open PR 標題／正文／分支所引用的 issue 編號。 */
        public final Set<Integer> openPrLinkedIssues;

        public Document(List<Issue> issues) {
            this(issues, Collections.emptySet());
        }

        public Document(List<Issue> issues, Set<Integer> openPrLinkedIssues) {
            this.issues = issues == null ? Collections.emptyList() : issues;
            this.openPrLinkedIssues = openPrLinkedIssues == null
                    ? Collections.emptySet()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(openPrLinkedIssues));
            int open = 0;
            int closed = 0;
            int inProgress = 0;
            int queued = 0;
            for (int i = 0; i < this.issues.size(); i++) {
                Issue issue = this.issues.get(i);
                if (issue == null) {
                    continue;
                }
                if (issue.isOpen()) {
                    open++;
                    if (issue.active || STATUS_IN_PROGRESS.equals(issue.status)) {
                        inProgress++;
                    } else {
                        queued++;
                    }
                } else {
                    closed++;
                }
            }
            this.openCount = open;
            this.closedCount = closed;
            this.inProgressCount = inProgress;
            this.queuedCount = queued;
        }
    }
}
