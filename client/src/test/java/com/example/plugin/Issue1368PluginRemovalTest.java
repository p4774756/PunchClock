package com.example.plugin;

import com.example.plugin.host.CheckInEngine;
import com.example.plugin.host.CoreServices;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1368 PR2：外掛可移除、背景外掛不開分頁、打卡引擎由外掛註冊。 */
public class Issue1368PluginRemovalTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> logs = new ArrayList<>();

    @After
    public void reset() {
        CoreServices.resetForTests();
    }

    @Test
    public void scheduledRemovalDeletesJarOnNextStartAndSeedStaysOut() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, logs::add);
        Files.createDirectories(dir);
        PluginJars.write(folder.jarFor("punch-in"), "punch-in", "網頁操作", "1.0.0", "4.0.0", PluginApi.VERSION);
        folder.markKnown(java.util.Set.of("punch-in"));

        assertTrue(folder.scheduleRemoval("punch-in"));
        assertTrue(folder.isRemovalScheduled("punch-in"));
        assertFalse("還沒重開，jar 還在", folder.userRemoved("punch-in"));

        folder.cancelRemoval("punch-in");
        assertFalse(folder.isRemovalScheduled("punch-in"));
        assertEquals(0, folder.applyRemovals());
        assertTrue(Files.isRegularFile(folder.jarFor("punch-in")));

        folder.scheduleRemoval("punch-in");
        assertEquals(1, folder.applyRemovals());
        assertFalse(Files.exists(folder.jarFor("punch-in")));
        assertFalse(folder.isRemovalScheduled("punch-in"));
        assertTrue("記得是使用者自己移除的官方外掛", folder.userRemoved("punch-in"));
        assertTrue(folder.state().removedOfficialIds().contains("punch-in"));
        assertTrue(folder.knownIds().contains("punch-in"));
    }

    @Test
    public void backgroundPluginGetsNoTab() {
        SysHelperPlugin background = plugin("punch-in", false);
        SysHelperPlugin tabbed = plugin("taiwan-id", true);
        assertFalse(PluginManager.hasTab(background));
        assertTrue(PluginManager.hasTab(tabbed));
    }

    @Test
    public void checkInEngineRegistrationNotifiesAndOnlyOwnerCanUnregister() {
        AtomicInteger changes = new AtomicInteger();
        Runnable listener = changes::incrementAndGet;
        CoreServices.addListener(listener);
        assertNull(CoreServices.checkInEngine());

        CheckInEngine first = engine();
        CheckInEngine other = engine();
        CoreServices.registerCheckInEngine(first);
        assertSame(first, CoreServices.checkInEngine());
        CoreServices.unregisterCheckInEngine(other);
        assertSame("別人的不能拔掉", first, CoreServices.checkInEngine());
        CoreServices.unregisterCheckInEngine(first);
        assertNull(CoreServices.checkInEngine());
        assertTrue(changes.get() >= 2);
        CoreServices.removeListener(listener);
    }

    private static CheckInEngine engine() {
        return new CheckInEngine() {
            @Override
            public boolean executeCheckIn(String targetUrl, String buttonId, String browserChoice,
                                          Consumer<String> logger) {
                return true;
            }
        };
    }

    private static SysHelperPlugin plugin(String id, boolean tab) {
        return new SysHelperPlugin() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return id;
            }

            @Override
            public String tooltip() {
                return "";
            }

            @Override
            public int tabOrder() {
                return 1;
            }

            @Override
            public boolean hasTab() {
                return tab;
            }

            @Override
            public JComponent createPanel(PluginContext context) {
                return null;
            }
        };
    }
}
