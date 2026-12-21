package com.example.service;

import org.junit.Test;

import static org.junit.Assert.assertSame;

public class PluginUpdateSyncSharedClientTest {

    @Test
    public void pluginUpdateChecksReuseOneHttpClient() {
        assertSame(PluginUpdateSync.sharedHttpClientForTests(), PluginUpdateSync.sharedHttpClientForTests());
    }
}
