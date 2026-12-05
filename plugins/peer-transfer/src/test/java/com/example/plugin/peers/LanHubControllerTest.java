package com.example.plugin.peers;

import com.example.service.ConfigPersistenceService;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class LanHubControllerTest {

    @Test
    public void statusTextIsQuietAndShort() {
        assertEquals("未啟動", LanHubController.statusText(false, null, 0, 0));
        assertEquals("執行中 · 192.168.1.20:17380 · 3 位同事",
                LanHubController.statusText(true, "192.168.1.20", 17380, 3));
    }

    @Test
    public void lanHubIsOffByDefault() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        assertFalse(config.lanHubEnabled);
        assertEquals(17380, config.lanHubPort);
        assertEquals("", config.lanHubToken);
    }
}
