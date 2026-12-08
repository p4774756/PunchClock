package com.example.plugin.pdftagger;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FieldKeyMatcherTest {

    @Test
    public void labelMatchesCommentWithHighConfidence() {
        JSONArray dto = new JSONArray();
        dto.put(new JSONObject()
                .put("path", "#data.fullName")
                .put("name", "fullName")
                .put("comment", "姓名"));
        JSONObject rec = FieldKeyMatcher.recommend("姓名", dto, new JSONObject());
        assertEquals("#data.fullName", rec.getString("key"));
        assertTrue(rec.getInt("confidence") >= 80);
        assertFalse(rec.getBoolean("low"));
    }

    @Test
    public void listsUnusedDtoAndDuplicateKeys() {
        JSONArray dto = new JSONArray();
        dto.put(new JSONObject().put("path", "#data.a").put("name", "a").put("comment", ""));
        dto.put(new JSONObject().put("path", "#data.b").put("name", "b").put("comment", ""));
        JSONArray names = new JSONArray().put("#data.a");
        JSONArray unused = FieldKeyMatcher.unusedDtoFields(dto, names);
        assertEquals(1, unused.length());
        assertEquals("#data.b", unused.getJSONObject(0).getString("path"));
        JSONArray usedTwice = new JSONArray().put("#data.a").put("#data.a");
        assertEquals(1, FieldKeyMatcher.duplicateKeys(usedTwice).size());
    }
}