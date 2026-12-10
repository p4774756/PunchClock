package com.example.plugin.doom;

import org.junit.Test;

import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

/** #1644 引擎每局用獨立類別載入器；預設參數靜音、320×200。 */
public class EngineSessionTest {

    @Test
    public void mutedArgumentsByDefault() {
        List<String> muted = Arrays.asList(EngineSession.arguments(Paths.get("x.wad"), false));
        assertTrue(muted.contains("-nosound"));
        assertTrue(muted.contains("-nomusic"));
        assertEquals("1", muted.get(muted.indexOf("-multiply") + 1));
        List<String> loud = Arrays.asList(EngineSession.arguments(Paths.get("x.wad"), true));
        assertFalse(loud.contains("-nosound"));
    }

    @Test
    public void engineClassesLoadInAFreshLoaderEachTime() throws Exception {
        ClassLoader a = EngineSession.newEngineLoader();
        ClassLoader b = EngineSession.newEngineLoader();
        try {
            Class<?> ha = Class.forName(EngineSession.HOST_CLASS, false, a);
            Class<?> hb = Class.forName(EngineSession.HOST_CLASS, false, b);
            assertNotSame("每局都是乾淨的靜態狀態", ha, hb);
            assertEquals(a, ha.getClassLoader());
            // 外掛自己的類別仍交給外掛載入器
            assertEquals(EngineSession.class, Class.forName(EngineSession.class.getName(), false, a));
            assertTrue(EngineSession.isEnginePackage("doom.DoomMain"));
            assertFalse(EngineSession.isEnginePackage("com.example.plugin.doom.DoomPanel"));
            assertFalse(EngineSession.isEnginePackage("java.lang.String"));
        } finally {
            ((java.net.URLClassLoader) a).close();
            ((java.net.URLClassLoader) b).close();
        }
    }

    @Test
    public void enginePackageListCoversEveryEngineFolder() throws Exception {
        java.net.URL src = EngineSession.class.getProtectionDomain().getCodeSource().getLocation();
        java.nio.file.Path root = java.nio.file.Paths.get(src.toURI());
        assumeDir(root);
        java.util.Set<String> found = new java.util.TreeSet<>();
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.list(root)) {
            s.filter(java.nio.file.Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> !n.equals("com") && !n.equals("META-INF"))
                    .forEach(found::add);
        }
        assertEquals(new java.util.TreeSet<>(EngineSession.ENGINE_PACKAGES), found);
    }

    private static void assumeDir(java.nio.file.Path root) {
        org.junit.Assume.assumeTrue("只在 classes 資料夾檢查", java.nio.file.Files.isDirectory(root));
    }
}
