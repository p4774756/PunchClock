package com.example.plugin.dosbox;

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
        Path game = tmp.newFolder("PAL").toPath();
        Path dataDir = tmp.newFolder("data").toPath();
        Map<String, byte[]> store = new ConcurrentHashMap<>();
        List<String> profiles = new CopyOnWriteArrayList<>();
        DosPanel[] h = new DosPanel[1];
        SwingUtilities.invokeAndWait(() -> h[0] = new DosPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                TestSupport.SYNC, new ProfileRemote(store, profiles, "default")));
        DosPanel p = h[0];
        SwingUtilities.invokeAndWait(() -> p.mountFolder(game, false));
        Files.writeString(game.resolve("1.RPG"), "ming-save");
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("存檔一", p.profileBox.getSelectedItem());
            assertEquals("default", p.profileName());
            p.profileBox.setSelectedIndex(1); // 存檔二
            p.uploadProgress(false);
            p.profileBox.setSelectedIndex(3); // 存檔四
            p.uploadProgress(false);
        });
        assertTrue(store.containsKey("slot-2/dos-pal"));
        assertTrue(store.containsKey("slot-4/dos-pal"));
        assertFalse(store.containsKey("default/dos-pal"));
        // 存檔四的槽下載不會拿到別格的，自己的槽換電腦也拿得到
        store.put("slot-4/dos-pal", Issue1661DosCloudSavesTest.zip("1.RPG", "tina-save"));
        SwingUtilities.invokeAndWait(p::pullProgress);
        assertEquals("tina-save", Files.readString(game.resolve("1.RPG")));
        assertEquals(List.of("slot-2", "slot-4", "slot-4"), profiles);
        SwingUtilities.invokeAndWait(p::dispose);

        DosPanel[] again = new DosPanel[1];
        SwingUtilities.invokeAndWait(() -> again[0] = new DosPanel(dataDir, PluginSettings.inDir(dataDir), s -> { },
                TestSupport.SYNC));
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("存檔四", again[0].profileBox.getSelectedItem());
            again[0].dispose();
        });
    }
}
