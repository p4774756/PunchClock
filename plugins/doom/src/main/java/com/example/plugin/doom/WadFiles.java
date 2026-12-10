package com.example.plugin.doom;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** WAD 檔判斷與外掛資料夾裡的位置（#1644）。 */
final class WadFiles {

    enum Kind { IWAD, PWAD, INVALID }

    static final String FREEDOOM_FILE = "freedoom1.wad";

    private WadFiles() {
    }

    /** 依檔頭判斷：IWAD 才能單獨開始遊戲；PWAD 是追加關卡，要搭配 IWAD。 */
    static Kind kind(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return Kind.INVALID;
        }
        byte[] head = new byte[12];
        try (InputStream in = Files.newInputStream(file)) {
            int n = in.readNBytes(head, 0, head.length);
            if (n < 12) {
                return Kind.INVALID;
            }
        } catch (IOException e) {
            return Kind.INVALID;
        }
        String magic = new String(head, 0, 4, java.nio.charset.StandardCharsets.US_ASCII);
        if ("IWAD".equals(magic)) {
            return Kind.IWAD;
        }
        if ("PWAD".equals(magic)) {
            return Kind.PWAD;
        }
        return Kind.INVALID;
    }

    static Path wadDir(Path dataDir) {
        return dataDir.resolve("wads");
    }

    static Path freedoom(Path dataDir) {
        return wadDir(dataDir).resolve(FREEDOOM_FILE);
    }

    /** 引擎的設定檔、存檔、tranmap.dat 都寫在這裡。 */
    static Path engineDir(Path dataDir) {
        return dataDir.resolve("engine");
    }
}
