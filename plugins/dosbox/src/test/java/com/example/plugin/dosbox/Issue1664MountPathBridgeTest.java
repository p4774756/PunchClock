package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1664：路徑含中文等非 ASCII 字元時，改掛純 ASCII 的連結。 */
public class Issue1664MountPathBridgeTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 0x7E || s.charAt(i) < 0x20) {
                return false;
            }
        }
        return true;
    }

    private Path chineseGame() throws IOException {
        Path dir = tmp.newFolder("下載").toPath().resolve("仙劍十周年珍藏特典").resolve("Pal");
        Files.createDirectories(dir);
        Files.write(dir.resolve("PAL.EXE"), new byte[] {1, 2, 3});
        return dir;
    }

    private static MountPathBridge.Link prepareOrSkip(Path data, Path dir) throws IOException {
        try {
            return MountPathBridge.prepare(data, dir);
        } catch (IOException e) {
            Assume.assumeNoException("這台機器不能建連結", e);
            return null;
        }
    }

    @Test
    public void asciiPathPassesThroughWithoutLink() throws Exception {
        Path games = tmp.newFolder("games dir").toPath();
        Path data = tmp.newFolder("data").toPath();
        try (MountPathBridge.Link link = MountPathBridge.prepare(data, games)) {
            assertEquals(games.toAbsolutePath().normalize(), link.mountPath());
            assertFalse(link.isBridged());
        }
        assertFalse("純 ASCII 路徑不該建連結資料夾", Files.exists(data.resolve(MountPathBridge.LINK_DIR)));
    }

    @Test
    public void safetyCheck() {
        assertTrue(MountPathBridge.isSafe("/Users/tina/Downloads/Pal"));
        assertTrue(MountPathBridge.isSafe("C:\\Games\\My Game"));
        assertFalse(MountPathBridge.isSafe("/Users/tina/Downloads/仙劍/Pal"));
        assertFalse(MountPathBridge.isSafe("/a/b\"c"));
        assertFalse(MountPathBridge.isSafe("/a/b;c"));
        assertFalse(MountPathBridge.isSafe("/a/%PATH%"));
        assertFalse(MountPathBridge.isSafe("/a/b\u0007c"));
    }

    @Test
    public void chinesePathGetsAsciiSymlinkToOriginalFolder() throws Exception {
        Path pal = chineseGame();
        Path data = tmp.newFolder("data").toPath();
        MountPathBridge.Link link = prepareOrSkip(data, pal);
        try {
            assertTrue(link.isBridged());
            Path mount = link.mountPath();
            assertTrue(mount.toString(), isAscii(mount.toString()));
            assertTrue(mount.startsWith(data.resolve(MountPathBridge.LINK_DIR)));
            assertEquals(pal.toRealPath(), mount.toRealPath());
            assertTrue(Files.exists(mount.resolve("PAL.EXE")));
            // 經由連結寫檔，直接落在原資料夾（不複製整包遊戲）
            Files.write(mount.resolve("SAVE0.SAV"), "進度".getBytes(StandardCharsets.UTF_8));
            assertEquals("進度", new String(Files.readAllBytes(pal.resolve("SAVE0.SAV")), StandardCharsets.UTF_8));
            // 同一個資料夾得到同一個連結名稱
            assertEquals(mount.getFileName().toString(), MountPathBridge.shortHash(pal.toAbsolutePath().normalize().toString()));
        } finally {
            link.close();
        }
    }

    @Test
    public void closeRemovesOnlyTheLink() throws Exception {
        Path pal = chineseGame();
        Path data = tmp.newFolder("data").toPath();
        MountPathBridge.Link link = prepareOrSkip(data, pal);
        Path mount = link.mountPath();
        Files.write(mount.resolve("SAVE0.SAV"), new byte[] {9});
        link.close();
        link.close(); // 可重複呼叫
        assertFalse(Files.exists(mount, java.nio.file.LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.isDirectory(pal));
        assertTrue(Files.exists(pal.resolve("PAL.EXE")));
        assertTrue(Files.exists(pal.resolve("SAVE0.SAV")));
        assertTrue(Files.isDirectory(data.resolve(MountPathBridge.LINK_DIR)));
    }

    @Test
    public void reusesExistingLinkAndLeavesForeignEntriesAlone() throws Exception {
        Path pal = chineseGame();
        Path data = tmp.newFolder("data").toPath();
        MountPathBridge.Link first = prepareOrSkip(data, pal);
        MountPathBridge.Link second = MountPathBridge.prepare(data, pal);
        assertEquals(first.mountPath(), second.mountPath());
        assertEquals(pal.toRealPath(), second.mountPath().toRealPath());
        second.close();
        assertFalse(Files.exists(first.mountPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.exists(pal.resolve("PAL.EXE")));
    }

    @Test
    public void quoteInPathIsRejectedWithClearMessage() throws Exception {
        Assume.assumeFalse("Windows 本來就不允許檔名含雙引號",
                System.getProperty("os.name", "").toLowerCase().contains("win"));
        Path dir = tmp.newFolder("data").toPath().resolve("a\"b");
        try {
            MountPathBridge.prepare(tmp.getRoot().toPath(), dir);
            org.junit.Assert.fail("應該拒絕雙引號");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("雙引號"));
        }
    }

    @Test
    public void panelMountsChineseFolderThroughLinkAndCleansUpOnStop() throws Exception {
        Path pal = chineseGame();
        Files.write(pal.resolve("HELLO.COM"), TestSupport.helloCom("HELLO"));
        Path data = tmp.newFolder("data").toPath();
        Assume.assumeTrue("這台機器不能建連結", canSymlink(data, pal));
        DosPanel panel = onEdt(() -> {
            DosPanel p = new DosPanel(data, PluginSettings.inDir(data), s -> { }, TestSupport.SYNC);
            p.mountFolder(pal, false);
            return p;
        });
        onEdt(() -> {
            panel.launch("HELLO.COM");
            return null;
        });
        assertNotNull("應該有開機", onEdt(panel::session));
        String conf = new String(Files.readAllBytes(data.resolve("dosbox.conf")), StandardCharsets.UTF_8);
        String mountLine = null;
        for (String line : conf.split("\n")) {
            if (line.startsWith("mount c ")) {
                mountLine = line;
            }
        }
        assertNotNull(conf, mountLine);
        assertTrue(mountLine, isAscii(mountLine));
        assertTrue(mountLine, mountLine.contains(MountPathBridge.LINK_DIR));
        assertEquals("畫面上仍顯示使用者選的真實路徑", pal, onEdt(panel::mountDir));
        Path linkDir = data.resolve(MountPathBridge.LINK_DIR);
        assertEquals(1, linkCount(linkDir));

        onEdt(() -> {
            panel.stopSession(true);
            panel.dispose();
            return null;
        });
        assertEquals("結束後連結要移除", 0, linkCount(linkDir));
        assertTrue(Files.exists(pal.resolve("HELLO.COM")));
        assertTrue(Files.exists(pal.resolve("PAL.EXE")));
    }

    private static boolean canSymlink(Path data, Path pal) {
        try {
            MountPathBridge.prepare(data, pal).close();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static long linkCount(Path linkDir) throws IOException {
        if (!Files.isDirectory(linkDir)) {
            return 0;
        }
        try (java.util.stream.Stream<Path> s = Files.list(linkDir)) {
            return s.count();
        }
    }

    private static <T> T onEdt(Callable<T> c) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            }
        });
        if (err.get() != null) {
            throw err.get();
        }
        return out.get();
    }
}
