package com.example;

import com.example.plugin.PluginFolder;
import com.example.plugin.PluginFolderState;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginsManifest;
import com.example.service.ConfigPersistenceService;
import com.example.service.PluginUpdateSync;
import com.example.service.TestPluginSync;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * #1430 端到端（離線）：v4.4.24 使用者移除全部官方外掛後，在「設定 → 外掛」逐列下載安裝。
 * 需要有視窗環境（xvfb-run）與 /workspace/batch3/fixtures1430（v4.4.24 的外掛 jar 與 plugins.json）；
 * headless 或沒有素材時自動略過，所以不影響 CI。
 */
public class Issue1430AppFlowTest {

    private static final Path FIXTURES = Path.of(System.getProperty("syshelper.fixtures1430",
            "/workspace/batch3/fixtures1430"));
    private static final Path SHOTS = Path.of("/workspace/batch3/shots/1430");

    private Path home;
    private String oldHome;
    private App app;
    private String manifestJson;
    private final List<String> requested = new ArrayList<>();
    private byte[] futureJar;

    @Before
    public void setUp() throws Exception {
        Assume.assumeFalse("需要視窗環境", GraphicsEnvironment.isHeadless());
        Assume.assumeTrue("沒有 v4.4.24 素材", Files.isRegularFile(FIXTURES.resolve("plugins.json")));
        home = Files.createTempDirectory("syshelper-1430-");
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        manifestJson = withFutureTool(Files.readString(FIXTURES.resolve("plugins.json")));
        PluginsManifest manifest = PluginsManifest.parse(manifestJson);
        // 狀態：使用者把官方外掛全部移除過，停用清單也留著（模擬 v4.4.24 使用者的狀態）
        Path dir = home.resolve(".punchclock").resolve("plugins");
        PluginFolderState state = new PluginFolderState(dir);
        List<String> ids = new ArrayList<>();
        for (PluginsManifest.Entry e : manifest.plugins()) {
            ids.add(e.descriptor.id());
            state.markOfficialRemoved(e.descriptor.id());
        }
        ConfigPersistenceService cfg = new ConfigPersistenceService();
        ConfigPersistenceService.CloudConfig config = cfg.loadConfig(null);
        config.disabledPlugins = new ArrayList<>(ids);
        cfg.saveConfig(config, null);
    }

    @After
    public void tearDown() {
        if (oldHome != null) {
            System.setProperty("user.home", oldHome);
        }
        if (app != null) {
            SwingUtilities.invokeLater(app::dispose);
        }
    }

    /** 清單另加一個要求超新主程式的外掛：下載得了、熱載入一定失敗，用來測「立即重啟」。 */
    private String withFutureTool(String json) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream zip = new JarOutputStream(bytes)) {
            zip.putNextEntry(new JarEntry("META-INF/syshelper-plugin.properties"));
            zip.write(("id=future-tool\nname=未來工具\nversion=1.0.0\nminCoreVersion=99.0.0\napiVersion=2\n")
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        futureJar = bytes.toByteArray();
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject entry = new JsonObject();
        entry.addProperty("id", "future-tool");
        entry.addProperty("name", "未來工具");
        entry.addProperty("version", "1.0.0");
        entry.addProperty("minCoreVersion", "99.0.0");
        entry.addProperty("apiVersion", 2);
        entry.addProperty("file", "syshelper-plugin-future-tool.jar");
        entry.addProperty("url", "https://github.com/p4774756/PunchClock/releases/download/v4.4.24/syshelper-plugin-future-tool.jar");
        entry.addProperty("sha256", String.format("%064x", new java.math.BigInteger(1, MessageDigest.getInstance("SHA-256").digest(futureJar))));
        entry.addProperty("size", futureJar.length);
        JsonArray plugins = root.getAsJsonArray("plugins");
        plugins.add(entry);
        return root.toString();
    }

    private void startApp() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setSize(1000, 720);
            app.setVisible(true);
            PluginFolder folder = new PluginFolder(PluginFolder.defaultDir(), s -> { });
            PluginUpdateSync sync = TestPluginSync.create(folder, uri -> manifestJson, uri -> {
                String url = uri.toString();
                requested.add(url.substring(url.lastIndexOf('/') + 1));
                if (url.endsWith("syshelper-plugin-future-tool.jar")) {
                    return new ByteArrayInputStream(futureJar);
                }
                return Files.newInputStream(FIXTURES.resolve(url.substring(url.lastIndexOf('/') + 1)));
            }, s -> { });
            app.clientUpdateUi.usePluginSyncForTests(sync);
            try {
                app.pluginSettingsCoordinator().setManifest(PluginsManifest.parse(manifestJson), manifestJson);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            app.wirePluginSettingsPanelForManifestRefresh();
            app.showPluginSettings();
        });
        settle();
    }

    private static void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            Thread.sleep(150);
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    private static Component find(Container root, String name) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof Container) {
                Component deeper = find((Container) c, name);
                if (deeper != null) {
                    return deeper;
                }
            }
        }
        return null;
    }

    private static void collectText(Container root, List<String> out) {
        for (Component c : root.getComponents()) {
            if (c instanceof javax.swing.JLabel && c.isShowing()) {
                out.add(((javax.swing.JLabel) c).getText());
            }
            if (c instanceof AbstractButton && c.isShowing()) {
                out.add(((AbstractButton) c).getText());
            }
            if (c instanceof Container) {
                collectText((Container) c, out);
            }
        }
    }

    private AbstractButton rowButton(String id, String label) throws Exception {
        AbstractButton[] holder = new AbstractButton[1];
        SwingUtilities.invokeAndWait(() -> {
            Component cell = find(app, "pluginActions-" + id);
            if (cell instanceof Container) {
                for (Component c : ((Container) cell).getComponents()) {
                    if (c instanceof AbstractButton && label.equals(((AbstractButton) c).getText()) && c.isVisible()) {
                        holder[0] = (AbstractButton) c;
                    }
                }
            }
        });
        return holder[0];
    }

    private String rowStatus(String id) throws Exception {
        String[] holder = new String[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = app.serverRefs.pluginSettingsPanel.versionTextFor(id));
        return holder[0];
    }

    private void waitUntil(java.util.function.BooleanSupplier cond, String what) throws Exception {
        long end = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < end) {
            boolean[] ok = new boolean[1];
            SwingUtilities.invokeAndWait(() -> ok[0] = cond.getAsBoolean());
            if (ok[0]) {
                settle();
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("逾時：" + what);
    }

    private void shot(String name) throws Exception {
        Files.createDirectories(SHOTS);
        settle();
        BufferedImage img;
        try {
            img = new Robot().createScreenCapture(app.getBounds());
        } catch (Exception e) {
            img = new BufferedImage(app.getWidth(), app.getHeight(), BufferedImage.TYPE_INT_RGB);
            app.paint(img.getGraphics());
        }
        ImageIO.write(img, "png", SHOTS.resolve(name).toFile());
    }

    @Test
    public void everyRowDownloadsExactlyItsOwnPluginAndInstallsImmediately() throws Exception {
        startApp();
        shot("after-0-all-removed.png");
        PluginManager pm = app.pluginManagerForTests();
        List<String> ids = List.of("pixel-aquarium", "json-sql-formatter", "git-tools", "pdf-tagger",
                "peer-transfer", "schedule", "taiwan-id");
        for (String id : ids) {
            assertEquals(id + " 一開始是官方已移除", true, rowStatus(id).startsWith("官方 · 已移除"));
            assertNull(pm.find(id));
        }
        for (String id : ids) {
            AbstractButton download = rowButton(id, "下載安裝");
            assertNotNull(id + " 要有下載安裝", download);
            requested.clear();
            SwingUtilities.invokeAndWait(download::doClick);
            waitUntil(() -> pm.find(id) != null, id + " 熱載入");
            assertEquals(id + " 只下載自己那一顆", List.of("syshelper-plugin-" + jarSuffix(id) + ".jar"), requested);
            assertNotNull(id + " 已載入", pm.find(id));
            assertTrue(id + " 預設啟用", pm.isEnabled(id));
            assertTrue(id + " 狀態改成官方版本", rowStatus(id).startsWith("官方 v"));
            assertNull(id + " 不再有下載按鈕", rowButton(id, "下載安裝"));
            assertNotNull(id + " 出現移除按鈕", rowButton(id, "移除"));
            if (id.equals("peer-transfer")) {
                shot("after-2-two-installed.png");
            }
        }
        // 熱載入成功，不需要重啟
        boolean[] restart = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            restart[0] = app.serverRefs.pluginSettingsPanel.noteRelaunchButton().isShowing();
        });
        assertFalse("熱載入成功就不該要求重啟", restart[0]);
        assertFalse("不再顯示 頁面操作未運作", app.scheduleAutomationMissing());
        shot("after-3-all-installed.png");
    }

    private static String jarSuffix(String id) {
        return id.equals("schedule") ? "timer" : id;
    }

    @Test
    public void emptyFolderCoreLooksNormalAndShowsOneHint() throws Exception {
        startApp();
        assertTrue("沒有外掛", app.pluginManagerForTests().plugins().isEmpty());
        assertFalse("沒裝定時工作時狀態列不顯示 頁面操作未運作", app.scheduleAutomationMissing());
        shot("core-first-launch-settings-plugins.png");
        SwingUtilities.invokeAndWait(() -> app.shell.openTab(0));
        Thread.sleep(4500); // 泡泡文字是逐字出現的
        settle();
        shot("core-first-launch-home.png");
    }

    @Test
    public void hotLoadFailureShowsRestartButtonBesideStatus() throws Exception {
        startApp();
        AbstractButton download = rowButton("future-tool", "下載安裝");
        assertNotNull(download);
        SwingUtilities.invokeAndWait(download::doClick);
        waitUntil(() -> app.serverRefs.pluginSettingsPanel.catalogStatusText().contains("重新啟動"), "狀態文字");
        shot("after-4-restart-needed.png");
        boolean[] checks = new boolean[2];
        SwingUtilities.invokeAndWait(() -> {
            com.example.ui.PluginSettingsPanel panel = app.serverRefs.pluginSettingsPanel;
            checks[0] = panel.noteRelaunchButton().isShowing();
            checks[1] = panel.noteRelaunchButton().getParent() == panel.checkUpdateButton().getParent();
        });
        assertTrue("立即重啟要看得到", checks[0]);
        assertTrue("立即重啟要和檢查更新、狀態文字同一列（頁面最上方）", checks[1]);
        assertNotNull("已下載的 jar 在資料夾", app.pluginFolderForTests().installedById().get("future-tool"));
    }

    /** 提示只在「定時工作的 jar 在資料夾卻沒跑起來」時出現；沒裝（資料夾沒有）時一律不顯示。 */
    @Test
    public void automationNoteOnlyWhenScheduleJarIsPresentButNotRunning() throws Exception {
        Path dir = home.resolve(".punchclock").resolve("plugins");
        Files.createDirectories(dir);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream zip = new JarOutputStream(bytes)) {
            zip.putNextEntry(new JarEntry("META-INF/syshelper-plugin.properties"));
            zip.write("id=schedule\nname=定時工作\nversion=1.1.0\nminCoreVersion=99.0.0\napiVersion=2\n"
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        Files.write(dir.resolve("syshelper-plugin-timer.jar"), bytes.toByteArray());
        startApp();
        assertTrue("jar 在但沒載入成功 → 提示", app.scheduleAutomationMissing());
        Files.delete(dir.resolve("syshelper-plugin-timer.jar"));
        assertFalse("jar 不在 → 不提示", app.scheduleAutomationMissing());
    }
}
