package com.example.plugin.taiwanid;

import com.example.ui.CandyTheme;
import org.junit.Test;

import java.awt.Color;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 「已複製 …」提示字在 BBS 深黑與經典灰底兩種主題下都要 ≥ 4.5:1。
 * 主題在類別載入時就決定，所以另外開子 JVM 分別用 -Dsyshelper.theme=bbs／classic 檢查實際標籤顏色。
 */
public class TaiwanIdToastContrastTest {

    private static final Color CYAN = new Color(0x00, 0xD7, 0xD7);
    private static final Color NAVY = new Color(0, 0, 128);
    private static final Color BBS_CANVAS = new Color(0x0A, 0x0D, 0x12);
    private static final Color CLASSIC_FACE = new Color(192, 192, 192);

    private static double lum(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = lum(a);
        double lb = lum(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    @Test
    public void toastColorChoiceHasContrastInBothThemes() {
        Color dark = TaiwanIdPanel.toastForeground(true);
        Color classic = TaiwanIdPanel.toastForeground(false);
        assertEquals(CYAN, dark);
        assertEquals(NAVY, classic);
        assertTrue("dark ratio=" + contrast(dark, BBS_CANVAS), contrast(dark, BBS_CANVAS) >= 4.5);
        assertTrue("classic ratio=" + contrast(classic, CLASSIC_FACE), contrast(classic, CLASSIC_FACE) >= 4.5);
        // 舊的深藍 #0038A8 在深底上不合格，確認測試抓得到。
        assertTrue(contrast(new Color(0x00, 0x38, 0xA8), BBS_CANVAS) < 4.5);
    }

    @Test
    public void actualToastLabelHasContrastInBbsTheme() throws Exception {
        checkInTheme("bbs");
    }

    @Test
    public void actualToastLabelHasContrastInClassicTheme() throws Exception {
        checkInTheme("classic");
    }

    private static void checkInTheme(String theme) throws Exception {
        String java = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        List<String> cmd = new ArrayList<>();
        cmd.add(java);
        cmd.add("-Djava.awt.headless=true");
        cmd.add("-Dsyshelper.theme=" + theme);
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(Probe.class.getName());
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                out.append(line).append('\n');
            }
        }
        int code = p.waitFor();
        assertEquals("theme=" + theme + " probe failed:\n" + out, 0, code);
        assertTrue(out.toString(), out.toString().contains("OK " + theme));
    }

    /** 子 JVM 進入點：印出主題、提示字顏色與對比，不合格時以非 0 結束。 */
    public static final class Probe {
        public static void main(String[] args) {
            String theme = System.getProperty("syshelper.theme");
            boolean bbs = "bbs".equals(theme);
            TaiwanIdPanel panel = new TaiwanIdPanel();
            Color fg = panel.toastForegroundForTests();
            Color bg = CandyTheme.PANEL;
            double ratio = contrast(fg, bg);
            Color expected = bbs ? CYAN : NAVY;
            System.out.println("theme=" + theme + " dark=" + TaiwanIdPanel.darkTheme()
                    + " fg=" + hex(fg) + " bg=" + hex(bg) + " ratio=" + ratio);
            if (TaiwanIdPanel.darkTheme() != bbs || !expected.equals(fg) || ratio < 4.5) {
                System.out.println("FAIL " + theme);
                System.exit(1);
            }
            System.out.println("OK " + theme);
        }

        private static String hex(Color c) {
            return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
        }
    }
}
