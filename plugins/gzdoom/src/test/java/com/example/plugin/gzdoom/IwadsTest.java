package com.example.plugin.gzdoom;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1727 遊戲資料：IWAD 辨識、掃描 GOG／Steam 資料夾、匯入、排序；免費 Freedoom 下載與取消。 */
public class IwadsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void detectsIwadByHeader() throws Exception {
        Path root = tmp.getRoot().toPath();
        assertEquals(Iwads.Kind.IWAD, Iwads.kind(TestSupport.writeWad(root.resolve("DOOM2.WAD"), "IWAD")));
        assertEquals(Iwads.Kind.PWAD, Iwads.kind(TestSupport.writeWad(root.resolve("SIGIL.WAD"), "PWAD")));
        Path txt = root.resolve("readme.wad");
        Files.writeString(txt, "hi");
        assertEquals(Iwads.Kind.OTHER, Iwads.kind(txt));
        assertEquals(Iwads.Kind.OTHER, Iwads.kind(root.resolve("missing.wad")));
        assertTrue(Iwads.rejectReason(root.resolve("SIGIL.WAD")).contains("PWAD"));
    }

    @Test
    public void labelsAndKeys() {
        assertEquals("毀滅戰士 II（DOOM II）", Iwads.label(Path.of("DOOM2.WAD")));
        assertEquals("異教徒（Heretic）", Iwads.label(Path.of("heretic.wad")));
        assertEquals("MyGame.wad", Iwads.label(Path.of("MyGame.wad")));
        assertEquals("doom2", Iwads.key(Path.of("DOOM2.WAD")));
        assertEquals("my-game", Iwads.key(Path.of("My Game.WAD")));
        assertEquals("freedoom1", Iwads.key(Path.of("freedoom1.wad")));
    }

    @Test
    public void scansGogStyleFolderAndImports() throws Exception {
        Path gog = tmp.newFolder("GOG Games", "DOOM II").toPath();
        TestSupport.writeWad(gog.resolve("base").resolve("DOOM2.WAD"), "IWAD");
        TestSupport.writeWad(gog.resolve("base").resolve("master").resolve("wads").resolve("ATTACK.WAD"), "PWAD");
        TestSupport.writeWad(gog.resolve("base").resolve("TNT.WAD"), "IWAD");
        List<Path> found = Iwads.scan(gog);
        assertEquals(2, found.size());
        Path dir = tmp.getRoot().toPath().resolve("iwads");
        for (Path p : found) {
            Iwads.importInto(p, dir);
        }
        TestSupport.writeWad(dir.resolve("heretic.wad"), "IWAD");
        TestSupport.writeWad(dir.resolve("zzz.wad"), "IWAD");
        TestSupport.writeWad(dir.resolve("addon.wad"), "PWAD");
        List<Path> installed = Iwads.installed(dir);
        assertEquals(List.of("doom2.wad", "tnt.wad", "heretic.wad", "zzz.wad"),
                installed.stream().map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toList()));
        assertTrue("原始檔不動", Files.exists(gog.resolve("base").resolve("DOOM2.WAD")));
    }

    @Test
    public void rejectsPwadImport() throws Exception {
        Path pwad = TestSupport.writeWad(tmp.getRoot().toPath().resolve("SIGIL.WAD"), "PWAD");
        try {
            Iwads.importInto(pwad, tmp.getRoot().toPath().resolve("iwads"));
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("PWAD"));
        }
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("iwads").resolve("sigil.wad")));
    }

    @Test
    public void downloadsFreedoomPhaseOneAndTwo() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.files.put(Freedoom.URL, TestSupport.freedoomZip());
        Path home = tmp.getRoot().toPath().resolve("home");
        Path dir = home.resolve(Iwads.DIR);
        List<Path> wads = Freedoom.download(home, dir, net, Net.NO_PROGRESS, new Cancel());
        assertEquals(List.of(dir.resolve("freedoom1.wad"), dir.resolve("freedoom2.wad")), wads);
        assertTrue(Iwads.isIwad(wads.get(0)));
        assertFalse("只取 WAD，不留說明檔", Files.exists(dir.resolve("COPYING.txt")));
        assertFalse(Files.exists(home.resolve(EngineInstaller.DOWNLOADS_DIR)));
        assertFalse(Files.exists(home.resolve("freedoom.new")));
        assertEquals("https://github.com/freedoom/freedoom/releases/download/v0.13.0/freedoom-0.13.0.zip", Freedoom.URL);
    }

    @Test
    public void cancellingFreedoomCleansUp() throws Exception {
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.files.put(Freedoom.URL, new byte[1024 * 1024]);
        net.stallUrl = Freedoom.URL;
        Path home = tmp.getRoot().toPath().resolve("home");
        Cancel c = new Cancel();
        AtomicReference<Throwable> err = new AtomicReference<>();
        Thread t = new Thread(() -> {
            try {
                Freedoom.download(home, home.resolve(Iwads.DIR), net, Net.NO_PROGRESS, c);
            } catch (Throwable e) {
                err.set(e);
            }
        });
        t.start();
        assertTrue(net.stalled.await(5, TimeUnit.SECONDS));
        c.cancel();
        t.join(5000);
        assertFalse(t.isAlive());
        assertTrue(String.valueOf(err.get()), err.get() instanceof Cancel.Cancelled);
        assertFalse(Files.exists(home.resolve(EngineInstaller.DOWNLOADS_DIR)));
        assertTrue(Iwads.installed(home.resolve(Iwads.DIR)).isEmpty());
    }
}
