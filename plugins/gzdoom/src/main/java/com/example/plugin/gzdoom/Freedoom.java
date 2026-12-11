package com.example.plugin.gzdoom;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 免費開源的 Freedoom（#1727）：下載官方 Release 的 {@code freedoom-0.13.0.zip}（約 23 MB），只取出
 * {@code freedoom1.wad}（第一部）與 {@code freedoom2.wad}（第二部）放進 {@code iwads/}，不用先買遊戲就能玩。
 * 取消時清掉下載到一半的檔案。
 */
final class Freedoom {

    static final String VERSION = "0.13.0";
    static final String ZIP_NAME = "freedoom-" + VERSION + ".zip";
    static final String URL = "https://github.com/freedoom/freedoom/releases/download/v" + VERSION + "/" + ZIP_NAME;
    static final long SIZE = 24143781L;
    static final Set<String> FILES = Set.of("freedoom1.wad", "freedoom2.wad");

    private Freedoom() {
    }

    /** 下載並放進 {@code iwadDir}，回傳取出的 WAD（第一部在前）。 */
    static List<Path> download(Path home, Path iwadDir, Net net, Net.Progress progress, Cancel cancel)
            throws IOException {
        Cancel c = cancel == null ? Cancel.none() : cancel;
        Path downloads = home.resolve(EngineInstaller.DOWNLOADS_DIR);
        Path zip = downloads.resolve(ZIP_NAME);
        Path staging = home.resolve("freedoom.new");
        try {
            net.download(URL, zip, progress, c);
            c.check();
            Archives.deleteTree(staging);
            Archives.unzip(zip, staging, FILES);
            c.check();
            List<Path> out = new ArrayList<>();
            Files.createDirectories(iwadDir);
            for (String name : new String[] {"freedoom1.wad", "freedoom2.wad"}) {
                Path f = staging.resolve(name);
                if (!Iwads.isIwad(f)) {
                    continue;
                }
                Path target = iwadDir.resolve(name);
                Files.move(f, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                out.add(target);
            }
            if (out.isEmpty()) {
                throw new IOException("Freedoom 壓縮檔裡找不到 freedoom1.wad／freedoom2.wad");
            }
            return out;
        } finally {
            Files.deleteIfExists(zip);
            Files.deleteIfExists(Net.partFile(zip));
            Archives.deleteTree(staging);
            EngineInstaller.deleteIfEmpty(downloads);
        }
    }
}
