package com.example.plugin.pdftagger;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class JavaDtoParserTest {

    @Test
    public void parsesNestedPathsAndComments() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("FormDto.java", ""
                + "package demo;\n"
                + "public class FormDto {\n"
                + "  /** 姓名 */\n"
                + "  private String fullName;\n"
                + "  private Address addr;\n"
                + "}\n");
        sources.put("Address.java", ""
                + "package demo;\n"
                + "public class Address {\n"
                + "  private String street;\n"
                + "}\n");
        JSONArray fields = JavaDtoParser.parseSources(sources);
        JSONObject byName = indexByPath(fields);
        assertEquals("姓名", byName.getJSONObject("#data.fullName").getString("comment"));
        assertEquals("#data.addr.street", byName.getJSONObject("#data.addr.street").getString("path"));
    }

    @Test
    public void parseUploadAcceptsJSONArray() {
        JSONArray files = new JSONArray();
        files.put(new JSONObject()
                .put("name", "A.java")
                .put("text", "package x;\nclass A {\n  /** 代碼 */\n  private String code;\n}\n"));
        JSONArray fields = JavaDtoParser.parseUpload(files);
        assertEquals(1, fields.length());
        assertEquals("#data.code", fields.getJSONObject(0).getString("path"));
        assertTrue(fields.getJSONObject(0).getString("comment").contains("代碼"));
    }

    private static JSONObject indexByPath(JSONArray fields) {
        JSONObject map = new JSONObject();
        for (int i = 0; i < fields.length(); i++) {
            JSONObject row = fields.getJSONObject(i);
            map.put(row.getString("path"), row);
        }
        return map;
    }
}