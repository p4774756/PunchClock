package com.example.service;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1751 背景寫設定檔：比較舊的快照不會蓋掉之後寫入的新設定。 */
public class ConfigSnapshotWriteTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void staleSnapshotDoesNotOverwriteNewerSave() throws Exception {
        Path file = tmp.getRoot().toPath().resolve("config.json");
        ConfigPersistenceService service = new ConfigPersistenceService(file);
        ConfigPersistenceService.CloudConfig config = service.loadConfig(null);
        config.serverUrl = "https://old.example";
        ConfigPersistenceService.Snapshot stale = service.snapshot(config);
        assertTrue("擷取快照不碰磁碟", !Files.exists(file));
        config.serverUrl = "https://new.example";
        service.saveConfig(config, null);
        service.write(stale, null);
        assertEquals("https://new.example", service.loadConfig(null).serverUrl);
    }

    @Test
    public void snapshotWrittenLaterInBackgroundLands() throws Exception {
        Path file = tmp.getRoot().toPath().resolve("config.json");
        ConfigPersistenceService service = new ConfigPersistenceService(file);
        ConfigPersistenceService.CloudConfig config = service.loadConfig(null);
        config.serverUrl = "https://bg.example";
        ConfigPersistenceService.Snapshot snap = service.snapshot(config);
        Thread t = new Thread(() -> service.write(snap, null));
        t.start();
        t.join();
        assertEquals("https://bg.example", service.loadConfig(null).serverUrl);
    }
}
