package com.example.ui;

import com.example.plugin.PluginTheme;
import com.example.plugin.ui.StateColors;
import com.example.service.ConfigPersistenceService;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1809 預設外觀改為 BBS 深黑；「設定 → 外觀」可切回經典灰底（重新啟動後套用）。 */
public class Issue1809BbsThemeTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void defaultModeIsBbs() {
        assertEquals(UiTheme.Mode.BBS, UiTheme.Mode.defaultMode());
        assertEquals("bbs", new ConfigPersistenceService.CloudConfig().uiTheme);
    }

    @Test
    public void modeParsing() {
        assertEquals(UiTheme.Mode.CLASSIC, UiTheme.Mode.fromId("classic"));
        assertEquals(UiTheme.Mode.CLASSIC, UiTheme.Mode.fromId(" CLASSIC "));
        assertEquals(UiTheme.Mode.CLASSIC, UiTheme.Mode.fromId("經典灰底"));
        assertEquals(UiTheme.Mode.BBS, UiTheme.Mode.fromId("BBS 深黑"));
        assertEquals(UiTheme.Mode.BBS, UiTheme.Mode.fromId("bbs"));
        assertEquals(UiTheme.Mode.BBS, UiTheme.Mode.fromId("???"));
        assertEquals(UiTheme.Mode.BBS, UiTheme.Mode.fromId(null));
    }

    @Test
    public void preferenceDefaultsToBbsUnlessExplicitlyClassic() throws Exception {
        Path dir = tmp.newFolder().toPath();
        Path cfg = dir.resolve("config.json");
        assertEquals("沒有設定檔（新安裝）", UiTheme.Mode.BBS, UiThemePreference.read(cfg));
        Files.writeString(cfg, "{\"closeAction\":\"ask\"}");
        assertEquals("舊設定檔沒有 uiTheme 欄位", UiTheme.Mode.BBS, UiThemePreference.read(cfg));
        Files.writeString(cfg, "{\"uiTheme\":\"classic\"}");
        assertEquals(UiTheme.Mode.CLASSIC, UiThemePreference.read(cfg));
        Files.writeString(cfg, "{\"uiTheme\":\"bbs\"}");
        assertEquals(UiTheme.Mode.BBS, UiThemePreference.read(cfg));
        Files.writeString(cfg, "not json {");
        assertEquals("壞掉的設定檔", UiTheme.Mode.BBS, UiThemePreference.read(cfg));
    }

    @Test
    public void configRoundTripKeepsChoice() throws Exception {
        Path cfg = tmp.newFolder().toPath().resolve("config.json");
        ConfigPersistenceService store = new ConfigPersistenceService(cfg);
        ConfigPersistenceService.CloudConfig c = store.loadConfig(null);
        assertEquals("bbs", c.uiTheme);
        c.uiTheme = UiTheme.Mode.CLASSIC.id();
        store.saveConfig(c, null);
        assertEquals("classic", store.loadConfig(null).uiTheme);
        assertEquals(UiTheme.Mode.CLASSIC, UiThemePreference.read(cfg));
    }

    @Test
    public void selectionLocksOnceThemeIsRead() {
        UiTheme.Mode now = UiTheme.current();
        assertFalse("鎖定後不能再換（要重新啟動）", UiTheme.select(UiTheme.Mode.CLASSIC));
        assertEquals(now, UiTheme.current());
    }

    @Test
    public void bbsPaletteIsDarkAndReadable() {
        org.junit.Assume.assumeTrue(UiTheme.bbs());
        assertEquals(UiTheme.BBS_CANVAS, CandyTheme.PANEL);
        assertEquals(UiTheme.BBS_BLUE, CandyTheme.ROW_SELECT);
        assertTrue(NightTheme.pluginTheme().dark());
        PluginTheme t = NightTheme.pluginTheme();
        assertTrue(StateColors.contrast(t.foreground(), t.background()) >= 4.5);
        assertTrue(StateColors.contrast(t.secondaryForeground(), t.background()) >= 4.5);
        assertTrue(StateColors.contrast(t.selectionForeground(), t.selectionBackground()) >= 4.5);
        // ANSI 強調色在一般列與選取列上都要看得清楚
        for (Color accent : new Color[] {UiTheme.BBS_CYAN, UiTheme.BBS_YELLOW, UiTheme.BBS_GREEN, UiTheme.BBS_AMBER,
                UiTheme.BBS_MUTED}) {
            assertTrue("accent on surface " + accent, StateColors.contrast(accent, UiTheme.BBS_SURFACE) >= 4.5);
        }
        for (Color accent : new Color[] {UiTheme.BBS_BRIGHT_YELLOW, Color.WHITE, UiTheme.BBS_TEXT}) {
            assertTrue("accent on blue " + accent, StateColors.contrast(accent, UiTheme.BBS_BLUE) >= 4.5);
        }
    }

    @Test
    public void bbsNavIconsUseBrightOutlines() {
        org.junit.Assume.assumeTrue(UiTheme.bbs());
        int outline = com.example.ui.hud.TabNavIconAccess.outline();
        assertTrue(StateColors.contrast(new Color(outline, true), UiTheme.BBS_CANVAS) >= 4.5);
        assertTrue(StateColors.contrast(new Color(outline, true), UiTheme.BBS_BLUE) >= 3.0);
    }

    @Test
    public void appearanceTabHasThemeSelector() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(420, 600);
            assertNotNull(shot.refs.uiThemeCombo);
            assertEquals(2, shot.refs.uiThemeCombo.getItemCount());
            assertEquals(UiTheme.current().label(), shot.refs.uiThemeCombo.getSelectedItem());
            assertFalse(shot.refs.uiThemeRestartButton.isVisible());
            PanelFactory.showUiThemeRestart(shot.refs, true);
            assertTrue(shot.refs.uiThemeRestartButton.isVisible());
            assertTrue(shot.refs.uiThemeHint.getText().contains(PanelFactory.UI_THEME_PENDING_HINT));
            PanelFactory.showUiThemeRestart(shot.refs, false);
            String out = System.getProperty("bbs.preview.out");
            if (out != null && !out.isBlank()) {
                try {
                    JTabbedPane tabs = shot.tabs;
                    tabs.setSelectedIndex(PanelFactory.SETTINGS_APPEARANCE_TAB);
                    Issue1368SettingsShotsTest.settle(tabs);
                    BufferedImage img = WindowChrome.renderOffscreen(tabs, 420, 600, ClassicBevel.FACE);
                    Files.createDirectories(Paths.get(out));
                    javax.imageio.ImageIO.write(img, "png", Paths.get(out, "appearance.png").toFile());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
    }
}
