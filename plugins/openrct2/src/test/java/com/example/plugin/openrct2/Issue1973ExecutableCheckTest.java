package com.example.plugin.openrct2;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1973：OpenRCT2 執行檔依作業系統驗證。 */
public class Issue1973ExecutableCheckTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path file(String name) throws Exception {
        Path p = tmp.getRoot().toPath().resolve(name);
        Files.write(p, new byte[] {1, 2, 3});
        p.toFile().setExecutable(true);
        return p;
    }

    private Path appBundle(boolean withBinary, boolean executable) throws Exception {
        Path app = tmp.newFolder("OpenRCT2.app").toPath();
        Path macOs = app.resolve("Contents").resolve("MacOS");
        Files.createDirectories(macOs);
        if (withBinary) {
            Path bin = macOs.resolve("OpenRCT2");
            Files.write(bin, new byte[] {0x7f});
            bin.toFile().setExecutable(executable);
        }
        return app;
    }

    @Test
    public void macRejectsWindowsExe() throws Exception {
        Path exe = file("setup_rollercoaster_tycoon_2_triple_thrill_pack.exe");
        OpenRct2Paths.ExecutableCheck c = OpenRct2Paths.checkExecutable(exe, OpenRct2Paths.OsKind.MAC);
        assertFalse(c.ready());
        assertTrue(c.message(), c.message().contains("Windows"));
        assertTrue(c.message(), c.message().contains("macOS"));
    }

    @Test
    public void macRejectsInstallersAndArchives() throws Exception {
        for (String n : new String[] {"a.bat", "a.msi", "OpenRCT2.dmg", "OpenRCT2.zip", "A.EXE"}) {
            OpenRct2Paths.ExecutableCheck c = OpenRct2Paths.checkExecutable(file(n), OpenRct2Paths.OsKind.MAC);
            assertFalse(n, c.ready());
            assertFalse(n, c.message().isBlank());
        }
    }

    @Test
    public void macAcceptsAppBundleAndResolvesInnerBinary() throws Exception {
        Path app = appBundle(true, true);
        OpenRct2Paths.ExecutableCheck c = OpenRct2Paths.checkExecutable(app, OpenRct2Paths.OsKind.MAC);
        assertTrue(c.message(), c.ready());
        assertEquals(app.resolve("Contents").resolve("MacOS").resolve("OpenRCT2"), c.launchPath());
    }

    @Test
    public void macRejectsBrokenAppBundleAndPlainDirectory() throws Exception {
        Path broken = appBundle(false, false);
        assertFalse(OpenRct2Paths.checkExecutable(broken, OpenRct2Paths.OsKind.MAC).ready());
        Path dir = tmp.newFolder("Games").toPath();
        OpenRct2Paths.ExecutableCheck c = OpenRct2Paths.checkExecutable(dir, OpenRct2Paths.OsKind.MAC);
        assertFalse(c.ready());
        assertTrue(c.message().contains("資料夾"));
    }

    @Test
    public void macAcceptsExecutableBinaryInsideBundle() throws Exception {
        Path app = appBundle(true, true);
        Path bin = app.resolve("Contents").resolve("MacOS").resolve("OpenRCT2");
        OpenRct2Paths.ExecutableCheck c = OpenRct2Paths.checkExecutable(bin, OpenRct2Paths.OsKind.MAC);
        assertTrue(c.message(), c.ready());
        assertEquals(bin, c.launchPath());
    }

    @Test
    public void macRejectsNonExecutableBinary() throws Exception {
        Path bin = file("openrct2");
        bin.toFile().setExecutable(false);
        if (!Files.isExecutable(bin)) {
            assertFalse(OpenRct2Paths.checkExecutable(bin, OpenRct2Paths.OsKind.MAC).ready());
        }
    }

    @Test
    public void linuxRejectsExeAndNonExecutable() throws Exception {
        assertFalse(OpenRct2Paths.checkExecutable(file("setup.exe"), OpenRct2Paths.OsKind.LINUX).ready());
        assertFalse(OpenRct2Paths.checkExecutable(file("setup.msi"), OpenRct2Paths.OsKind.LINUX).ready());
        Path bin = file("openrct2");
        assertTrue(OpenRct2Paths.checkExecutable(bin, OpenRct2Paths.OsKind.LINUX).ready());
        bin.toFile().setExecutable(false);
        if (!Files.isExecutable(bin)) {
            assertFalse(OpenRct2Paths.checkExecutable(bin, OpenRct2Paths.OsKind.LINUX).ready());
        }
        assertFalse(OpenRct2Paths.checkExecutable(tmp.newFolder("d").toPath(), OpenRct2Paths.OsKind.LINUX).ready());
    }

    @Test
    public void windowsAcceptsExeAndComOnly() throws Exception {
        assertTrue(OpenRct2Paths.checkExecutable(file("openrct2.exe"), OpenRct2Paths.OsKind.WINDOWS).ready());
        assertTrue(OpenRct2Paths.checkExecutable(file("openrct2.com"), OpenRct2Paths.OsKind.WINDOWS).ready());
        assertFalse(OpenRct2Paths.checkExecutable(file("readme.txt"), OpenRct2Paths.OsKind.WINDOWS).ready());
        assertFalse(OpenRct2Paths.checkExecutable(tmp.newFolder("w").toPath(), OpenRct2Paths.OsKind.WINDOWS).ready());
    }

    @Test
    public void missingAndBlankPathsAreNotReady() {
        assertFalse(OpenRct2Paths.checkExecutable(null, OpenRct2Paths.OsKind.MAC).ready());
        assertFalse(OpenRct2Paths.checkExecutable(tmp.getRoot().toPath().resolve("nope"), OpenRct2Paths.OsKind.MAC).ready());
    }
}
