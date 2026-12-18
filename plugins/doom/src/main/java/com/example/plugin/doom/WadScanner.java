package com.example.plugin.doom;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 掃描本機或 GOG 解壓資料夾內的 Doom WAD 檔案，並透過檔案前 4 位元組標頭（IWAD／PWAD）分類。
 */
public final class WadScanner {

    public static final int MAX_SCAN_DEPTH = 5;

    public static final class ScanResult {
        private final List<WadEntry> iwads;
        private final List<WadEntry> pwads;

        public ScanResult(List<WadEntry> iwads, List<WadEntry> pwads) {
            this.iwads = Collections.unmodifiableList(iwads);
            this.pwads = Collections.unmodifiableList(pwads);
        }

        public List<WadEntry> iwads() {
            return iwads;
        }

        public List<WadEntry> pwads() {
            return pwads;
        }

        public boolean isEmpty() {
            return iwads.isEmpty() && pwads.isEmpty();
        }
    }

    private WadScanner() {
    }

    public static ScanResult scan(Path source) {
        if (source == null || !Files.exists(source)) {
            return new ScanResult(Collections.emptyList(), Collections.emptyList());
        }
        List<WadEntry> iwads = new ArrayList<>();
        List<WadEntry> pwads = new ArrayList<>();
        Set<Path> seen = new HashSet<>();

        if (Files.isRegularFile(source)) {
            WadEntry entry = inspectFile(source);
            if (entry != null) {
                if (entry.type() == WadEntry.WadType.IWAD) {
                    iwads.add(entry);
                } else {
                    pwads.add(entry);
                }
            }
        } else if (Files.isDirectory(source)) {
            try {
                Files.walkFileTree(source, EnumSet.noneOf(FileVisitOption.class), MAX_SCAN_DEPTH,
                        new SimpleFileVisitor<Path>() {
                            @Override
                            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                                if (!attrs.isRegularFile() || !isWadFileName(file)) {
                                    return FileVisitResult.CONTINUE;
                                }
                                Path key = canonicalKey(file);
                                if (!seen.add(key)) {
                                    return FileVisitResult.CONTINUE;
                                }
                                WadEntry entry = inspectFile(file);
                                if (entry != null) {
                                    if (entry.type() == WadEntry.WadType.IWAD) {
                                        iwads.add(entry);
                                    } else {
                                        pwads.add(entry);
                                    }
                                }
                                return FileVisitResult.CONTINUE;
                            }

                            @Override
                            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                                return FileVisitResult.CONTINUE;
                            }
                        });
            } catch (IOException ignored) {
            }
        }

        Comparator<WadEntry> order = Comparator
                .comparingInt(WadEntry::sortPriority)
                .thenComparing(e -> e.fileName().toLowerCase(Locale.ROOT))
                .thenComparing(e -> e.path().toString());
        iwads.sort(order);
        pwads.sort(order);
        return new ScanResult(iwads, pwads);
    }

    public static WadEntry inspectFile(Path file) {
        if (file == null || !Files.isRegularFile(file) || !isWadFileName(file)) {
            return null;
        }
        WadEntry.WadType type = readWadHeader(file);
        if (type == null) {
            return null;
        }
        long size = 0L;
        try {
            size = Files.size(file);
        } catch (IOException ignored) {
        }
        String fileName = file.getFileName() != null ? file.getFileName().toString() : file.toString();
        if (type == WadEntry.WadType.PWAD) {
            return new WadEntry(file.toAbsolutePath().normalize(), type, "PWAD 擴充：" + fileName, size, 100);
        }
        KnownIwad known = classifyKnownIwad(fileName);
        return new WadEntry(file.toAbsolutePath().normalize(), type, known.label, size, known.priority);
    }

    public static WadEntry.WadType readWadHeader(Path file) {
        byte[] magic = new byte[4];
        try (InputStream in = Files.newInputStream(file)) {
            int read = 0;
            while (read < 4) {
                int n = in.read(magic, read, 4 - read);
                if (n < 0) {
                    return null;
                }
                read += n;
            }
        } catch (IOException e) {
            return null;
        }
        String header = new String(magic, StandardCharsets.US_ASCII);
        if ("IWAD".equals(header)) {
            return WadEntry.WadType.IWAD;
        }
        if ("PWAD".equals(header)) {
            return WadEntry.WadType.PWAD;
        }
        return null;
    }

    static boolean isWadFileName(Path file) {
        Path name = file.getFileName();
        return name != null && name.toString().toLowerCase(Locale.ROOT).endsWith(".wad");
    }

    private static Path canonicalKey(Path file) {
        try {
            return file.toRealPath();
        } catch (IOException e) {
            return file.toAbsolutePath().normalize();
        }
    }

    private static final class KnownIwad {
        final String label;
        final int priority;

        KnownIwad(String label, int priority) {
            this.label = label;
            this.priority = priority;
        }
    }

    private static KnownIwad classifyKnownIwad(String fileName) {
        String upper = fileName.toUpperCase(Locale.ROOT);
        switch (upper) {
            case "DOOM.WAD":
                return new KnownIwad("DOOM (毀滅戰士 1)", 10);
            case "DOOMU.WAD":
                return new KnownIwad("The Ultimate DOOM (終極毀滅戰士)", 15);
            case "DOOM2.WAD":
                return new KnownIwad("DOOM II (毀滅戰士 2)", 20);
            case "DOOM2F.WAD":
                return new KnownIwad("DOOM II (毀滅戰士 2 法文版)", 22);
            case "TNT.WAD":
                return new KnownIwad("Final DOOM: TNT Evilution", 30);
            case "PLUTONIA.WAD":
                return new KnownIwad("Final DOOM: Plutonia Experiment", 35);
            case "DOOM1.WAD":
                return new KnownIwad("DOOM Shareware (試玩版)", 40);
            case "FREEDOOM1.WAD":
                return new KnownIwad("Freedoom: Phase 1", 50);
            case "FREEDOOM2.WAD":
                return new KnownIwad("Freedoom: Phase 2", 55);
            case "CHEX.WAD":
                return new KnownIwad("Chex Quest", 60);
            case "HACX.WAD":
                return new KnownIwad("HacX", 65);
            default:
                return new KnownIwad("自訂 IWAD (" + fileName + ")", 90);
        }
    }
}
