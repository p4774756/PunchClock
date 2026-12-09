package com.example;

import com.example.plugin.ExternalPluginLoader;
import com.example.plugin.PluginContext;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginTabs;
import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1619 外掛全部拿掉，主程式本身（連線、主視窗、設定、更新）照常運作。
 * 第一個測試不需要畫面；第二個開真的 App，CI 在 plugin compat job 用 xvfb 跑。
 */
public class PluginlessCoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private String oldHome;
    private App app;

    @After
    public void tearDown() throws Exception {
        if (app != null) {
            App a = app;
            SwingUtilities.invokeAndWait(a::dispose);
        }
        if (oldHome != null) {
            System.setProperty("user.home", oldHome);
        }
    }

    @Test
    public void emptyPluginFolderLoadsNothingAndManagerStillStartsAndStops() throws Exception {
        Path dir = tmp.newFolder("plugins").toPath();
        List<String> logs = new CopyOnWriteArrayList<>();
        PluginManager manager = new PluginManager(logs::add);
        ExternalPluginLoader.Result result = new ExternalPluginLoader(dir, "dev", getClass().getClassLoader(), logs::add)
                .loadAll(manager);
        assertTrue(result.loaded().isEmpty());
        assertTrue(result.skipped().isEmpty());
        PluginContext ctx = new PluginContext() {
            @Override
            public Window owner() {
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
        };
        assertTrue(manager.createTabs(ctx).isEmpty());
        manager.startAll(ctx);
        manager.stopAll();
        assertEquals(List.of(), logs.stream().filter(l -> l.contains("錯誤") || l.contains("失敗"))
                .collect(Collectors.toList()));
    }

    @Test
    public void appStartsWithoutAnyPluginAndKeepsConnectionSettingsAndUpdater() throws Exception {
        Assume.assumeFalse("需要視窗環境（CI 用 xvfb）", GraphicsEnvironment.isHeadless());
        Path home = tmp.newFolder("home").toPath();
        oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Path pluginsDir = home.resolve(".punchclock").resolve("plugins");
        Files.createDirectories(pluginsDir);

        List<Throwable> edtErrors = new ArrayList<>();
        Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> edtErrors.add(e));
        try {
            SwingUtilities.invokeAndWait(() -> {
                app = new App();
                app.setSize(1000, 720);
                app.setVisible(true);
            });
            Thread.sleep(1500);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue("主視窗要顯示", app.isShowing());
                assertTrue("沒有任何外掛：" + app.pluginManagerForTests().plugins(),
                        app.pluginManagerForTests().plugins().isEmpty());
                List<String> tabIds = app.pluginTabsForTests().entries().stream().map(PluginTabs.Entry::id)
                        .collect(Collectors.toList());
                assertTrue("設定分頁還在：" + tabIds, tabIds.contains(PluginTabs.SETTINGS_ID));
                assertTrue("日誌分頁還在：" + tabIds, tabIds.contains(PluginTabs.LOG_ID));
                // 連線、更新都在主程式：設定裡的「啟用連線」、伺服器網址、檢查更新都要在。
                assertNotNull("啟用連線勾選框", app.serverRefs.enableServerCheckBox);
                assertNotNull("伺服器網址", app.serverRefs.serverUrlCombo);
                assertNotNull("檢查更新按鈕", app.serverRefs.checkUpdateButton);
                assertNotNull("外掛設定頁", app.serverRefs.pluginSettingsPanel);
                assertNotNull("更新流程", app.clientUpdateUi);
                for (PluginTabs.Entry e : app.pluginTabsForTests().entries()) {
                    assertNotNull(e.id() + " 分頁內容", e.panel());
                }
            });
            assertTrue("外掛資料夾仍是空的", Files.list(pluginsDir).noneMatch(p -> p.toString().endsWith(".jar")));
            assertEquals("畫面執行緒不該丟例外", List.of(), edtErrors);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(old);
        }
    }
}
