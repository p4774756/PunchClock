package com.example;

import com.example.plugin.PluginFolder;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginSettingsCoordinator;
import com.example.service.GithubReleaseUpdateCheck;
import com.example.service.PluginUpdateSync;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1418：重新掃描會嘗試抓官方清單，抓不到也不拋錯。 */
public class AppClientUpdateUiRescanTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void rescanInvokesManifestFetchAndCompletesWhenFetchFails() throws Exception {
        PluginFolder folder = new PluginFolder(tmp.newFolder("plugins").toPath(), s -> { });
        PluginSettingsCoordinator coordinator = new PluginSettingsCoordinator(folder, new PluginManager(s -> { }), null);
        AppClientUpdateUi ui = new AppClientUpdateUi(coordinator);
        ui.useGithubCheckForTests(GithubReleaseUpdateCheck.withTransport(uri -> {
            throw new java.io.IOException("no network");
        }), Runnable::run);
        ui.usePluginSyncForTests(new PluginUpdateSync(folder, s -> { }));

        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean fetched = new AtomicBoolean(true);
        AtomicReference<PluginSettingsCoordinator.Snapshot> snapshot = new AtomicReference<>();
        ui.rescanPlugins((ok, snap) -> {
            fetched.set(ok);
            snapshot.set(snap);
            done.countDown();
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertFalse(fetched.get());
        assertNotNull(snapshot.get());
    }
}