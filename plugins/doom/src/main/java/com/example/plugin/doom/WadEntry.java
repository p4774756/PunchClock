package com.example.plugin.doom;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/** 掃描到的 Doom WAD 檔案（IWAD 主遊戲檔或 PWAD 擴充檔）。 */
public final class WadEntry {

    public enum WadType {
        IWAD,
        PWAD
    }

    private final Path path;
    private final WadType type;
    private final String displayName;
    private final String fileName;
    private final long sizeBytes;
    private final int sortPriority;

    public WadEntry(Path path, WadType type, String displayName, long sizeBytes, int sortPriority) {
        this.path = Objects.requireNonNull(path, "path");
        this.type = Objects.requireNonNull(type, "type");
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        this.fileName = path.getFileName() != null ? path.getFileName().toString() : path.toString();
        this.sizeBytes = Math.max(0L, sizeBytes);
        this.sortPriority = sortPriority;
    }

    public Path path() {
        return path;
    }

    public WadType type() {
        return type;
    }

    public String displayName() {
        return displayName;
    }

    public String fileName() {
        return fileName;
    }

    public long sizeBytes() {
        return sizeBytes;
    }

    public int sortPriority() {
        return sortPriority;
    }

    public String formattedSize() {
        if (sizeBytes < 1024L) {
            return sizeBytes + " B";
        }
        if (sizeBytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f KB", sizeBytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", sizeBytes / (1024.0 * 1024.0));
    }

    @Override
    public String toString() {
        return displayName + " (" + fileName + ")";
    }
}
