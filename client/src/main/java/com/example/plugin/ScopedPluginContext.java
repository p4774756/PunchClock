package com.example.plugin;

import java.awt.Window;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 每個外掛自己的 {@link PluginContext}（#1581）：v1～v4 的方法照舊轉給主程式，
 * v5 的資料夾、設定、背景工作、主題監聽都只屬於這個外掛，外掛停止時 {@link #close()} 一次收乾淨。
 */
final class ScopedPluginContext implements PluginContext {

    private final PluginContext base;
    private final String pluginId;
    private final PluginHostServices services;
    private final PluginBackground.Scope tasks;
    private final List<Consumer<PluginTheme>> listeners = new CopyOnWriteArrayList<>();
    private PluginSettings settings;

    ScopedPluginContext(PluginContext base, String pluginId, PluginHostServices services) {
        this.base = Objects.requireNonNull(base, "base");
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.services = Objects.requireNonNull(services, "services");
        this.tasks = services.background().scope(pluginId);
    }

    String pluginId() {
        return pluginId;
    }

    @Override
    public Window owner() {
        return base.owner();
    }

    @Override
    public void log(String message) {
        base.log(message);
    }

    @Override
    public void showTab(String tabId) {
        base.showTab(tabId);
    }

    @Override
    public void showCloudSettings() {
        base.showCloudSettings();
    }

    @Override
    public String cloudServerUrl() {
        return base.cloudServerUrl();
    }

    @Override
    public CloudSaves cloudSaves() {
        return base.cloudSaves();
    }

    @Override
    public CloudGames cloudGames() {
        return base.cloudGames();
    }

    /** 外掛 id 只允許小寫英數與 {@code - _ .}（{@link SysHelperPlugin#id()}），其他字元換成底線，避免跳出資料夾。 */
    static String safeDirName(String id) {
        String s = id.trim().replaceAll("[^A-Za-z0-9._-]", "_");
        if (s.isEmpty() || s.chars().allMatch(c -> c == '.')) {
            return "_";
        }
        return s;
    }

    @Override
    public Path dataDir() {
        Path dir = services.dataRoot().resolve(safeDirName(pluginId));
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException("無法建立外掛資料夾 " + dir, e);
        }
        return dir;
    }

    @Override
    public synchronized PluginSettings settings() {
        if (settings == null) {
            settings = PluginSettings.inDir(dataDir());
        }
        return settings;
    }

    @Override
    public <T> BackgroundTask runInBackground(Callable<T> work, Consumer<? super T> onDone,
                                              Consumer<? super Throwable> onError) {
        return tasks.submit(work, onDone, onError);
    }

    @Override
    public PluginTheme theme() {
        return services.themes().current();
    }

    @Override
    public void addThemeListener(Consumer<PluginTheme> listener) {
        if (listener != null) {
            listeners.add(listener);
            services.themes().addListener(listener);
        }
    }

    @Override
    public void removeThemeListener(Consumer<PluginTheme> listener) {
        listeners.remove(listener);
        services.themes().removeListener(listener);
    }

    /** 外掛停止：取消它還沒做完的背景工作、拿掉它的主題監聽器。 */
    void close() {
        tasks.cancelAll();
        for (Consumer<PluginTheme> l : listeners) {
            services.themes().removeListener(l);
        }
        listeners.clear();
    }

    int pendingTasksForTest() {
        return tasks.pendingCount();
    }
}
