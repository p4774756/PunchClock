package com.example.plugin.classicgames;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 極簡 INI 編輯：只改指定的鍵，其他行（含註解、未知區段）原封不動。區段與鍵名不分大小寫。 */
final class IniFile {

    private final List<String> lines;

    private IniFile(List<String> lines) {
        this.lines = lines;
    }

    static IniFile load(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return new IniFile(new ArrayList<>());
        }
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        List<String> out = new ArrayList<>();
        for (String l : text.split("\r?\n", -1)) {
            out.add(l);
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) {
            out.remove(out.size() - 1);
        }
        return new IniFile(out);
    }

    static IniFile parse(String text) {
        List<String> out = new ArrayList<>();
        for (String l : text.split("\r?\n", -1)) {
            out.add(l);
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) {
            out.remove(out.size() - 1);
        }
        return new IniFile(out);
    }

    private static String sectionOf(String line) {
        String t = line.trim();
        if (t.startsWith("[") && t.endsWith("]")) {
            return t.substring(1, t.length() - 1).trim();
        }
        return null;
    }

    private static String keyOf(String line) {
        String t = line.trim();
        if (t.isEmpty() || t.startsWith(";") || t.startsWith("#")) {
            return null;
        }
        int eq = t.indexOf('=');
        return eq <= 0 ? null : t.substring(0, eq).trim();
    }

    String get(String section, String key) {
        String cur = "";
        for (String l : lines) {
            String s = sectionOf(l);
            if (s != null) {
                cur = s;
                continue;
            }
            String k = keyOf(l);
            if (k != null && cur.equalsIgnoreCase(section) && k.equalsIgnoreCase(key)) {
                return l.substring(l.indexOf('=') + 1).trim();
            }
        }
        return null;
    }

    void set(String section, String key, String value) {
        String cur = "";
        int sectionEnd = -1;
        boolean inSection = false;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            String s = sectionOf(l);
            if (s != null) {
                cur = s;
                inSection = cur.equalsIgnoreCase(section);
                if (inSection) {
                    sectionEnd = i + 1;
                }
                continue;
            }
            if (inSection) {
                String k = keyOf(l);
                if (k != null && k.equalsIgnoreCase(key)) {
                    lines.set(i, key + " = " + value);
                    return;
                }
                if (!l.trim().isEmpty()) {
                    sectionEnd = i + 1;
                }
            }
        }
        if (sectionEnd >= 0) {
            lines.add(sectionEnd, key + " = " + value);
        } else {
            if (!lines.isEmpty() && !lines.get(lines.size() - 1).trim().isEmpty()) {
                lines.add("");
            }
            lines.add("[" + section + "]");
            lines.add(key + " = " + value);
        }
    }

    String text() {
        return String.join(System.lineSeparator(), lines) + System.lineSeparator();
    }

    void save(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(tmp, text().getBytes(StandardCharsets.UTF_8));
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
}
