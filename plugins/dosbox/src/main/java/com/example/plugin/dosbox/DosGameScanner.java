package com.example.plugin.dosbox;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 掃描常見 GOG／本機遊戲路徑中的經典 DOS 遊戲資料夾。
 */
public final class DosGameScanner {

    static final int MAX_SCAN_DEPTH = 3;

    private DosGameScanner() {}

    /**
     * 取得作業系統常見的 GOG／DOS 遊戲預設安裝根目錄。
     */
    public static List<Path> defaultSearchRoots() {
        List<Path> roots = new ArrayList<>();
        String home = System.getProperty("user.home", "");
        if (!home.isEmpty()) {
            Path h = Paths.get(home);
            roots.add(h.resolve("GOG Games"));
            roots.add(h.resolve("Games"));
            roots.add(h.resolve("DOSGames"));
            roots.add(h.resolve("dosgames"));
            roots.add(h.resolve("Downloads"));
            roots.add(h.resolve("Documents").resolve("GOG Games"));
        }
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            roots.add(Paths.get("C:\\GOG Games"));
            roots.add(Paths.get("D:\\GOG Games"));
            roots.add(Paths.get("C:\\Program Files (x86)\\GOG Galaxy\\Games"));
        } else if (os.contains("mac")) {
            roots.add(Paths.get("/Applications"));
        }
        return roots;
    }

    /**
     * 掃描指定根目錄清單（最多 3 層），找出含已知經典遊戲預設或 GOG dosbox*.conf 的資料夾。
     */
    public static List<DosGameEntry> scanRoots(List<Path> roots) {
        Map<Path, DosGameEntry> found = new LinkedHashMap<>();
        if (roots == null) {
            return new ArrayList<>();
        }
        for (Path root : roots) {
            if (root == null || !Files.isDirectory(root)) {
                continue;
            }
            scanSingleRoot(root, found);
        }
        return new ArrayList<>(found.values());
    }

    private static void scanSingleRoot(Path root, Map<Path, DosGameEntry> found) {
        try {
            Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption.class), MAX_SCAN_DEPTH, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    Path fn = dir.getFileName();
                    if (fn != null) {
                        String name = fn.toString();
                        if (name.startsWith(".") || name.equalsIgnoreCase("node_modules")
                                || name.equalsIgnoreCase("Library")) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    }
                    DosGamePreset preset = DosGamePreset.detect(dir);
                    boolean hasGogConf = !DosboxConfigHelper.findDosboxConfFiles(dir).isEmpty();
                    if (preset != DosGamePreset.GENERIC || hasGogConf) {
                        DosGameEntry entry = DosGameEntry.fromDirectory(dir);
                        if (!entry.launchOptions().isEmpty()) {
                            found.putIfAbsent(entry.directory(), entry);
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
            // 略過無法存取的目錄
        }
    }
}
