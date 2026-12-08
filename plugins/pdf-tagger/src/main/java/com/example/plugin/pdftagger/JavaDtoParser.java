package com.example.plugin.pdftagger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 簡易 Java DTO 原始檔解析（只讀、無額外依賴）：欄位名稱、型別、Javadoc／行註解，巢狀路徑 #data.a.b。
 */
public final class JavaDtoParser {

    private static final Pattern FIELD = Pattern.compile(
            "(?:private|protected|public)\\s+([\\w.<>,?\\[\\]\\s]+?)\\s+(\\w+)\\s*(?:=[^;]*)?;");
    private static final Pattern CLASS_NAME = Pattern.compile(
            "(?:class|interface|enum|record)\\s+(\\w+)");

    private JavaDtoParser() {
    }

    public static JSONArray parseSources(Map<String, String> fileNameToSource) {
        Map<String, String> fqnBySimple = new LinkedHashMap<>();
        Map<String, List<RawField>> fieldsByFqn = new LinkedHashMap<>();
        for (String src : fileNameToSource.values()) {
            if (src == null || src.trim().isEmpty()) {
                continue;
            }
            Matcher cm = CLASS_NAME.matcher(src);
            if (!cm.find()) {
                continue;
            }
            String simple = cm.group(1);
            String pkg = packageName(src);
            String fqn = pkg.isEmpty() ? simple : pkg + "." + simple;
            fqnBySimple.put(simple, fqn);
            fieldsByFqn.put(fqn, parseClassFields(src));
        }
        JSONArray out = new JSONArray();
        for (String fqn : fieldsByFqn.keySet()) {
            emitPaths(out, fqn, new ArrayList<>(), fieldsByFqn, fqnBySimple, 0);
        }
        return out;
    }

    public static JSONArray parsePath(Path root) throws IOException {
        Map<String, String> sources = new LinkedHashMap<>();
        if (Files.isRegularFile(root)) {
            if (root.toString().endsWith(".java")) {
                sources.put(root.getFileName().toString(), Files.readString(root, StandardCharsets.UTF_8));
            }
        } else if (Files.isDirectory(root)) {
            Files.walk(root, 8, FileVisitOption.FOLLOW_LINKS)
                    .filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                    .forEach(p -> {
                        try {
                            sources.put(p.getFileName().toString(), Files.readString(p, StandardCharsets.UTF_8));
                        } catch (IOException ignored) {
                            // 跳過讀不了的檔案
                        }
                    });
        }
        return parseSources(sources);
    }

    public static JSONArray parseUpload(JSONArray files) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            String name = f.optString("name", "Dto" + i + ".java");
            String text = f.optString("text", "");
            sources.put(name, text);
        }
        return parseSources(sources);
    }

    private static void emitPaths(JSONArray out, String fqn, List<String> prefix,
            Map<String, List<RawField>> fieldsByFqn, Map<String, String> fqnBySimple, int depth) {
        if (depth > 6) {
            return;
        }
        List<RawField> fields = fieldsByFqn.get(fqn);
        if (fields == null) {
            return;
        }
        for (RawField f : fields) {
            String simpleType = simpleType(f.type);
            List<String> pathParts = new ArrayList<>(prefix);
            pathParts.add(f.name);
            String nestedFqn = fqnBySimple.get(simpleType);
            if (nestedFqn != null && fieldsByFqn.containsKey(nestedFqn) && !isPrimitiveOrString(simpleType)) {
                emitPaths(out, nestedFqn, pathParts, fieldsByFqn, fqnBySimple, depth + 1);
            } else {
                JSONObject row = new JSONObject();
                row.put("path", "#data." + String.join(".", pathParts));
                row.put("name", f.name);
                row.put("type", f.type.trim());
                row.put("comment", f.comment == null ? "" : f.comment);
                row.put("className", fqn.substring(fqn.lastIndexOf('.') + 1));
                out.put(row);
            }
        }
    }

    private static String packageName(String src) {
        Matcher m = Pattern.compile("package\\s+([\\w.]+)\\s*;").matcher(src);
        return m.find() ? m.group(1) : "";
    }

    private static List<RawField> parseClassFields(String src) {
        List<RawField> out = new ArrayList<>();
        String[] lines = src.split("\n", -1);
        String pendingComment = "";
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.startsWith("/**")) {
                pendingComment = readBlockComment(lines, i);
                int end = line.indexOf("*/");
                if (end >= 0 && end + 2 < line.length()) {
                    line = line.substring(end + 2).trim();
                    Matcher inline = FIELD.matcher(line);
                    if (inline.find()) {
                        out.add(new RawField(inline.group(2), inline.group(1).trim(), pendingComment));
                        pendingComment = "";
                        continue;
                    }
                }
                while (i < lines.length && !lines[i].trim().contains("*/")) {
                    i++;
                }
                continue;
            }
            if (line.startsWith("//")) {
                pendingComment = line.substring(2).trim();
                continue;
            }
            if (line.contains("/**") && !line.startsWith("/**")) {
                Matcher jm = Pattern.compile("/\\*\\*(.*?)\\*/").matcher(line);
                if (jm.find()) {
                    pendingComment = jm.group(1).trim();
                }
                int after = line.indexOf("*/");
                if (after >= 0) {
                    line = line.substring(after + 2).trim();
                }
            }
            Matcher m = FIELD.matcher(line);
            if (m.find()) {
                String type = m.group(1).trim();
                String name = m.group(2);
                if ("class".equals(name) || "interface".equals(name) || type.matches("(?s).*\\bstatic\\b.*")) {
                    pendingComment = "";
                    continue;
                }
                type = type.replaceAll("\\b(?:final|transient|volatile)\\s+", "").trim();
                out.add(new RawField(name, type, pendingComment));
                pendingComment = "";
            } else if (!line.isEmpty() && !line.startsWith("@")) {
                pendingComment = "";
            }
        }
        return out;
    }

    private static String readBlockComment(String[] lines, int start) {
        StringBuilder block = new StringBuilder();
        for (int i = start; i < lines.length; i++) {
            if (block.length() > 0) {
                block.append('\n');
            }
            block.append(lines[i]);
            if (lines[i].contains("*/")) {
                break;
            }
        }
        Matcher m = Pattern.compile("/\\*\\*(.*?)\\*/", Pattern.DOTALL).matcher(block.toString());
        if (!m.find()) {
            return "";
        }
        return m.group(1).replaceAll("(?m)^\\s*\\*\\s?", "").trim();
    }

    private static String simpleType(String type) {
        String t = type.trim();
        int gen = t.indexOf('<');
        if (gen > 0) {
            t = t.substring(0, gen).trim();
        }
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    private static boolean isPrimitiveOrString(String type) {
        String t = type.toLowerCase(Locale.ROOT);
        switch (t) {
            case "string":
            case "int":
            case "integer":
            case "long":
            case "short":
            case "byte":
            case "boolean":
            case "double":
            case "float":
            case "bigdecimal":
            case "localdate":
            case "localdatetime":
            case "offsetdatetime":
                return true;
            default:
                return false;
        }
    }

    private static final class RawField {
        final String name;
        final String type;
        final String comment;

        RawField(String name, String type, String comment) {
            this.name = name;
            this.type = type;
            this.comment = comment;
        }
    }
}