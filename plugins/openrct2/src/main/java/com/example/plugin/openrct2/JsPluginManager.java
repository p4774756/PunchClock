package com.example.plugin.openrct2;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * OpenRCT2 JS 外掛腳本（{@code .js} / {@code .js.disabled}）掃描與安全啟用／停用切換。
 */
public final class JsPluginManager {

    public static final String ENABLED_SUFFIX = ".js";
    public static final String DISABLED_SUFFIX = ".js.disabled";

    public static final class JsPluginEntry {
        private final String displayName;
        private final String fileName;
        private final Path path;
        private final boolean enabled;
        private final long sizeBytes;

        public JsPluginEntry(String displayName, String fileName, Path path, boolean enabled, long sizeBytes) {
            this.displayName = Objects.requireNonNull(displayName, "displayName");
            this.fileName = Objects.requireNonNull(fileName, "fileName");
            this.path = Objects.requireNonNull(path, "path");
            this.enabled = enabled;
            this.sizeBytes = sizeBytes;
        }

        public String displayName() {
            return displayName;
        }

        public String fileName() {
            return fileName;
        }

        public Path path() {
            return path;
        }

        public boolean enabled() {
            return enabled;
        }

        public long sizeBytes() {
            return sizeBytes;
        }

        public String formattedSize() {
            return ParkSaveManager.formatFileSize(sizeBytes);
        }
    }

    private JsPluginManager() {
    }

    public static List<JsPluginEntry> listPlugins(Path pluginDir) throws IOException {
        List<JsPluginEntry> out = new ArrayList<>();
        if (pluginDir == null || !Files.isDirectory(pluginDir)) {
            return out;
        }
        try (Stream<Path> s = Files.list(pluginDir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (!Files.isRegularFile(p)) {
                    continue;
                }
                String name = p.getFileName().toString();
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.endsWith(DISABLED_SUFFIX)) {
                    String display = name.substring(0, name.length() - ".disabled".length());
                    out.add(new JsPluginEntry(display, name, p, false, Files.size(p)));
                } else if (lower.endsWith(ENABLED_SUFFIX)) {
                    out.add(new JsPluginEntry(name, name, p, true, Files.size(p)));
                }
            }
        }
        out.sort(Comparator.comparing(JsPluginEntry::displayName, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /**
     * 安全切換 {@code .js} 與 {@code .js.disabled}：若目標檔名已存在則拒絕覆寫，避免遺失檔案。
     */
    public static Path setEnabled(Path pluginFile, boolean enable) throws IOException {
        if (pluginFile == null || !Files.isRegularFile(pluginFile)) {
            throw new IOException("找不到 JS 插件檔案：" + pluginFile);
        }
        String name = pluginFile.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        Path parent = pluginFile.getParent();
        if (parent == null) {
            throw new IOException("無法取得插件所在目錄：" + pluginFile);
        }

        if (enable) {
            if (lower.endsWith(ENABLED_SUFFIX)) {
                return pluginFile;
            }
            if (!lower.endsWith(DISABLED_SUFFIX)) {
                throw new IOException("不支援的插件檔名格式：" + name);
            }
            String targetName = name.substring(0, name.length() - ".disabled".length());
            Path target = parent.resolve(targetName);
            if (Files.exists(target)) {
                throw new IOException("目標檔案已存在，無法啟用（避免覆寫）：" + targetName);
            }
            return Files.move(pluginFile, target);
        } else {
            if (lower.endsWith(DISABLED_SUFFIX)) {
                return pluginFile;
            }
            if (!lower.endsWith(ENABLED_SUFFIX)) {
                throw new IOException("不支援的插件檔名格式：" + name);
            }
            String targetName = name + ".disabled";
            Path target = parent.resolve(targetName);
            if (Files.exists(target)) {
                throw new IOException("目標檔案已存在，無法停用（避免覆寫）：" + targetName);
            }
            return Files.move(pluginFile, target);
        }
    }

    public static Path toggle(JsPluginEntry entry) throws IOException {
        Objects.requireNonNull(entry, "entry");
        return setEnabled(entry.path(), !entry.enabled());
    }
}
