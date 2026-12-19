package com.example.plugin.dosbox;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 啟動器清單中的一個 DOS 遊戲資料夾項目。
 */
public final class DosGameEntry {
    private final Path directory;
    private final String displayName;
    private final DosGamePreset preset;
    private final List<DosboxConfigHelper.LaunchOption> launchOptions;
    private final DosDemoCatalog.Demo builtInDemo;

    public DosGameEntry(Path directory,
                        String displayName,
                        DosGamePreset preset,
                        List<DosboxConfigHelper.LaunchOption> launchOptions) {
        this(directory, displayName, preset, launchOptions, null);
    }

    public DosGameEntry(Path directory,
                        String displayName,
                        DosGamePreset preset,
                        List<DosboxConfigHelper.LaunchOption> launchOptions,
                        DosDemoCatalog.Demo builtInDemo) {
        this.builtInDemo = builtInDemo;
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.preset = preset != null ? preset : DosGamePreset.GENERIC;
        this.displayName = (displayName != null && !displayName.trim().isEmpty())
                ? displayName.trim()
                : defaultDisplayName(this.directory, this.preset);
        this.launchOptions = launchOptions != null
                ? Collections.unmodifiableList(launchOptions)
                : Collections.emptyList();
    }

    public static DosGameEntry fromDirectory(Path directory) {
        Path normalized = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        DosGamePreset preset = DosGamePreset.detect(normalized);
        List<DosboxConfigHelper.LaunchOption> options = DosboxConfigHelper.discoverLaunchOptions(normalized, preset);
        return new DosGameEntry(normalized, defaultDisplayName(normalized, preset), preset, options);
    }

    private static String defaultDisplayName(Path dir, DosGamePreset preset) {
        if (preset != DosGamePreset.GENERIC) {
            return preset.displayName();
        }
        Path fn = dir.getFileName();
        return fn != null ? fn.toString() : dir.toString();
    }

    /** 內建免費試玩項目；使用者自行加入的資料夾為 null。 */
    public DosDemoCatalog.Demo builtInDemo() {
        return builtInDemo;
    }

    public boolean isBuiltInDemo() {
        return builtInDemo != null;
    }

    public Path directory() {
        return directory;
    }

    public String displayName() {
        return displayName;
    }

    public DosGamePreset preset() {
        return preset;
    }

    public List<DosboxConfigHelper.LaunchOption> launchOptions() {
        return launchOptions;
    }

    public String defaultLaunchSummary() {
        if (launchOptions.isEmpty()) {
            return "未偵測到可執行檔";
        }
        return launchOptions.get(0).label();
    }
}
