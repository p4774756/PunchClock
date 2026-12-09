package com.example.plugin;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 核心提供給外掛 API v5 的共用服務（#1581）：外掛資料夾的根目錄、背景工作執行器、主題通知中心。
 * {@link PluginManager} 拿它為每個外掛包一層 {@link ScopedPluginContext}。
 */
public final class PluginHostServices {

    /** 資料夾名稱：與 {@code plugins/}（外掛 jar）同一層。 */
    public static final String DATA_DIR_NAME = "plugins-data";

    private final Path dataRoot;
    private final PluginBackground background;
    private final PluginThemeHub themes;
    private final Consumer<String> log;

    public PluginHostServices(Path dataRoot, PluginBackground background, PluginThemeHub themes, Consumer<String> log) {
        this.dataRoot = Objects.requireNonNull(dataRoot, "dataRoot");
        this.background = Objects.requireNonNull(background, "background");
        this.themes = Objects.requireNonNull(themes, "themes");
        this.log = log == null ? s -> { } : log;
    }

    /** 正式環境：{@code ~/.punchclock/plugins-data/}（外掛資料夾被改到別處時，跟著放在它旁邊）。 */
    public static Path defaultDataRoot() {
        Path plugins = PluginFolder.defaultDir().toAbsolutePath();
        Path parent = plugins.getParent();
        return parent == null ? plugins.resolve(DATA_DIR_NAME) : parent.resolve(DATA_DIR_NAME);
    }

    public Path dataRoot() {
        return dataRoot;
    }

    public PluginBackground background() {
        return background;
    }

    public PluginThemeHub themes() {
        return themes;
    }

    Consumer<String> log() {
        return log;
    }

    /** App 關閉時：停掉所有背景工作。 */
    public void shutdown() {
        background.shutdown();
    }
}
