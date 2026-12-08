package com.example.plugin.pdftagger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 依標籤文字對 DTO 欄位與本機學習字典推薦 key 與信心分數。 */
public final class FieldKeyMatcher {

    private FieldKeyMatcher() {
    }

    public static JSONObject recommend(String label, JSONArray dtoFields, JSONObject dictionary) {
        String norm = normalize(label);
        List<Scored> scored = new ArrayList<>();
        if (dictionary != null) {
            Iterator<String> keys = dictionary.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (normalize(k).equals(norm)) {
                    scored.add(new Scored(dictionary.getString(k), 95, "dictionary"));
                }
            }
        }
        for (int i = 0; i < dtoFields.length(); i++) {
            JSONObject row = dtoFields.getJSONObject(i);
            String path = row.optString("path", "");
            String name = row.optString("name", "");
            String comment = row.optString("comment", "");
            int c = score(norm, name, comment);
            if (c > 0) {
                scored.add(new Scored(path, c, "dto"));
            }
        }
        scored.sort(Comparator.comparingInt((Scored s) -> s.score).reversed());
        JSONObject out = new JSONObject();
        if (scored.isEmpty()) {
            out.put("key", "");
            out.put("confidence", 0);
            out.put("low", true);
            return out;
        }
        Scored best = scored.get(0);
        out.put("key", best.key);
        out.put("confidence", best.score);
        out.put("low", best.score < 70);
        return out;
    }

    public static JSONArray matchDrafts(JSONArray drafts, JSONArray dtoFields, JSONObject dictionary) {
        JSONArray out = new JSONArray();
        for (int i = 0; i < drafts.length(); i++) {
            JSONObject d = new JSONObject(drafts.getJSONObject(i).toString());
            String label = d.optString("label", "");
            int cell = d.optInt("cellIndex", -1);
            if (cell >= 0) {
                // 一排小格：同一個 DTO 欄位一格一字，key 為「路徑#0」「路徑#1」…
                JSONObject rec = recommend(label, dtoFields, dictionary);
                String base = stripCellSuffix(rec.optString("key", ""));
                if (!base.isEmpty()) {
                    d.put("suggestedKey", base + "#" + cell);
                    d.put("confidence", rec.optInt("confidence", 0));
                    d.put("lowConfidence", rec.optBoolean("low", true));
                }
                out.put(d);
                continue;
            }
            if (d.optString("suggestedKey", "").isEmpty() || d.optInt("confidence", 0) <= 0) {
                JSONObject rec = recommend(label, dtoFields, dictionary);
                if (d.optString("suggestedKey", "").isEmpty()) {
                    d.put("suggestedKey", rec.optString("key", ""));
                }
                if (d.optInt("confidence", 0) <= 0) {
                    d.put("confidence", rec.optInt("confidence", 0));
                    d.put("lowConfidence", rec.optBoolean("low", true));
                }
            }
            out.put(d);
        }
        return out;
    }

    public static JSONArray unusedDtoFields(JSONArray dtoFields, JSONArray existingFieldNames) {
        List<String> used = new ArrayList<>();
        for (int i = 0; i < existingFieldNames.length(); i++) {
            used.add(existingFieldNames.optString(i, ""));
        }
        JSONArray out = new JSONArray();
        for (int i = 0; i < dtoFields.length(); i++) {
            JSONObject row = dtoFields.getJSONObject(i);
            String path = row.optString("path", "");
            if (!used.contains(path)) {
                out.put(new JSONObject(row.toString()));
            }
        }
        return out;
    }

    public static List<String> duplicateKeys(JSONArray fieldNames) {
        Map<String, Integer> count = new java.util.LinkedHashMap<>();
        List<String> dups = new ArrayList<>();
        for (int i = 0; i < fieldNames.length(); i++) {
            String n = fieldNames.optString(i, "");
            if (n.isEmpty()) {
                continue;
            }
            count.merge(n, 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> e : count.entrySet()) {
            if (e.getValue() > 1) {
                dups.add(e.getKey());
            }
        }
        return dups;
    }

    static String stripCellSuffix(String key) {
        return key == null ? "" : key.replaceFirst("#\\d+$", "");
    }

    private static int score(String normLabel, String fieldName, String comment) {
        if (normLabel.isEmpty()) {
            return 0;
        }
        String normComment = normalize(comment);
        String normName = normalize(fieldName);
        if (!normComment.isEmpty() && normComment.equals(normLabel)) {
            return 100;
        }
        if (!normComment.isEmpty() && (normComment.contains(normLabel) || normLabel.contains(normComment))) {
            return 82;
        }
        if (normName.equals(normLabel)) {
            return 78;
        }
        if (normName.contains(normLabel) || normLabel.contains(normName)) {
            return 62;
        }
        return 0;
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String t = text.trim().toLowerCase(Locale.ROOT);
        t = t.replaceAll("[：:・/\\\\|，,。．.\\s]+", "");
        return t;
    }

    private static final class Scored {
        final String key;
        final int score;
        final String source;

        Scored(String key, int score, String source) {
            this.key = key;
            this.score = score;
            this.source = source;
        }
    }
}