package com.example.plugin.compat;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1619 外掛用了主程式沒有的 API 要被抓到。用假的主程式類別編一個外掛，只把外掛的 class 打包，
 * 再對真正的主程式檢查。
 */
public class PluginApiReferencesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void write(Path root, String rel, String src) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.write(p, src.getBytes(StandardCharsets.UTF_8));
    }

    private Path buildPluginJar() throws Exception {
        Path src = tmp.newFolder("src").toPath();
        Path out = tmp.newFolder("out").toPath();
        // 假的主程式 API：有些真的存在（dataDir、log），有些主程式沒有（teleport、fromTheFuture、HoloDeck）。
        write(src, "com/example/plugin/PluginContext.java",
                "package com.example.plugin;\n"
                        + "public interface PluginContext {\n"
                        + "  java.nio.file.Path dataDir();\n"
                        + "  void log(String message);\n"
                        + "  void teleport(int where);\n"
                        + "}\n");
        write(src, "com/example/plugin/PluginManager.java",
                "package com.example.plugin;\n"
                        + "public final class PluginManager {\n"
                        + "  public static final int HOST_API_VERSION = 5;\n"
                        + "  public static String fromTheFuture() { return null; }\n"
                        + "}\n");
        write(src, "com/example/plugin/HoloDeck.java",
                "package com.example.plugin;\npublic final class HoloDeck { public HoloDeck() {} }\n");
        write(src, "fixture/FuturePlugin.java",
                "package fixture;\n"
                        + "import com.example.plugin.*;\n"
                        + "public final class FuturePlugin {\n"
                        + "  public static Object run(PluginContext c) {\n"
                        + "    c.log(\"hi\");\n"
                        + "    java.nio.file.Path d = c.dataDir();\n"
                        + "    c.teleport(1);\n"
                        + "    int v = PluginManager.HOST_API_VERSION + d.getNameCount();\n"
                        + "    return PluginManager.fromTheFuture() + new HoloDeck() + v + new Helper();\n"
                        + "  }\n"
                        + "  static final class Helper { }\n"
                        + "}\n");
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull("需要 JDK（javac）", javac);
        List<String> files;
        try (Stream<Path> s = Files.walk(src)) {
            files = s.filter(p -> p.toString().endsWith(".java")).map(Path::toString).collect(Collectors.toList());
        }
        String[] args = Stream.concat(Stream.of("-d", out.toString(), "-classpath", out.toString(), "-nowarn"),
                files.stream()).toArray(String[]::new);
        assertEquals("fixture 編譯失敗", 0, javac.run(null, null, null, args));

        Path jar = tmp.getRoot().toPath().resolve("syshelper-plugin-future.jar");
        try (JarOutputStream zip = new JarOutputStream(Files.newOutputStream(jar));
             Stream<Path> s = Files.walk(out.resolve("fixture"))) {
            for (Path p : (Iterable<Path>) s.filter(Files::isRegularFile)::iterator) {
                zip.putNextEntry(new JarEntry(out.relativize(p).toString().replace('\\', '/')));
                zip.write(Files.readAllBytes(p));
                zip.closeEntry();
            }
        }
        return jar;
    }

    @Test
    public void pluginCallingMissingCoreApiIsCaught() throws Exception {
        Path jar = buildPluginJar();
        List<String> missing = PluginApiReferences.missing(jar, getClass().getClassLoader());
        assertEquals(Arrays.asList(
                "缺方法 com.example.plugin.PluginContext.teleport(I)V",
                "缺方法 com.example.plugin.PluginManager.fromTheFuture()Ljava/lang/String;",
                "缺類別 com.example.plugin.HoloDeck"), missing);
    }

    @Test
    public void existingApiAndOwnClassesAreNotReported() throws Exception {
        Path jar = buildPluginJar();
        String all = String.join("\n", PluginApiReferences.missing(jar, getClass().getClassLoader()));
        assertTrue(all, !all.contains("dataDir") && !all.contains(".log(") && !all.contains("HOST_API_VERSION"));
        assertTrue(all, !all.contains("Helper") && !all.contains("fixture."));
    }

    @Test
    public void descriptorsMatchTheClassFileFormat() {
        assertEquals("([Ljava/lang/String;I)Ljava/util/List;",
                PluginApiReferences.methodDescriptor(new Class<?>[]{String[].class, int.class}, List.class));
        assertEquals("[[J", PluginApiReferences.descriptor(long[][].class));
        assertEquals("V", PluginApiReferences.descriptor(void.class));
        assertTrue(PluginApiReferences.coreApi("com/example/plugin/PluginContext"));
        assertTrue(!PluginApiReferences.coreApi("org/apache/pdfbox/pdmodel/PDDocument"));
    }
}
