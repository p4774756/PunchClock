package com.example.plugin.gittools;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/** 常用 Git 專案資料夾清單（#1279），以 java.util.prefs 存在本機，不上傳。 */
public final class GitProjects {

    private static final String KEY = "projects";
    private static final String SEP = "\n";
    /** 專案暱稱另存一個鍵，原本只存路徑的「projects」格式完全不變。每行「路徑\t暱稱」。 */
    private static final String NICK_KEY = "projectNicknames";
    private static final String NICK_SEP = "\t";

    private final Supplier<String> reader;
    private final Consumer<String> writer;
    private final Supplier<String> nickReader;
    private final Consumer<String> nickWriter;
    private final List<Path> items = new ArrayList<>();
    private final Map<Path, String> nicknames = new LinkedHashMap<>();

    public GitProjects() {
        this(() -> prefs().get(KEY, ""), v -> prefs().put(KEY, v),
                () -> prefs().get(NICK_KEY, ""), v -> prefs().put(NICK_KEY, v));
    }

    GitProjects(Supplier<String> reader, Consumer<String> writer) {
        this(reader, writer, new String[1], false);
    }

    GitProjects(Supplier<String> reader, Consumer<String> writer,
                Supplier<String> nickReader, Consumer<String> nickWriter) {
        this.reader = reader;
        this.writer = writer;
        this.nickReader = nickReader;
        this.nickWriter = nickWriter;
        load();
    }

    /** 只給兩參數建構子用：暱稱存在記憶體。 */
    private GitProjects(Supplier<String> reader, Consumer<String> writer, String[] box, boolean unused) {
        this(reader, writer, () -> box[0] == null ? "" : box[0], v -> box[0] = v);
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
        nicknames.clear();
        String nraw = nickReader.get();
        if (nraw != null) {
            for (String line : nraw.split(SEP)) {
                int tab = line.indexOf('\t');
                if (tab <= 0) {
                    continue;
                }
                String nick = unescape(line.substring(tab + 1)).trim();
                if (!nick.isEmpty()) {
                    try {
                        nicknames.put(Paths.get(line.substring(0, tab)), nick);
                    } catch (RuntimeException ignored) {
                        // 壞掉的一行略過
                    }
                }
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
            nicknames.remove(dir);
            save();
            saveNicknames();
        }
    }

    /** 自訂暱稱；沒設定回 null。 */
    public String nickname(Path dir) {
        return dir == null ? null : nicknames.get(dir);
    }

    /** 清單上顯示的名稱：有暱稱用暱稱，否則用資料夾名稱。 */
    public String displayName(Path dir) {
        String n = nickname(dir);
        if (n != null && !n.isBlank()) {
            return n;
        }
        return dir == null || dir.getFileName() == null ? String.valueOf(dir) : dir.getFileName().toString();
    }

    /** 設定暱稱；null 或空白＝清除，回到資料夾名稱。 */
    public void setNickname(Path dir, String nickname) {
        if (dir == null || !items.contains(dir)) {
            return;
        }
        String n = nickname == null ? "" : nickname.replace('\n', ' ').replace('\r', ' ').trim();
        if (n.isEmpty()) {
            nicknames.remove(dir);
        } else {
            nicknames.put(dir, n);
        }
        saveNicknames();
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n");
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                sb.append(n == 't' ? '\t' : n == 'n' ? '\n' : n);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private void saveNicknames() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Path, String> e : nicknames.entrySet()) {
            if (!items.contains(e.getKey())) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(SEP);
            }
            sb.append(e.getKey()).append(NICK_SEP).append(escape(e.getValue()));
        }
        String v = sb.toString();
        while (v.length() > Preferences.MAX_VALUE_LENGTH) {
            int cut = v.lastIndexOf(SEP);
            if (cut < 0) {
                v = "";
                break;
            }
            v = v.substring(0, cut);
        }
        nickWriter.accept(v);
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
