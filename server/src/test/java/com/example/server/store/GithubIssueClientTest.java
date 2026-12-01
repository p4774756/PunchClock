package com.example.server.store;

import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class GithubIssueClientTest {

    @Test
    public void parseIssuesSkipsPullRequestsAndKeepsIssues() throws Exception {
        String json = "["
                + "{\"number\":1213,\"title\":\"施工進度\",\"state\":\"open\","
                + "\"updated_at\":\"2026-12-01T14:42:18Z\","
                + "\"html_url\":\"https://github.com/p4774756/PunchClock/issues/1213\"},"
                + "{\"number\":1211,\"title\":\"合併桌鐘\",\"state\":\"closed\","
                + "\"pull_request\":{\"url\":\"https://api.github.com/repos/p4774756/PunchClock/pulls/1211\"},"
                + "\"updated_at\":\"2026-12-01T14:30:00Z\","
                + "\"html_url\":\"https://github.com/p4774756/PunchClock/pull/1211\"},"
                + "{\"number\":1209,\"title\":\"魚缸狀態卡\",\"state\":\"OPEN\","
                + "\"updated_at\":\"2026-12-01T13:00:00Z\","
                + "\"html_url\":\"https://github.com/p4774756/PunchClock/issues/1209\"}"
                + "]";
        List<RoadmapModels.Issue> issues = GithubIssueClient.parseIssues(json, "p4774756/PunchClock");
        assertEquals(2, issues.size());
        assertEquals(1213, issues.get(0).number);
        assertEquals("施工進度", issues.get(0).title);
        assertEquals("open", issues.get(0).state);
        assertEquals("2026-12-01T14:42:18Z", issues.get(0).updatedAt);
        assertEquals("https://github.com/p4774756/PunchClock/issues/1213", issues.get(0).htmlUrl);
        assertEquals(1209, issues.get(1).number);
        assertEquals("open", issues.get(1).state);
        RoadmapModels.Document doc = new RoadmapModels.Document(issues);
        assertEquals(2, doc.openCount);
        assertEquals(0, doc.closedCount);
    }

    @Test
    public void parseIssuesIgnoresNullPullRequestKeyAndFillsUrl() throws Exception {
        String json = "[{\"number\":8,\"title\":\"補連結\",\"state\":\"closed\","
                + "\"pull_request\":null,\"updated_at\":\"2026-01-01T00:00:00Z\"}]";
        List<RoadmapModels.Issue> issues = GithubIssueClient.parseIssues(json, "p4774756/PunchClock");
        assertEquals(1, issues.size());
        assertEquals("closed", issues.get(0).state);
        assertEquals("https://github.com/p4774756/PunchClock/issues/8", issues.get(0).htmlUrl);
    }

    @Test
    public void parseIssuesRejectsObjectPayload() {
        try {
            GithubIssueClient.parseIssues("{\"message\":\"API rate limit exceeded\"}", "p4774756/PunchClock");
            fail("expected IOException");
        } catch (IOException ex) {
            assertTrue(ex.getMessage().contains("array"));
        }
    }

    @Test
    public void parseIssuesSkipsBrokenRows() throws Exception {
        String json = "[{\"title\":\"沒有編號\"},{\"number\":\"x\"},{\"number\":42,\"title\":\"好的\",\"state\":\"open\"}]";
        List<RoadmapModels.Issue> issues = GithubIssueClient.parseIssues(json, "acme/repo");
        assertEquals(1, issues.size());
        assertEquals(42, issues.get(0).number);
        assertEquals("https://github.com/acme/repo/issues/42", issues.get(0).htmlUrl);
    }

    @Test
    public void parseDocumentCollectsOpenPrLinkedIssuesWithoutListingPrs() throws Exception {
        String json = "["
                + "{\"number\":1225,\"title\":\"施工進度狀態\",\"state\":\"open\","
                + "\"updated_at\":\"2026-12-02T00:00:00Z\","
                + "\"html_url\":\"https://github.com/p4774756/PunchClock/issues/1225\"},"
                + "{\"number\":1300,\"title\":\"Closes #1225\",\"state\":\"open\","
                + "\"body\":\"Please merge. Closes #1225\","
                + "\"head\":{\"ref\":\"ai/issue-1225\"},"
                + "\"pull_request\":{\"url\":\"https://api.github.com/repos/p4774756/PunchClock/pulls/1300\"},"
                + "\"updated_at\":\"2026-12-02T00:10:00Z\","
                + "\"html_url\":\"https://github.com/p4774756/PunchClock/pull/1300\"},"
                + "{\"number\":1299,\"title\":\"Closes #1199\",\"state\":\"closed\","
                + "\"body\":\"Closes #1199\","
                + "\"pull_request\":{\"url\":\"https://api.github.com/repos/p4774756/PunchClock/pulls/1299\"},"
                + "\"updated_at\":\"2026-12-01T00:00:00Z\","
                + "\"html_url\":\"https://github.com/p4774756/PunchClock/pull/1299\"},"
                + "{\"number\":1199,\"title\":\"還沒開始\",\"state\":\"open\","
                + "\"updated_at\":\"2026-12-01T00:00:00Z\","
                + "\"html_url\":\"https://github.com/p4774756/PunchClock/issues/1199\"}"
                + "]";
        RoadmapModels.Document doc = GithubIssueClient.parseDocument(json, "p4774756/PunchClock");
        assertEquals(2, doc.issues.size());
        assertEquals(1225, doc.issues.get(0).number);
        assertEquals(1199, doc.issues.get(1).number);
        assertEquals(Set.of(1225), doc.openPrLinkedIssues);
        assertFalse(doc.openPrLinkedIssues.contains(1199));
        assertFalse(doc.openPrLinkedIssues.contains(1300));
    }
}
