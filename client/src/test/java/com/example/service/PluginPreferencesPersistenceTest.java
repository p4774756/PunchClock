package com.example.service;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 「設定 → 外掛」停用清單寫進 config.json 後，重開程式讀得回來。 */
public class PluginPreferencesPersistenceTest {

    private Path tempDir;
    private Path configFile;
    private ConfigPersistenceService service;

    @Before
    public void setUp() throws Exception {
        tempDir = Files.createTempDirectory("punchclock-plugin-prefs-test");
        configFile = tempDir.resolve("config.json");
        service = new ConfigPersistenceService(configFile);
    }

    @After
    public void tearDown() throws Exception {
        Files.deleteIfExists(configFile);
        Files.deleteIfExists(tempDir);
    }

    @Test
    public void defaultsToNothingDisabled() {
        ConfigPersistenceService.CloudConfig config = service.loadConfig(null);
        assertNotNull(config.disabledPlugins);
        assertTrue(config.disabledPlugins.isEmpty());
    }

    @Test
    public void roundTripsDisabledPluginIds() {
        ConfigPersistenceService.CloudConfig config = service.loadConfig(null);
        config.disabledPlugins = new ArrayList<>(Arrays.asList("taiwan-id", "schedule"));
        service.saveConfig(config, null);

        ConfigPersistenceService reopened = new ConfigPersistenceService(configFile);
        assertEquals(Arrays.asList("schedule", "taiwan-id"), reopened.loadConfig(null).disabledPlugins);
    }

    @Test
    public void reEnablingEverythingPersistsAnEmptyList() {
        ConfigPersistenceService.CloudConfig config = service.loadConfig(null);
        config.disabledPlugins = new ArrayList<>(Arrays.asList("taiwan-id"));
        service.saveConfig(config, null);
        config.disabledPlugins = new ArrayList<>();
        service.saveConfig(config, null);
        assertTrue(new ConfigPersistenceService(configFile).loadConfig(null).disabledPlugins.isEmpty());
    }

    @Test
    public void oldConfigWithoutTheFieldLoadsAsAllEnabled() throws Exception {
        Files.writeString(configFile, "{\"serverUrl\":\"http://localhost:3000\",\"clientId\":\"x\"}");
        ConfigPersistenceService.CloudConfig config = service.loadConfig(null);
        assertNotNull(config.disabledPlugins);
        assertTrue(config.disabledPlugins.isEmpty());
        assertEquals("x", config.clientId);
    }

    @Test
    public void nullBlankAndDuplicateEntriesAreCleaned() throws Exception {
        Files.writeString(configFile,
                "{\"disabledPlugins\":[\"taiwan-id\",\"\",\"  \",null,\"taiwan-id\",\" peer-transfer \"]}");
        List<String> ids = service.loadConfig(null).disabledPlugins;
        assertEquals(Arrays.asList("peer-transfer", "taiwan-id"), ids);

        Files.writeString(configFile, "{\"disabledPlugins\":null}");
        assertTrue(service.loadConfig(null).disabledPlugins.isEmpty());
    }

    @Test
    public void savingDisabledPluginsKeepsOtherSettings() {
        ConfigPersistenceService.CloudConfig config = service.loadConfig(null);
        config.dockIconSwimsuit = true;
        config.disabledPlugins = new ArrayList<>(Arrays.asList("taiwan-id"));
        service.saveConfig(config, null);
        ConfigPersistenceService.CloudConfig loaded = new ConfigPersistenceService(configFile).loadConfig(null);
        assertTrue(loaded.dockIconSwimsuit);
        assertEquals(Arrays.asList("taiwan-id"), loaded.disabledPlugins);
    }
}
