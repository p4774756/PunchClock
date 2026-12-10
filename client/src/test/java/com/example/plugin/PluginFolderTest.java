package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1361 外掛資料夾：套用下載好的更新、解出種子外掛、尊重使用者刪除。 */
public class PluginFolderTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> logs = new ArrayList<>();

    /** 做一個類似完整版 SysHelper.jar 的載入器：seed-plugins/index.txt + jar。 */
    private ClassLoader seeds(String... idVersion) throws Exception {
        Path root = tmp.newFolder().toPath();
        Path seedDir = root.resolve("seed-plugins");
        StringBuilder index = new StringBuilder();
        for (String pair : idVersion) {
            String[] p = pair.split("@");
            String file = PluginFolder.jarFileName(p[0]);
            PluginJars.write(seedDir.resolve(file), p[0], p[0], p[1], "4.0.0", PluginApi.VERSION);
            index.append(file).append('\n');
        }
        Files.createDirectories(seedDir);
        Files.write(seedDir.resolve("index.txt"), index.toString().getBytes(StandardCharsets.UTF_8));
        return new URLClassLoader(new URL[]{root.toUri().toURL()}, null);
    }

    @Test
    public void firstRunExtractsAllSeedsThenRespectsDeletion() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        ClassLoader seed = seeds("pdf-tagger@1.0.0", "taiwan-id@1.0.0");

        assertEquals(2, folder.installSeeds(seed));
        assertTrue(Files.isRegularFile(folder.jarFor("pdf-tagger")));
        assertTrue(Files.isRegularFile(folder.jarFor("taiwan-id")));
        assertEquals(List.of("pdf-tagger", "taiwan-id"), folder.knownIdList());

        // 使用者刪掉一顆：下次啟動不會再解出來
        Files.delete(folder.jarFor("taiwan-id"));
        assertEquals(0, folder.installSeeds(seed));
        assertFalse(Files.exists(folder.jarFor("taiwan-id")));
        // 已裝且版本相同：不動
        assertEquals(1, folder.installedById().size());
    }

    @Test
    public void newerSeedReplacesOlderInstalledAndNewSeedIsAdded() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        assertEquals(1, folder.installSeeds(seeds("pdf-tagger@1.0.0")));

        assertEquals(2, folder.installSeeds(seeds("pdf-tagger@1.1.0", "demo-widget@1.0.0")));
        assertEquals("1.1.0", PluginDescriptor.read(folder.jarFor("pdf-tagger")).version());
        assertTrue(Files.isRegularFile(folder.jarFor("demo-widget")));
        // 較舊的種子不會蓋掉較新的已安裝版本
        assertEquals(0, folder.installSeeds(seeds("pdf-tagger@1.0.5")));
        assertEquals("1.1.0", PluginDescriptor.read(folder.jarFor("pdf-tagger")).version());
    }

    @Test
    public void noSeedsInCoreOnlyJar() throws Exception {
        PluginFolder folder = new PluginFolder(tmp.getRoot().toPath().resolve("plugins"), logs::add);
        ClassLoader empty = new URLClassLoader(new URL[]{tmp.newFolder().toURI().toURL()}, null);
        assertEquals(0, folder.installSeeds(empty));
        assertTrue(folder.knownIds().isEmpty());
    }

    @Test
    public void migrateLegacyJarRenamesAndDeduplicates() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        PluginJars.write(folder.jarFor("schedule"), "schedule", "定時工作", "1.0.0", "4.0.0", PluginApi.VERSION);

        PluginJars.write(dir.resolve("syshelper-plugin-schedule.jar"), "schedule", "定時工作", "1.0.0", "4.0.0",
                PluginApi.VERSION);
        assertEquals(1, folder.migrateLegacyJarNames());
        assertFalse(Files.exists(dir.resolve("syshelper-plugin-schedule.jar")));
        assertTrue(Files.isRegularFile(folder.jarFor("schedule")));
    }

    @Test
    public void migrateMergedScheduleRemovesLegacyWebActionJar() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        PluginJars.write(dir.resolve("syshelper-plugin-web-action.jar"), PluginJarNames.LEGACY_WEB_ACTION_ID,
                "舊網頁", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(folder.jarFor("schedule"), "schedule", "定時工作", "1.1.0", "", PluginApi.VERSION);
        assertEquals(1, folder.migrateMergedSchedulePlugin());
        assertFalse(Files.exists(dir.resolve("syshelper-plugin-web-action.jar")));
    }

    @Test
    public void migrateMergedScheduleKeepsWebActionUntilMergedScheduleInstalled() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        Path web = dir.resolve("syshelper-plugin-web-action.jar");
        PluginJars.write(web, PluginJarNames.LEGACY_WEB_ACTION_ID, "舊網頁", "1.0.0", "4.0.0", PluginApi.VERSION);
        PluginJars.write(folder.jarFor("schedule"), "schedule", "定時工作", "1.0.0", "", PluginApi.VERSION);
        folder.migrateMergedSchedulePlugin();
        assertTrue("舊版定時工作沒有引擎，先留著舊 jar", Files.exists(web));

        PluginJars.write(folder.jarFor("schedule"), "schedule", "定時工作", "1.1.0", "", PluginApi.VERSION);
        folder.migrateMergedSchedulePlugin();
        assertFalse(Files.exists(web));
    }

    @Test
    public void migrateMergedScheduleBothRemovedStaysRemoved() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        folder.state().markOfficialRemoved(PluginJarNames.LEGACY_WEB_ACTION_ID);
        folder.state().markOfficialRemoved("schedule");
        folder.migrateMergedSchedulePlugin();
        assertTrue(folder.state().removedOfficialIds().contains("schedule"));
        assertFalse(folder.state().removedOfficialIds().contains(PluginJarNames.LEGACY_WEB_ACTION_ID));
    }

    @Test
    public void migrateMergedScheduleOneRemovedKeepsScheduleActive() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        folder.state().markOfficialRemoved(PluginJarNames.LEGACY_WEB_ACTION_ID);
        folder.migrateMergedSchedulePlugin();
        assertFalse(folder.state().removedOfficialIds().contains("schedule"));
        assertFalse(folder.state().removedOfficialIds().contains(PluginJarNames.LEGACY_WEB_ACTION_ID));
    }

    @Test
    public void applyStagedSwapsInDownloadedUpdates() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        PluginJars.write(folder.jarFor("git-tools"), "git-tools", "Git", "1.0.0", "", PluginApi.VERSION);
        Path staged = dir.resolve(PluginFolder.jarFileName("git-tools") + PluginFolder.STAGED_SUFFIX);
        PluginJars.write(staged, "git-tools", "Git", "1.0.1", "", PluginApi.VERSION);
        Path broken = dir.resolve("syshelper-plugin-bad.jar" + PluginFolder.STAGED_SUFFIX);
        Files.write(broken, "nope".getBytes(StandardCharsets.UTF_8));

        assertEquals(1, folder.applyStaged());
        assertEquals("1.0.1", PluginDescriptor.read(folder.jarFor("git-tools")).version());
        assertFalse(Files.exists(staged));
        assertFalse("壞掉的下載會被丟掉", Files.exists(broken));
        assertTrue(folder.knownIds().contains("git-tools"));
    }
}
