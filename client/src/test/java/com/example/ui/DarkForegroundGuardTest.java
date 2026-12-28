package com.example.ui;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

/**
 * 防呆：CandyTheme.PINK、CandyTheme.LAVENDER、NightTheme.PINK 在 BBS 深黑主題是深藍 #0038A8
 * （UiTheme.BBS_BLUE 本身也是），原本是給選取列、標題列當底色配白字用的；拿來當 setForeground 的文字色，
 * 在深底上只有約 2:1。這裡掃描主程式與各外掛的原始碼，只要 setForeground(...) 的參數用到這些顏色就失敗。
 * 白字 PINK_INK 是深藍底上的文字色，允許使用。註解與字串內容不算。
 */
public class DarkForegroundGuardTest {

    private static final Pattern CALL = Pattern.compile("\\bsetForeground\\s*\\(");
    private static final Pattern FORBIDDEN = Pattern.compile(
            "\\b(?:CandyTheme|NightTheme)\\s*\\.\\s*(?:PINK|LAVENDER)\\b(?!\\w)"
                    + "|\\bUiTheme\\s*\\.\\s*BBS_BLUE\\b"
                    + "|(?<![\\w.])(?:PINK|LAVENDER|BBS_BLUE)\\b");

    @Test
    public void noDarkBlueBackgroundColorUsedAsForeground() throws IOException {
        Path root = repoRoot();
        List<Path> files = new ArrayList<>();
        collect(root.resolve("client/src/main/java"), files);
        Path plugins = root.resolve("plugins");
        if (Files.isDirectory(plugins)) {
            try (Stream<Path> mods = Files.list(plugins)) {
                for (Path mod : (Iterable<Path>) mods.sorted()::iterator) {
                    collect(mod.resolve("src/main/java"), files);
                }
            }
        }
        assertTrue("找不到原始碼：" + root, files.size() > 50);
        List<String> bad = new ArrayList<>();
        for (Path f : files) {
            String src = stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8));
            bad.addAll(violations(src, root.relativize(f).toString()));
        }
        assertTrue("setForeground 不可使用深藍底色（深黑主題下看不清），請改用 UiTheme.accentInfo() 之類的高對比文字色：\n"
                + String.join("\n", bad), bad.isEmpty());
    }

    @Test
    public void detectorCatchesDarkBlueAndAllowsWhiteInk() {
        assertTrue(violations("a.setForeground(CandyTheme.PINK);", "x").size() == 1);
        assertTrue(violations("a.setForeground(CandyTheme.LAVENDER);", "x").size() == 1);
        assertTrue(violations("a.setForeground(NightTheme.PINK);", "x").size() == 1);
        assertTrue(violations("a.setForeground(UiTheme.BBS_BLUE);", "x").size() == 1);
        assertTrue(violations("a.setForeground(\n    on ? CandyTheme.PINK\n        : CandyTheme.INK);", "x").size() == 1);
        assertTrue(violations("a.setForeground(CandyTheme.PINK_INK);", "x").isEmpty());
        assertTrue(violations("a.setForeground(NightTheme.PINK_INK);", "x").isEmpty());
        assertTrue(violations("a.setForeground(selected ? CandyTheme.PINK_INK : CandyTheme.INK);", "x").isEmpty());
        String commented = stripCommentsAndStrings(
                "// a.setForeground(CandyTheme.PINK);\n/* setForeground(UiTheme.BBS_BLUE) */\n"
                        + "String s = \"setForeground(CandyTheme.LAVENDER)\";\nb.setForeground(CandyTheme.INK);");
        assertTrue(violations(commented, "x").isEmpty());
    }

    static List<String> violations(String src, String name) {
        List<String> out = new ArrayList<>();
        Matcher m = CALL.matcher(src);
        while (m.find()) {
            int i = m.end();
            int depth = 1;
            int j = i;
            while (j < src.length() && depth > 0) {
                char c = src.charAt(j);
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                }
                j++;
            }
            String arg = src.substring(i, Math.max(i, j - 1));
            if (FORBIDDEN.matcher(arg).find()) {
                int line = 1;
                for (int k = 0; k < m.start(); k++) {
                    if (src.charAt(k) == '\n') {
                        line++;
                    }
                }
                out.add(name + ":" + line + " setForeground(" + arg.replaceAll("\\s+", " ").trim() + ")");
            }
        }
        return out;
    }

    /** 把註解與字串／字元常值換成空白，保留換行以便計算行號。 */
    static String stripCommentsAndStrings(String s) {
        StringBuilder b = new StringBuilder(s.length());
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            char d = i + 1 < n ? s.charAt(i + 1) : '\0';
            if (c == '/' && d == '/') {
                while (i < n && s.charAt(i) != '\n') {
                    b.append(' ');
                    i++;
                }
            } else if (c == '/' && d == '*') {
                b.append("  ");
                i += 2;
                while (i < n && !(s.charAt(i) == '*' && i + 1 < n && s.charAt(i + 1) == '/')) {
                    b.append(s.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i < n) {
                    b.append("  ");
                    i += 2;
                }
            } else if (c == '"' && d == '"' && i + 2 < n && s.charAt(i + 2) == '"') {
                b.append("   ");
                i += 3;
                while (i < n && !(s.charAt(i) == '"' && i + 2 < n && s.charAt(i + 1) == '"' && s.charAt(i + 2) == '"')) {
                    b.append(s.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                b.append("   ");
                i = Math.min(n, i + 3);
            } else if (c == '"' || c == '\'') {
                char q = c;
                b.append(' ');
                i++;
                while (i < n && s.charAt(i) != q) {
                    if (s.charAt(i) == '\\' && i + 1 < n) {
                        b.append(' ');
                        i++;
                    }
                    b.append(s.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i < n) {
                    b.append(' ');
                    i++;
                }
            } else {
                b.append(c);
                i++;
            }
        }
        return b.toString();
    }

    private static void collect(Path dir, List<Path> files) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            s.filter(p -> p.toString().endsWith(".java")).sorted().forEach(files::add);
        }
    }

    private static Path repoRoot() {
        Path p = Path.of("").toAbsolutePath();
        while (p != null) {
            if (Files.isDirectory(p.resolve("client/src/main/java")) && Files.isDirectory(p.resolve("plugins"))) {
                return p;
            }
            p = p.getParent();
        }
        throw new IllegalStateException("找不到專案根目錄");
    }
}
