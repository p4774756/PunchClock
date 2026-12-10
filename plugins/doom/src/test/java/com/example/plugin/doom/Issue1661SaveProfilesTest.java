package com.example.plugin.doom;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** #1661 存檔槽：輸入的名稱決定雲端帳號、會被記住；不同槽互不影響；中文名轉成安全代號。 */
public class Issue1661SaveProfilesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 依存檔槽分開存的假雲端。 */
    static final class ProfileRemote implements SaveRemote {
        final Map<String, byte[]> store;
        final List<String> profiles;
        final String profile;

        ProfileRemote(Map<String, byte[]> store, List<String> profiles, String profile) {
            this.store = store;
            this.profiles = profiles;
            this.profile = profile;
        }

        @Override
        public SaveRemote forProfile(String name) {
            return new ProfileRemote(store, profiles, SaveRemote.profileKey(name));
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public Meta info(String slot) {
            profiles.add(profile);
            byte[] b = store.get(profile + "/" + slot);
            return b == null ? null : new Meta(b.length, 1, "sha-" + b.length + "-" + b[b.length - 1]);
        }

        @Override
        public byte[] download(String slot) {
            profiles.add(profile);
            return store.get(profile + "/" + slot);
        }

        @Override
        public Meta upload(String slot, byte[] zip) throws IOException {
            profiles.add(profile);
            store.put(profile + "/" + slot, zip);
            return new Meta(zip.length, 2, "up-" + zip.length);
        }
    }

    @Test
    public void profileKeyRules() {
        assertEquals("default", SaveRemote.profileKey(""));
        assertEquals("ming", SaveRemote.profileKey("Ming"));
        assertTrue(SaveRemote.profileKey("小明").matches("u-[0-9a-f]{16}"));
        assertEquals(SaveRemote.profileKey("小明"), SaveRemote.profileKey(" 小明"));
        assertNotEquals(SaveRemote.profileKey("小明"), SaveRemote.profileKey("小華"));
        assertTrue(SaveRemote.profileKey("../x").startsWith("u-"));
    }

    @Test
    public void slotFieldSelectsIsolatedProfileAndIsRemembered() throws Exception {
        Path dir = tmp.newFolder("data").toPath();
        Files.createDirectories(WadFiles.wadDir(dir));
        Files.write(WadFiles.freedoom(dir), WadAndDownloadTest.fakeWad("IWAD", 64));
        Map<String, byte[]> store = new ConcurrentHashMap<>();
        List<String> profiles = new CopyOnWriteArrayList<>();
        java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
        DoomPanel[] h = new DoomPanel[1];
        SwingUtilities.invokeAndWait(() -> h[0] = new DoomPanel(dir, PluginSettings.inDir(dir), s -> { },
                new ProfileRemote(store, profiles, "default"), io));
        DoomPanel p = h[0];
        Files.createDirectories(p.engineDir());
        Files.writeString(p.engineDir().resolve("doomsav0.dsg"), "ming");
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("default", p.profileField.getText());
            p.profileField.setText("小明");
            p.profileChanged();
            assertTrue(p.statusLabel.getText().contains("u-"));
            p.uploadProgress(false);
        });
        io.submit(() -> { }).get();
        SwingUtilities.invokeAndWait(() -> { });
        String ming = SaveRemote.profileKey("小明");
        assertTrue(store.containsKey(ming + "/doom-freedoom1"));
        assertFalse("預設槽沒被動到", store.containsKey("default/doom-freedoom1"));

        Files.writeString(p.engineDir().resolve("doomsav0.dsg"), "hua!");
        SwingUtilities.invokeAndWait(() -> {
            p.profileField.setText("hua");
            p.profileChanged();
            p.uploadProgress(false);
        });
        io.submit(() -> { }).get();
        SwingUtilities.invokeAndWait(() -> { });
        assertTrue(store.containsKey("hua/doom-freedoom1"));
        assertNotEquals(store.get("hua/doom-freedoom1").length, 0);
        assertEquals(List.of(ming, "hua"), profiles);
        p.shutdown();

        // 重開：記得上次的存檔槽
        DoomPanel[] again = new DoomPanel[1];
        SwingUtilities.invokeAndWait(() -> again[0] = new DoomPanel(dir, PluginSettings.inDir(dir), s -> { }));
        SwingUtilities.invokeAndWait(() -> assertEquals("hua", again[0].profileField.getText()));
        again[0].shutdown();
    }
}
