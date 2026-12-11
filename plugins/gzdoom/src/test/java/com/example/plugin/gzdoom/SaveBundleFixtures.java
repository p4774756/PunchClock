package com.example.plugin.gzdoom;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class SaveBundleFixtures {

    private SaveBundleFixtures() {
    }

    /** 兩個 GZDoom 存檔打包成的雲端 zip。 */
    static byte[] twoSaves() throws IOException {
        Path dir = Files.createTempDirectory("gz-saves");
        try {
            Files.write(dir.resolve("save00.zds"), new byte[] {1, 2, 3});
            Files.write(dir.resolve("auto0.zds"), new byte[] {4});
            return SaveBundle.bundle(dir, Launch::isSaveFile);
        } finally {
            Archives.deleteTree(dir);
        }
    }
}
