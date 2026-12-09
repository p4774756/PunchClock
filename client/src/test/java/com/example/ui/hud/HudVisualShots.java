package com.example.ui.hud;

import javax.swing.JTabbedPane;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/** #1618 給 {@code com.example.ui.VisualShotsTest} 用：固定一張插圖的首頁畫面（套件內的測試掛勾在這裡）。 */
public final class HudVisualShots {

    private HudVisualShots() {
    }

    /** 必須在 EDT 以外呼叫也可以：內部自己切到 EDT。 */
    public static BufferedImage home(Path seed, Path libDir, int w, int h) throws Exception {
        Files.copy(seed, libDir.resolve("home.jpg"));
        var lib = HomeIllustrationTestLibs.from(libDir);
        BufferedImage[] out = new BufferedImage[1];
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = new AnimeShell(null, new JTabbedPane());
            shell.setSize(w, h);
            shell.showHome();
            shell.configureHomeIllustrations(lib, false);
            shell.awaitHomeAlbumForTests();
            shell.settleHomeAlbumForTests();
            shell.doLayout();
            out[0] = shell.paintHomeFrameForTests();
        });
        return out[0];
    }
}
