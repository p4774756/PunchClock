package com.example.plugin;

import com.example.ClientUpdatePolicy;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JComponent;
import javax.swing.JLabel;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** 免重啟熱更新與 Windows 避開鎖檔（帶版號 jar、去重、清理、ClassLoader 關閉與卸載）單元測試。 */
public class PluginHotReloadTest {

    private static final String BASE = "https://github.com/p4774756/PunchClock/releases/download/v4.4.64/";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void versionedJarNamingAndCollisionAvoidance() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        PluginFolder folder = new PluginFolder(dir, s -> { });

        assertEquals("syshelper-plugin-git-tools-1.13.1.jar",
                PluginFolder.versionedJarFileName("git-tools", "1.13.1"));
        assertEquals("syshelper-plugin-timer-2.0.0.jar",
                PluginFolder.versionedJarFileName("schedule", "v2.0.0"));

        Path first = folder.nextJarPathFor("tool", "1.1.0", "abcdef0123456789");
        assertEquals("syshelper-plugin-tool-1.1.0.jar", first.getFileName().toString());
        Files.write(first, new byte[]{1});

        Path second = folder.nextJarPathFor("tool", "1.1.0", "abcdef0123456789");
        assertEquals("syshelper-plugin-tool-1.1.0-abcdef01.jar", second.getFileName().toString());
        Files.write(second, new byte[]{2});

        Path third = folder.nextJarPathFor("tool", "1.1.0", "abcdef0123456789");
        assertEquals("syshelper-plugin-tool-1.1.0-abcdef01-2.jar", third.getFileName().toString());
    }

    @Test
    public void hotReloadUnloadsOldClosesClassLoaderAndStartsNew() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        PluginFolder folder = new PluginFolder(dir, s -> { });
        Path v1 = folder.jarFor("tool");
        PluginJars.write(v1, "tool", "小工具", "1.0.0", "4.0.0", PluginApi.VERSION);
        Path v2 = folder.nextJarPathFor("tool", "1.1.0", "11112222");
        PluginJars.write(v2, "tool", "小工具", "1.1.0", "4.0.0", PluginApi.VERSION);

        List<String> logs = new ArrayList<>();
        PluginManager manager = new PluginManager(logs::add);
        ExternalPluginLoader loader = new ExternalPluginLoader(dir, "4.4.64", PluginApi.VERSION,
                PluginJars.hidingParent(), logs::add, false);

        // 先載入 v1（loadAll 應能去重，這裡只先讓 v1 存在）
        Path v2Temp = tmp.newFile("tool-v2.jar").toPath();
        Files.move(v2, v2Temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        ExternalPluginLoader.Result initial = loader.loadAll(manager);
        assertEquals(1, initial.loaded().size());
        SysHelperPlugin oldPlugin = manager.find("tool");
        URLClassLoader oldLoader = manager.classLoaderOf("tool");
        assertNotNull(oldLoader);
        assertEquals(v1, manager.loadedJarOf("tool"));

        PluginContext ctx = new NoopContext();
        JComponent oldPanel = manager.createTabs(ctx).get(0).panel();
        manager.startAll(ctx);
        assertTrue(manager.isStarted("tool"));
        manager.setEnabled("tool", false);

        // 放進帶版號的新版 v2 並預先準備
        Files.move(v2Temp, v2);
        ExternalPluginLoader.PrepareResult prep = loader.prepareJar(v2, null);
        assertTrue(prep.success());
        // prepare 期間舊版完全不受影響
        assertSame(oldPlugin, manager.find("tool"));
        assertTrue(manager.isStarted("tool"));

        // 卸載舊版並註冊新版
        assertTrue(manager.unload("tool"));
        assertNull(manager.find("tool"));
        assertNull(manager.classLoaderOf("tool"));
        assertNull(manager.loadedJarOf("tool"));
        assertFalse(manager.isStarted("tool"));
        assertFalse("卸載重載不可覆寫使用者的停用偏好", manager.isEnabled("tool"));
        assertNull("舊 ClassLoader 應已關閉，無法再開啟資源", oldLoader.getResourceAsStream(PluginApi.MANIFEST_PATH));

        ExternalPluginLoader.SingleLoadResult reg = loader.registerPrepared(prep.prepared(), manager);
        assertTrue(reg.success());
        SysHelperPlugin newPlugin = manager.find("tool");
        assertNotSame(oldPlugin, newPlugin);
        assertNotSame(oldLoader, manager.classLoaderOf("tool"));
        assertEquals(v2, manager.loadedJarOf("tool"));

        JComponent newPanel = manager.createTabs(ctx).get(0).panel();
        assertNotSame("熱更新後必須重建分頁面板", oldPanel, newPanel);
        manager.startIfNeeded(ctx, "tool");
        assertTrue(manager.isStarted("tool"));
    }

    @Test
    public void unloadStopsPluginClosesScopedContextAndClearsPanel() throws Exception {
        Path root = tmp.newFolder("data").toPath();
        List<String> logs = new ArrayList<>();
        PluginManager manager = new PluginManager(logs::add);
        PluginBackground bg = new PluginBackground("test-bg", 1, logs::add);
        PluginTheme lightTheme = new PluginTheme(java.awt.Color.WHITE, java.awt.Color.BLACK,
                java.awt.Color.WHITE, java.awt.Color.BLUE, java.awt.Color.WHITE, java.awt.Color.DARK_GRAY);
        PluginTheme darkTheme = new PluginTheme(java.awt.Color.BLACK, java.awt.Color.WHITE,
                java.awt.Color.DARK_GRAY, java.awt.Color.BLUE, java.awt.Color.WHITE, java.awt.Color.LIGHT_GRAY);
        PluginThemeHub themes = new PluginThemeHub(lightTheme, logs::add);
        PluginHostServices services = new PluginHostServices(root, bg, themes, logs::add);
        manager.setHostServices(services);
        try {
            AtomicInteger stops = new AtomicInteger();
            AtomicInteger panelBuilds = new AtomicInteger();
            java.util.concurrent.atomic.AtomicReference<BackgroundTask> taskRef =
                    new java.util.concurrent.atomic.AtomicReference<>();
            AtomicInteger themeEvents = new AtomicInteger();
            Consumer<PluginTheme> listener = t -> themeEvents.incrementAndGet();

            SysHelperPlugin spy = new SysHelperPlugin() {
                @Override
                public String id() {
                    return "spy";
                }

                @Override
                public String displayName() {
                    return "Spy";
                }

                @Override
                public String tooltip() {
                    return "";
                }

                @Override
                public int tabOrder() {
                    return 500;
                }

                @Override
                public JComponent createPanel(PluginContext context) {
                    panelBuilds.incrementAndGet();
                    return new JLabel("build-" + panelBuilds.get());
                }

                @Override
                public void onStart(PluginContext context) {
                    context.addThemeListener(listener);
                    taskRef.set(context.runInBackground(() -> {
                        Thread.sleep(5_000);
                        return "done";
                    }, r -> { }, e -> { }));
                }

                @Override
                public void onStop() {
                    stops.incrementAndGet();
                }
            };

            PluginContext base = new NoopContext();
            assertTrue(manager.register(spy));
            manager.createTabs(base);
            manager.startAll(base);
            assertEquals(1, panelBuilds.get());
            assertTrue(manager.isStarted("spy"));

            assertTrue(manager.unload("spy"));
            assertEquals(1, stops.get());
            assertNull(manager.find("spy"));
            assertFalse(manager.isStarted("spy"));

            assertNotNull(taskRef.get());
            assertTrue("卸載時應取消背景工作", taskRef.get().isCancelled());
            // 卸載後主題事件不再送給舊監聽器
            themes.publish(darkTheme);
            assertEquals(0, themeEvents.get());
            assertFalse(manager.unload("spy"));
        } finally {
            services.shutdown();
        }
    }

    @Test
    public void prepareJarRejectsIncompatibleApiWithoutTouchingRunningPlugin() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        PluginFolder folder = new PluginFolder(dir, s -> { });
        Path v1 = folder.jarFor("tool");
        PluginJars.write(v1, "tool", "小工具", "1.0.0", "4.0.0", PluginApi.VERSION);
        Path v2 = folder.nextJarPathFor("tool", "2.0.0", "deadbeef");
        PluginJars.write(v2, "tool", "小工具", "2.0.0", "4.0.0", PluginApi.VERSION + 1);

        List<String> logs = new ArrayList<>();
        PluginManager manager = new PluginManager(logs::add);
        ExternalPluginLoader loader = new ExternalPluginLoader(dir, "4.4.64", PluginApi.VERSION,
                PluginJars.hidingParent(), logs::add, false);
        assertTrue(loader.loadJar(v1, manager, null).success());
        SysHelperPlugin oldPlugin = manager.find("tool");

        ExternalPluginLoader.PrepareResult prep = loader.prepareJar(v2, null);
        assertFalse(prep.success());
        assertTrue("原因應提到 API 版本：" + prep.skipReason(), prep.skipReason().contains("API"));
        assertSame("失敗時舊版必須原封不動", oldPlugin, manager.find("tool"));
    }

    @Test
    public void installedByIdAndLoadAllPickHighestSemverNotAlphabetical() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        Path v100 = dir.resolve("syshelper-plugin-tool.jar");
        Path v120 = dir.resolve("syshelper-plugin-tool-1.2.0.jar");
        Path v1100 = dir.resolve("syshelper-plugin-tool-1.10.0.jar");
        PluginJars.write(v100, "tool", "小工具", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(v120, "tool", "小工具", "1.2.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(v1100, "tool", "小工具", "1.10.0", "4.0.0", PluginApi.VERSION);

        PluginFolder folder = new PluginFolder(dir, s -> { });
        assertEquals(v1100, folder.installedById().get("tool"));
        assertEquals(v1100, PluginCatalog.jarsOnDisk(dir).get("tool"));

        PluginManager manager = new PluginManager(s -> { });
        ExternalPluginLoader loader = new ExternalPluginLoader(dir, "4.4.64", PluginApi.VERSION,
                PluginJars.hidingParent(), s -> { }, false);
        ExternalPluginLoader.Result result = loader.loadAll(manager);
        assertEquals(1, result.loaded().size());
        assertEquals("1.10.0", result.loaded().get(0).descriptor().version());
        assertEquals(v1100, manager.loadedJarOf("tool"));
        assertEquals(2, result.skipped().size());
    }

    @Test
    public void cleanupSupersededJarsDeletesOldVersionsAndKeepsNewest() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        Path v100 = dir.resolve("syshelper-plugin-tool.jar");
        Path v110 = dir.resolve("syshelper-plugin-tool-1.1.0.jar");
        Path v120 = dir.resolve("syshelper-plugin-tool-1.2.0.jar");
        PluginJars.write(v100, "tool", "小工具", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(v110, "tool", "小工具", "1.1.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(v120, "tool", "小工具", "1.2.0", "4.0.0", PluginApi.VERSION);

        PluginFolder folder = new PluginFolder(dir, s -> { });
        assertEquals(2, folder.cleanupSupersededJars());
        assertFalse(Files.exists(v100));
        assertFalse(Files.exists(v110));
        assertTrue(Files.exists(v120));
    }

    @Test
    public void applyStagedBeatsOldVersionedJarEvenWithSameVersion() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        Path versioned = dir.resolve("syshelper-plugin-tool-1.1.0.jar");
        Path staged = dir.resolve("syshelper-plugin-tool.jar.new");
        PluginJars.write(versioned, "tool", "小工具", "1.1.0", "4.0.0", PluginApi.VERSION);
        Files.setLastModifiedTime(versioned, FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));
        PluginJars.write(staged, "tool", "小工具", "1.1.0", "4.0.0", PluginApi.VERSION);

        PluginFolder folder = new PluginFolder(dir, s -> { });
        assertEquals(1, folder.applyStaged());
        assertTrue(Files.exists(dir.resolve("syshelper-plugin-tool.jar")));
        assertFalse("同版號的舊版 jar 也必須清掉", Files.exists(versioned));
    }

    @Test
    public void applyRemovalsDeletesAllVersionedJarsForPlugin() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        Path v100 = dir.resolve("syshelper-plugin-tool.jar");
        Path v110 = dir.resolve("syshelper-plugin-tool-1.1.0.jar");
        Path staged = dir.resolve("syshelper-plugin-tool.jar.new");
        PluginJars.write(v100, "tool", "小工具", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(v110, "tool", "小工具", "1.1.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(staged, "tool", "小工具", "1.2.0", "4.0.0", PluginApi.VERSION);

        PluginFolder folder = new PluginFolder(dir, s -> { });
        assertTrue(folder.scheduleRemoval("tool", true));
        assertEquals(2, folder.applyRemovals());
        assertFalse(Files.exists(v100));
        assertFalse(Files.exists(v110));
        assertFalse(Files.exists(staged));
    }

    @Test
    public void downloadForHotReloadWritesVersionedJarWithoutOverwritingActiveJar() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        PluginFolder folder = new PluginFolder(dir, s -> { });
        Path v1 = folder.jarFor("tool");
        PluginJars.write(v1, "tool", "小工具", "1.0.0", "4.0.0", PluginApi.VERSION);
        byte[] v1Bytes = Files.readAllBytes(v1);

        Path v2Src = tmp.newFile("tool-v2-src.jar").toPath();
        PluginJars.write(v2Src, "tool", "小工具", "1.1.0", "4.0.0", PluginApi.VERSION);
        byte[] v2Bytes = Files.readAllBytes(v2Src);
        String sha = ClientUpdatePolicy.sha256(v2Src);

        String json = "{\"schemaVersion\":1,\"core\":{\"version\":\"4.4.64\"},\"plugins\":["
                + "{\"id\":\"tool\",\"name\":\"小工具\",\"version\":\"1.1.0\",\"minCoreVersion\":\"4.0.0\","
                + "\"apiVersion\":" + PluginApi.VERSION + ",\"url\":\"" + BASE + "syshelper-plugin-tool.jar\","
                + "\"sha256\":\"" + sha + "\",\"size\":" + v2Bytes.length + "}]}";
        PluginsManifest.Entry entry = PluginsManifest.parse(json).plugins().get(0);

        PluginUpdater updater = new PluginUpdater(folder, uri -> new ByteArrayInputStream(v2Bytes), s -> { });
        Path downloaded = updater.downloadForHotReload(entry);

        assertEquals("syshelper-plugin-tool-1.1.0.jar", downloaded.getFileName().toString());
        assertArrayEquals("舊 jar 不可被覆蓋", v1Bytes, Files.readAllBytes(v1));
        assertArrayEquals(v2Bytes, Files.readAllBytes(downloaded));
    }

    @Test
    public void updaterInstalledDetectsCanonicalStagedEvenWhenActiveJarIsVersioned() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        PluginFolder folder = new PluginFolder(dir, s -> { });
        Path v110 = dir.resolve("syshelper-plugin-tool-1.1.0.jar");
        PluginJars.write(v110, "tool", "小工具", "1.1.0", "4.0.0", PluginApi.VERSION);
        Path staged = dir.resolve("syshelper-plugin-tool.jar.new");
        PluginJars.write(staged, "tool", "小工具", "1.2.0", "4.0.0", PluginApi.VERSION);
        String stagedSha = ClientUpdatePolicy.sha256(staged);

        String json = "{\"schemaVersion\":1,\"core\":{\"version\":\"4.4.64\"},\"plugins\":["
                + "{\"id\":\"tool\",\"name\":\"小工具\",\"version\":\"1.2.0\",\"minCoreVersion\":\"4.0.0\","
                + "\"apiVersion\":" + PluginApi.VERSION + ",\"url\":\"" + BASE + "syshelper-plugin-tool.jar\","
                + "\"sha256\":\"" + stagedSha + "\",\"size\":" + Files.size(staged) + "}]}";
        PluginsManifest manifest = PluginsManifest.parse(json);

        PluginUpdater updater = new PluginUpdater(folder, uri -> {
            throw new IOException("不應觸發下載");
        }, s -> { });
        Map<String, PluginUpdater.Installed> installed = updater.installed();
        assertEquals("1.2.0", installed.get("tool").version);
        assertTrue(updater.availableUpdates(manifest, "4.4.64").isEmpty());
    }

    private static final class NoopContext implements PluginContext {
        @Override
        public java.awt.Window owner() {
            return null;
        }

        @Override
        public void log(String message) {
        }

        @Override
        public void showTab(String tabId) {
        }

        @Override
        public void showCloudSettings() {
        }

        @Override
        public String cloudServerUrl() {
            return "";
        }
    }
}
