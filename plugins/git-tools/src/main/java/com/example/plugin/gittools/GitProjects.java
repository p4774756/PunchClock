package com.example.plugin.gittools;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/** 常用 Git 專案資料夾清單（#1279），以 java.util.prefs 存在本機，不上傳。 */
public final class GitProjects {

    private static final String KEY = "projects";
    private static final String SEP = "\n";

    private final Supplier<String> reader;
    private final Consumer<String> writer;
    private final List<Path> items = new ArrayList<>();

    public GitProjects() {
        this(() -> prefs().get(KEY, ""), v -> prefs().put(KEY, v));
    }

    GitProjects(Supplier<String> reader, Consumer<String> writer) {
        this.reader = reader;
        this.writer = writer;
        load();
    }

    private static Preferences prefs() {
        return Preferences.userRoot().node("com/example/punchclock/gittools");
    }

    private void load() {
        items.clear();
        String raw = reader.get();
        if (raw == null) {
            return;
        }
        for (String line : raw.split(SEP)) {
            String t = line.trim();
            if (!t.isEmpty()) {
                items.add(Paths.get(t));
            }
        }
    }

    public List<Path> list() {
        return Collections.unmodifiableList(items);
    }

    /** 加入專案；不是資料夾回 false，已存在回 true（不重複）。 */
    public boolean add(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return false;
        }
        Path norm = dir.toAbsolutePath().normalize();
        if (!items.contains(norm)) {
            items.add(norm);
            save();
        }
        return true;
    }

    public void remove(Path dir) {
        if (items.remove(dir)) {
            save();
        }
    }

    private void save() {
        StringBuilder sb = new StringBuilder();
        for (Path p : items) {
            if (sb.length() > 0) {
                sb.append(SEP);
            }
            sb.append(p);
        }
        String v = sb.toString();
        if (v.length() > Preferences.MAX_VALUE_LENGTH) {
            v = v.substring(0, v.lastIndexOf(SEP, Preferences.MAX_VALUE_LENGTH));
        }
        writer.accept(v);
    }
}
