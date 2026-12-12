package com.example.plugin.compat;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1749 外掛與核心的邊界：外掛原始碼只能引用 plugin-api、自己模組的類別，
 * 或白名單（src/test/resources/plugin-core-references.txt）列出的主程式內部類別。
 *
 * <p>新增白名單以外的引用會失敗：請優先改用 plugin-api；真的需要再把「模組 類別」加進白名單。
 * 已經不再引用的白名單項目也會失敗，提醒把白名單一起縮小。
 */
public class PluginCoreReferencesTest {

    private static final Pattern REF = Pattern.compile("\\bcom\\.example\\.(?:[a-z0-9_]+\\.)*[A-Z][A-Za-z0-9_]*");

    private static Path root() {
        Path p = Paths.get("").toAbsolutePath();
        while (p != null && !Files.isDirectory(p.resolve("plugin-api"))) {
            p = p.getParent();
        }
        assertTrue("找不到專案根目錄", p != null);
        return p;
    }

    private static Set<String> classesIn(Path srcMain) throws IOException {
        Set<String> out = new TreeSet<>();
        if (!Files.isDirectory(srcMain)) {
            return out;
        }
        try (Stream<Path> s = Files.walk(srcMain)) {
            for (Path f : s.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                String rel = srcMain.relativize(f).toString().replace('\\', '/');
                out.add(rel.substring(0, rel.length() - ".java".length()).replace('/', '.'));
            }
        }
        return out;
    }

    static Set<String> actualReferences(Path root) throws IOException {
        Set<String> api = classesIn(root.resolve("plugin-api/src/main/java"));
        Set<String> refs = new TreeSet<>();
        List<Path> modules;
        try (Stream<Path> s = Files.list(root.resolve("plugins"))) {
            modules = s.filter(m -> Files.isDirectory(m.resolve("src/main/java"))).sorted().collect(Collectors.toList());
        }
        for (Path module : modules) {
            Path src = module.resolve("src/main/java");
            Set<String> own = classesIn(src);
            try (Stream<Path> s = Files.walk(src)) {
                for (Path f : s.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList())) {
                    Matcher m = REF.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                    while (m.find()) {
                        String cls = m.group();
                        if (!api.contains(cls) && !own.contains(cls)) {
                            refs.add(module.getFileName() + " " + cls);
                        }
                    }
                }
            }
        }
        return refs;
    }

    static Set<String> allowList() throws IOException {
        Set<String> out = new TreeSet<>();
        for (String line : new String(PluginCoreReferencesTest.class.getResourceAsStream("/plugin-core-references.txt")
                .readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("#")) {
                out.add(t.replaceAll("\\s+", " "));
            }
        }
        return out;
    }

    @Test
    public void pluginsOnlyReferenceAllowListedCoreClasses() throws IOException {
        Set<String> actual = actualReferences(root());
        Set<String> allowed = allowList();
        List<String> added = new ArrayList<>();
        for (String r : actual) {
            if (!allowed.contains(r)) {
                added.add(r);
            }
        }
        assertEquals("外掛新增了白名單以外的主程式內部類別引用（請改用 plugin-api，或確認後加進 plugin-core-references.txt）",
                List.of(), added);
        List<String> stale = new ArrayList<>();
        for (String a : allowed) {
            if (!actual.contains(a)) {
                stale.add(a);
            }
        }
        assertEquals("白名單有已經不再引用的項目，請從 plugin-core-references.txt 移除", List.of(), stale);
    }

    @Test
    public void allowListOnlyShrinks() throws IOException {
        // 白名單上限：只能往下調，避免外掛與核心的耦合再擴大。
        assertTrue("白名單項目超過上限 " + MAX_ENTRIES + "：" + allowList().size(), allowList().size() <= MAX_ENTRIES);
    }

    // #1759 新增獨立遊戲外掛「紅色警戒」（openra）：只多了每個外掛都有的 CandyButton、UiFonts 兩項。
    // #1781 新增獨立遊戲外掛「破碎的像素地牢」（shatteredpd）：同樣只多了 CandyButton、UiFonts 兩項。
    // #1792 新增獨立工具外掛「計算機」（calculator）：同樣只多了 CandyButton、UiFonts 兩項。
    static final int MAX_ENTRIES = 115;
}
