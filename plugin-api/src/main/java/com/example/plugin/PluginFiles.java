package com.example.plugin;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/** 外掛資料檔工具（#1581，外掛 API v5）。 */
public final class PluginFiles {

    private PluginFiles() {
    }

    /**
     * 把舊位置的檔案（或資料夾）接到新位置：新位置還沒有、舊位置有，才「複製」過去，
     * 舊檔原樣保留（使用者退回舊版外掛時照樣讀得到，資料不會因為搬家而消失）。
     *
     * <p>複製先寫到新位置旁邊的暫存名稱再改名，中途失敗不會留下半個檔案。
     *
     * @return 是否真的複製了
     */
    public static boolean adoptLegacy(Path legacy, Path target) throws IOException {
        Objects.requireNonNull(legacy, "legacy");
        Objects.requireNonNull(target, "target");
        if (Files.exists(target) || !Files.exists(legacy)) {
            return false;
        }
        Path parent = target.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Path tmp = parent.resolve("." + target.getFileName() + ".adopting");
        deleteTree(tmp);
        try {
            if (Files.isDirectory(legacy)) {
                copyTree(legacy, tmp);
            } else {
                Files.copy(legacy, tmp, StandardCopyOption.COPY_ATTRIBUTES);
            }
            PluginSettings.moveAtomically(tmp, target);
            return true;
        } finally {
            deleteTree(tmp);
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            try (java.util.stream.Stream<Path> s = Files.list(p)) {
                for (Path c : (Iterable<Path>) s::iterator) {
                    deleteTree(c);
                }
            }
        }
        Files.deleteIfExists(p);
    }
}
