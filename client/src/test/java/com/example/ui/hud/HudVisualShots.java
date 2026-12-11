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

    /** #1728 「工具」頁依分類分區（工具／社群／遊戲）的固定截圖；固定項目與尺寸，不連網。 */
    public static BufferedImage tools(int w, int h) throws Exception {
        BufferedImage[] out = new BufferedImage[1];
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            ToolsLauncherPanel panel = new ToolsLauncherPanel();
            panel.setItems(java.util.List.of(
                    new AnimeShell.ExtraNavItem("schedule", "定時工作", "定時開啟指定網址，可立即測試", "plugin", 1),
                    new AnimeShell.ExtraNavItem("pdf-tagger", "PDF 標籤", "幫 PDF 表單標 AcroForm 欄位", "plugin", 2),
                    new AnimeShell.ExtraNavItem("quote", "行情", "查看自選股與匯率報價", "plugin", 3),
                    new AnimeShell.ExtraNavItem("peer-transfer", "好友與傳檔", "查看在線裝置、傳訊息、傳檔案", "plugin", 4),
                    new AnimeShell.ExtraNavItem("bbs", "BBS 終端機", "連線到 BBS 站台", "plugin", 5),
                    new AnimeShell.ExtraNavItem("classicgames", "重裝武力", "經典第一人稱射擊", "plugin", 6)),
                    item -> { });
            panel.setSize(w, h);
            layoutAll(panel);
            layoutAll(panel);
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = img.createGraphics();
            panel.paint(g);
            g.dispose();
            out[0] = img;
        });
        return out[0];
    }

    private static void layoutAll(java.awt.Container c) {
        c.doLayout();
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof java.awt.Container) {
                layoutAll((java.awt.Container) k);
            }
        }
    }
}
