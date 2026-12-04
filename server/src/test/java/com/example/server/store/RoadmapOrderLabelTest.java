package com.example.server.store;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class RoadmapOrderLabelTest {

    @Test
    public void orderFromLabelVariants() {
        assertEquals(Integer.valueOf(3), RoadmapModels.orderFromLabels(Arrays.asList("enhancement", "順序:3")));
        assertEquals(Integer.valueOf(2), RoadmapModels.orderFromLabels(Arrays.asList("順序：5", "順序 2")));
        assertEquals(Integer.valueOf(7), RoadmapModels.orderFromLabels(List.of("order:7")));
        assertNull(RoadmapModels.orderFromLabels(List.of("順序:0", "順序", "bug")));
        assertNull(RoadmapModels.orderFromLabels(null));
    }

    @Test
    public void parseDocumentReadsOrderLabelAndKeepsItThroughActive() {
        JsonArray arr = JsonParser.parseString("["
                + "{\"number\":1299,\"title\":\"經絡\",\"state\":\"open\",\"updated_at\":\"2026-12-04T01:00:00Z\","
                + "\"labels\":[{\"name\":\"順序:2\"},{\"name\":\"enhancement\"}]},"
                + "{\"number\":1259,\"title\":\"舊單\",\"state\":\"open\",\"updated_at\":\"2026-12-03T01:00:00Z\",\"labels\":[]}"
                + "]").getAsJsonArray();
        List<RoadmapModels.Issue> issues = GithubIssueClient.parseIssues(arr, "p4774756/PunchClock");
        assertEquals(Integer.valueOf(2), issues.get(0).order);
        assertNull(issues.get(1).order);
        assertEquals(Integer.valueOf(2), issues.get(0).withActive(true).order);
        assertEquals(RoadmapModels.STATUS_IN_PROGRESS, issues.get(0).withActive(true).status);
    }
}
