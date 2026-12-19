package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import com.example.plugin.PluginTheme;
import com.example.ui.CompactShellPanels;
import com.example.ui.NightTheme;
import org.junit.Test;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.FontMetrics;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 經典 DOS 按鈕文字右邊被切掉的回歸測試。
 *
 * <p>主程式每次包裝外掛分頁都會先 tighten：把 EmptyBorder 左右內距縮到最多 4px。
 * 主程式膠囊按鈕的寬度依賴邊框內距，第二次包裝後就變窄，文字右邊被切。
 * 這裡模擬包裝兩次、三次，確認按鈕寬度仍至少是「文字寬＋左右各 12px」。
 */
public class DosboxButtonPaddingTest {

    private static final String[] LABELS = {
            "新增遊戲資料夾", "自動掃描 GOG／本機", "移除所選", "開始遊玩",
            "暫停", "繼續", "音效：關", "音效：關（靜音）", "音效：開", "停止 / 回選單"
    };

    private static DosboxPanel newPanel() throws Exception {
        return new DosboxPanel(PluginSettings.inDir(Files.createTempDirectory("dosbox-btn-settings")),
                Files.createTempDirectory("dosbox-btn-data"), PluginTheme.fromUIManager(), null);
    }

    private static List<JButton> buttons(Component root) {
        List<JButton> out = new ArrayList<>();
        if (root instanceof JButton && !((JButton) root).getText().isEmpty()
                && !((JButton) root).getText().equals("▾")) {
            out.add((JButton) root);
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                out.addAll(buttons(child));
            }
        }
        return out;
    }

    private static void assertWideEnough(DosboxPanel panel, String stage) {
        List<JButton> found = buttons(panel);
        assertEquals(stage + "：應有 7 顆按鈕", 7, found.size());
        for (JButton b : found) {
            assertTrue(stage + "：「" + b.getText() + "」應使用外掛自繪按鈕，實際 " + b.getUI().getClass().getName(),
                    b.getUI() instanceof DosPillButtonUI);
            assertEquals(stage + "：「" + b.getText() + "」應標記 candy.button，避免主程式改樣式",
                    Boolean.TRUE, b.getClientProperty(DosPillButtonUI.CANDY_BUTTON_MARK));
            FontMetrics fm = b.getFontMetrics(b.getFont());
            for (String label : labelsFor(b)) {
                String old = b.getText();
                b.setText(label);
                int need = fm.stringWidth(label) + DosPillButtonUI.PAD_X * 2;
                int pref = b.getPreferredSize().width;
                assertTrue(stage + "：「" + label + "」寬度 " + pref + " 小於文字加左右留白 " + need, pref >= need);
                assertTrue(stage + "：「" + label + "」最小寬度不足", b.getMinimumSize().width >= need);
                b.setText(old);
            }
        }
    }

    /** 會切換文字的按鈕也要檢查切換後的文字。 */
    private static List<String> labelsFor(JButton b) {
        List<String> list = new ArrayList<>();
        list.add(b.getText());
        if (b.getText().equals("暫停")) {
            list.add("繼續");
        } else if (b.getText().startsWith("音效")) {
            list.add("音效：關（靜音）");
            list.add("音效：開");
        }
        return list;
    }

    @Test
    public void buttonsKeepHorizontalPaddingAfterRepeatedHostWraps() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                NightTheme.installLook();
                DosboxPanel panel = newPanel();
                assertWideEnough(panel, "建立後");
                for (int i = 1; i <= 3; i++) {
                    CompactShellPanels.wrap(panel, true);
                    assertWideEnough(panel, "主程式包裝第 " + i + " 次後");
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void paintedTextStaysInsideButtonAfterRepeatedHostWraps() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                NightTheme.installLook();
                DosboxPanel panel = newPanel();
                CompactShellPanels.wrap(panel, true);
                CompactShellPanels.wrap(panel, true);
                for (JButton b : buttons(panel)) {
                    b.setSize(b.getPreferredSize());
                    java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(
                            b.getWidth(), b.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
                    java.awt.Graphics2D g = img.createGraphics();
                    b.paint(g);
                    g.dispose();
                    int rightmost = -1;
                    for (int x = 0; x < img.getWidth(); x++) {
                        for (int y = 0; y < img.getHeight(); y++) {
                            int rgb = img.getRGB(x, y) & 0xFFFFFF;
                            int r = (rgb >> 16) & 0xFF;
                            int gg = (rgb >> 8) & 0xFF;
                            int bl = rgb & 0xFF;
                            if (r > 170 && gg > 170 && bl > 170) {
                                rightmost = x;
                            }
                        }
                    }
                    if (b.isEnabled()) {
                        assertTrue("「" + b.getText() + "」應畫出文字", rightmost >= 0);
                        assertTrue("「" + b.getText() + "」文字右緣 " + rightmost + " 太靠近按鈕右緣 " + (b.getWidth() - 1),
                                rightmost <= b.getWidth() - 1 - DosPillButtonUI.PAD_X / 2);
                    }
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
