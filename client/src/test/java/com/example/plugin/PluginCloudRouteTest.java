package com.example.plugin;

import com.example.ClientUpdatePolicy;
import com.example.service.PluginUpdateSync;
import com.example.service.TestPluginSync;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1488 開雲端時外掛清單與外掛 jar 都向雲端要，不直接連 GitHub；sha256 照樣驗。 */
public class PluginCloudRouteTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String CLOUD = "https://cloud.example.test";
    private static final String GH = "https://github.com/p4774756/PunchClock/releases/download/v4.5.0/";

    @Test
    public void manifestAndPluginJarsGoThroughCloud() throws Exception {
        PluginFolder folder = new PluginFolder(tmp.getRoot().toPath().resolve("plugins"), s -> { });
        Path built = PluginJars.write(tmp.getRoot().toPath().resolve("fresh.jar"), "fresh", "fresh", "1.0.0", "", 2);
        byte[] bytes = Files.readAllBytes(built);
        String sha = ClientUpdatePolicy.sha256(built);
        String manifest = "{\"schema\":1,\"core\":{\"version\":\"4.5.0\",\"sourceDigest\":\"" + "c".repeat(64)
                + "\"},\"plugins\":[{\"id\":\"fresh\",\"name\":\"fresh\",\"version\":\"1.0.0\",\"minCoreVersion\":\"\","
                + "\"apiVersion\":2,\"url\":\"" + GH + PluginFolder.jarFileName("fresh") + "\",\"sha256\":\"" + sha
                + "\",\"size\":" + bytes.length + "}]}";
        List<URI> requested = new ArrayList<>();
        PluginUpdateSync sync = TestPluginSync.cloud(folder,
                uri -> {
                    requested.add(uri);
                    return manifest;
                },
                uri -> {
                    requested.add(uri);
                    return new ByteArrayInputStream(bytes);
                },
                s -> { }, CLOUD + "/");

        assertTrue(sync.viaCloud());
        assertEquals(CLOUD + PluginUpdateSync.CLOUD_MANIFEST_PATH, sync.cloudManifestUrl());
        PluginUpdateSync.Report report = sync.run(sync.cloudManifestUrl(), "4.5.0");
        assertNull(report.error);
        assertEquals(List.of("fresh v1.0.0"), report.updated());
        assertEquals(2, requested.size());
        for (URI uri : requested) {
            assertTrue(uri.toString(), uri.toString().startsWith(CLOUD + "/api/client-update/"));
            assertFalse(ClientUpdatePolicy.isAllowedGithubHost(uri.getHost()));
        }
        assertEquals(CLOUD + PluginUpdateSync.CLOUD_PLUGIN_PATH_PREFIX + PluginFolder.jarFileName("fresh"),
                requested.get(1).toString());
    }

    @Test
    public void cloudSyncRefusesGithubManifestUrl() {
        PluginFolder folder = new PluginFolder(tmp.getRoot().toPath().resolve("plugins"), s -> { });
        PluginUpdateSync sync = TestPluginSync.cloud(folder,
                uri -> {
                    fail("不應連線：" + uri);
                    return "";
                },
                uri -> {
                    throw new IOException("不應下載");
                },
                s -> { }, CLOUD);
        try {
            sync.fetchManifest(GH + "plugins.json");
            fail("走雲端時不能直接抓 GitHub 清單");
        } catch (IOException expected) {
            // ok
        } catch (InterruptedException e) {
            fail();
        }
    }

    @Test
    public void githubSyncStaysDirect() {
        PluginFolder folder = new PluginFolder(tmp.getRoot().toPath().resolve("plugins"), s -> { });
        PluginUpdateSync sync = new PluginUpdateSync(folder, s -> { });
        assertFalse(sync.viaCloud());
        assertNull(sync.cloudManifestUrl());
    }
}
