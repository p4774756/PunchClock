package com.example;

import com.example.ui.PluginSettingsPanel;
import com.example.ui.PluginStateFilter;
import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1857 真的開 App：設定檔的外掛頁過濾在啟動時套用，使用者改選後存回設定檔，下次打開沿用。 */
public class Issue1857AppPersistTest {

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

    private void open(Path home) throws Exception {
        System.setProperty("user.home", home.toString());
        SwingUtilities.invokeAndWait(() -> {
            app = new App();
            app.setSize(1000, 720);
            app.setVisible(true);
        });
        Thread.sleep(1200);
    }

    @Test
    public void appliesSavedFilterOnStartAndSavesTheUsersChoice() throws Exception {
        Assume.assumeFalse("需要視窗環境（CI 用 xvfb）", GraphicsEnvironment.isHeadless());
        Path home = tmp.newFolder("home").toPath();
        oldHome = System.getProperty("user.home");
        Path cfg = home.resolve(".punchclock").resolve("config.json");
        Files.createDirectories(cfg.getParent());
        Files.writeString(cfg, "{\"pluginListFilter\":\"updates\"}");
        open(home);
        PluginSettingsPanel panel = app.serverRefs.pluginSettingsPanel;
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(PluginStateFilter.UPDATABLE, panel.stateFilter());
            assertEquals("有更新", panel.stateFilterCombo().getSelectedItem());
            panel.stateFilterCombo().setSelectedItem("未安裝");
            app.saveCloudConfig();
        });
        String json = Files.readString(cfg);
        assertTrue(json, json.contains("\"pluginListFilter\": \"not-installed\""));

        // 重開 App：沿用上次的選擇
        SwingUtilities.invokeAndWait(app::dispose);
        app = null;
        open(home);
        PluginSettingsPanel again = app.serverRefs.pluginSettingsPanel;
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(PluginStateFilter.NOT_INSTALLED, again.stateFilter());
            assertEquals("未安裝", again.stateFilterCombo().getSelectedItem());
        });
    }

    @Test
    public void defaultsToAllWhenConfigHasNoSuchField() throws Exception {
        Assume.assumeFalse("需要視窗環境（CI 用 xvfb）", GraphicsEnvironment.isHeadless());
        Path home = tmp.newFolder("home2").toPath();
        oldHome = System.getProperty("user.home");
        Files.createDirectories(home.resolve(".punchclock"));
        open(home);
        SwingUtilities.invokeAndWait(() -> assertEquals(PluginStateFilter.ALL,
                app.serverRefs.pluginSettingsPanel.stateFilter()));
    }
}
