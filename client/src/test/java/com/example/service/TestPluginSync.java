package com.example.service;

import com.example.plugin.PluginFolder;
import com.example.plugin.PluginUpdater;

import java.util.function.Consumer;

/** 測試用：不連網的外掛同步（取清單與下載都由測試提供）。 */
public final class TestPluginSync {

    private TestPluginSync() {
    }

    public static PluginUpdateSync create(PluginFolder folder, PluginUpdateSync.TextFetcher fetcher,
                                          PluginUpdater.Downloader downloader, Consumer<String> log) {
        return new PluginUpdateSync(folder, fetcher, downloader, log);
    }
}
