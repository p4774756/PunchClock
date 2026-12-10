package com.example.plugin.doom;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1644 面板：預設靜音、不自動開始、記住 WAD、PWAD 擋下、引擎載入失敗時安靜結束並釋放。 */
public class DoomPanelTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private DoomPanel panel(Path dir, List<String> logs) throws Exception {
        DoomPanel[] holder = new DoomPanel[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new DoomPanel(dir, PluginSettings.inDir(dir), logs::add));
        return holder[0];
    }

    @Test
    public void mutedByDefaultAndNothingStartsOnItsOwn() throws Exception {
        Path dir = folder.newFolder("data").toPath();
        DoomPanel p = panel(dir, new ArrayList<>());
        SwingUtilities.invokeAndWait(() -> {
            assertFalse("預設靜音", p.soundBox.isSelected());
            assertFalse(p.running());
            assertNull(p.wad());
            assertFalse("沒有 WAD 不能開始", p.startButton.isEnabled());
            assertTrue(p.downloadButton.isEnabled());
            assertEquals(DoomPanel.HINT_IDLE, p.view.overlay());
            assertTrue(p.legend.getText().contains("WASD"));
            assertFalse(p.view.getFocusTraversalKeysEnabled());
        });
    }

    @Test
    public void remembersIwadRejectsPwadAndPicksUpDownloadedFreedoom() throws Exception {
        Path dir = folder.newFolder("data").toPath();
        Path iwad = dir.resolve("my.wad");
        Files.write(iwad, WadAndDownloadTest.fakeWad("IWAD", 64));
        Path pwad = dir.resolve("extra.wad");
        Files.write(pwad, WadAndDownloadTest.fakeWad("PWAD", 64));
        DoomPanel p = panel(dir, new ArrayList<>());
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(p.useWad(pwad).contains("IWAD"));
            assertNull(p.wad());
            assertEquals("", p.useWad(iwad));
            assertEquals(iwad.toAbsolutePath(), p.wad());
            assertTrue(p.startButton.isEnabled());
        });
        assertEquals(iwad.toAbsolutePath(), panel(dir, new ArrayList<>()).wad());

        Path other = folder.newFolder("other").toPath();
        Files.createDirectories(WadFiles.wadDir(other));
        Files.write(WadFiles.freedoom(other), WadAndDownloadTest.fakeWad("IWAD", 64));
        assertEquals("已下載的 Freedoom 直接可用", WadFiles.freedoom(other), panel(other, new ArrayList<>()).wad());
    }

    @Test
    public void brokenWadEndsQuietlyAndReleasesEngine() throws Exception {
        Path dir = folder.newFolder("data").toPath();
        Path iwad = dir.resolve("bad.wad");
        // 檔頭是 IWAD，內容是垃圾：引擎會報錯並結束，不能拖垮 App
        Files.write(iwad, WadAndDownloadTest.fakeWad("IWAD", 64));
        List<String> logs = new java.util.concurrent.CopyOnWriteArrayList<>();
        DoomPanel p = panel(dir, logs);
        EngineSession[] s = new EngineSession[1];
        SwingUtilities.invokeAndWait(() -> {
            p.useWad(iwad);
            p.start();
            s[0] = p.session();
        });
        assertTrue("有開始一局", s[0] != null);
        assertTrue("引擎在背景執行緒結束", s[0].await(20_000));
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            boolean[] done = new boolean[1];
            SwingUtilities.invokeAndWait(() -> done[0] = p.session() == null);
            if (done[0]) {
                break;
            }
            Thread.sleep(20);
        }
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(p.running());
            assertEquals(DoomPanel.HINT_IDLE, p.view.overlay());
            assertTrue(p.startButton.isEnabled());
        });
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            assertFalse("引擎執行緒要結束：" + t.getName(), "syshelper-doom".equals(t.getName()) && t.isAlive());
        }
        assertTrue(String.join("\n", logs), logs.stream().anyMatch(l -> l.contains("[Doom] 開始")));
    }
}
