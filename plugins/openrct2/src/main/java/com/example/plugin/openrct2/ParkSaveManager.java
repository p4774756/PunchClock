package com.example.plugin.openrct2;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * 樂園存檔（{@code .park}、{@code .sv6}）掃描與時間戳記備份。
 */
public final class ParkSaveManager {

    public static final String BACKUPS_DIR_NAME = "backups";
    private static final DateTimeFormatter BACKUP_TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

    public static final class ParkSaveEntry {
        private final String fileName;
        private final Path path;
        private final long sizeBytes;
        private final long lastModifiedMillis;

        public ParkSaveEntry(String fileName, Path path, long sizeBytes, long lastModifiedMillis) {
            this.fileName = Objects.requireNonNull(fileName, "fileName");
            this.path = Objects.requireNonNull(path, "path");
            this.sizeBytes = sizeBytes;
            this.lastModifiedMillis = lastModifiedMillis;
        }

        public String fileName() {
            return fileName;
        }

        public Path path() {
            return path;
        }

        public long sizeBytes() {
            return sizeBytes;
        }

        public long lastModifiedMillis() {
            return lastModifiedMillis;
        }

        public String formattedSize() {
            return formatFileSize(sizeBytes);
        }

        public String formattedModified(ZoneId zone) {
            return DISPLAY_TIME.format(Instant.ofEpochMilli(lastModifiedMillis).atZone(zone));
        }
    }

    private ParkSaveManager() {
    }

    public static boolean isParkSaveFileName(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".park") || lower.endsWith(".sv6");
    }

    /** 列出 {@code saveDir} 下的 {@code .park} 與 {@code .sv6} 存檔（依修改時間由新到舊排序）。 */
    public static List<ParkSaveEntry> listSaves(Path saveDir) throws IOException {
        List<ParkSaveEntry> out = new ArrayList<>();
        if (saveDir == null || !Files.isDirectory(saveDir)) {
            return out;
        }
        try (Stream<Path> s = Files.list(saveDir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (!Files.isRegularFile(p)) {
                    continue;
                }
                String name = p.getFileName().toString();
                if (!isParkSaveFileName(name)) {
                    continue;
                }
                long size = Files.size(p);
                long modified = Files.getLastModifiedTime(p).toMillis();
                out.add(new ParkSaveEntry(name, p, size, modified));
            }
        }
        out.sort(Comparator.comparingLong(ParkSaveEntry::lastModifiedMillis).reversed()
                .thenComparing(ParkSaveEntry::fileName, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /**
     * 將指定存檔備份到 {@code saveDir/backups/}，檔名附上時間戳記且不覆蓋既有備份。
     */
    public static Path backupSave(Path saveFile, Path saveDir, Instant now, ZoneId zone) throws IOException {
        if (saveFile == null || !Files.isRegularFile(saveFile)) {
            throw new IOException("找不到存檔檔案：" + saveFile);
        }
        Path baseDir = saveDir != null ? saveDir : saveFile.getParent();
        if (baseDir == null) {
            throw new IOException("無法決定備份目錄");
        }
        Path backupsDir = baseDir.resolve(BACKUPS_DIR_NAME);
        Files.createDirectories(backupsDir);

        String name = saveFile.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        String stamp = BACKUP_TS.format((now != null ? now : Instant.now()).atZone(zone != null ? zone : ZoneId.systemDefault()));

        Path target = backupsDir.resolve(stem + "-" + stamp + ext);
        int seq = 1;
        while (Files.exists(target)) {
            target = backupsDir.resolve(stem + "-" + stamp + "-" + seq + ext);
            seq++;
        }
        Files.copy(saveFile, target, StandardCopyOption.COPY_ATTRIBUTES);
        return target;
    }

    static String formatFileSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.ROOT, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        return String.format(Locale.ROOT, "%.2f MB", mb);
    }
}
