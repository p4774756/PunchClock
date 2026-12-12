package com.example.plugin.acupoints;

import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1532 全身／特寫切換、大椎改背面、腰臀近照、左右對稱、換組自動選穴、選取圈、主治空行、左欄分隔線。 */
public class Issue1532Test {

    private static final AcupointData DATA = AcupointData.load();
    /** 兩側都畫的圖（左右各一點）。 */
    private static final List<String> BILATERAL_VIEWS = List.of("front", "back", "head-front", "low-back");

    private static Preferences freshPrefs() {
        return Preferences.userRoot().node("island-test/acupoints-1532/" + UUID.randomUUID());
    }

    /** 每張圖的中線：只有一點的任督脈穴位 x 平均。 */
    private static double midline(String view) {
        double sum = 0;
        int n = 0;
        for (AcupointData.Point p : DATA.points()) {
            if (!p.code().startsWith("CV") && !p.code().startsWith("GV")) {
                continue;
            }
            List<AcupointData.Mark> ms = marks(p, view);
            if (ms.size() == 1) {
                sum += ms.get(0).x();
                n++;
            }
        }
        assertTrue(view + " 要有任督脈的點", n > 0);
        return sum / n;
    }

    private static List<AcupointData.Mark> marks(AcupointData.Point p, String view) {
        List<AcupointData.Mark> out = new ArrayList<>();
        for (AcupointData.Mark m : p.marks()) {
            if (m.on(view)) {
                out.add(m);
            }
        }
        return out;
    }

    @Test
    public void bilateralPointsAreSymmetric() {
        List<String> bad = new ArrayList<>();
        for (String view : BILATERAL_VIEWS) {
            double mid = midline(view);
            for (AcupointData.Point p : DATA.points()) {
                List<AcupointData.Mark> ms = marks(p, view);
                if (ms.size() != 2) {
                    continue;
                }
                double a = Math.abs(ms.get(0).x() - mid);
                double b = Math.abs(ms.get(1).x() - mid);
                boolean sameRow = Math.abs(ms.get(0).y() - ms.get(1).y()) <= 0.01;
                boolean opposite = (ms.get(0).x() - mid) * (ms.get(1).x() - mid) < 0;
                if (Math.abs(a - b) > 0.01 || !sameRow || !opposite) {
                    bad.add(view + " " + p.code() + String.format(" %.4f/%.4f", a, b));
                }
            }
        }
        assertTrue("左右不對稱：" + bad, bad.isEmpty());
    }

    @Test
    public void ruGenSitsRightBelowRuZhong() {
        List<AcupointData.Mark> st18 = marks(DATA.find("ST18"), "front");
        List<AcupointData.Mark> st17 = marks(DATA.find("ST17"), "front");
        assertEquals(2, st18.size());
        for (int i = 0; i < 2; i++) {
            assertEquals(st17.get(i).x(), st18.get(i).x(), 0.002);
            assertTrue("乳根在乳中下方", st18.get(i).y() > st17.get(i).y());
        }
    }

    @Test
    public void daZhuiUsesBackFigureNotHeadSideCorner() throws Exception {
        AcupointData.Point gv14 = DATA.find("GV14");
        assertFalse(gv14.hasMark("head-side"));
        assertTrue(gv14.hasMark("back"));
        assertEquals(AcupointData.BODY_SET, DATA.bestSetFor(gv14).id());
        AcupointsPanel p = panel(freshPrefs(), 900, 640);
        SwingUtilities.invokeAndWait(() -> {
            p.selectGroup("head-neck");
            assertEquals("head", p.viewSet().id());
            p.selectPoint("GV14");
            assertEquals("大椎用全身背面", AcupointData.BODY_SET, p.viewSet().id());
            assertEquals(List.of("● 全身", "頭頸特寫"), p.viewBarLabels());
            p.clickViewChoice("頭頸特寫");
            assertEquals("可手動切回頭頸特寫", "head", p.viewSet().id());
            assertEquals(List.of("全身", "● 頭頸特寫"), p.viewBarLabels());
            p.clickViewChoice("全身");
            assertEquals(AcupointData.BODY_SET, p.viewSet().id());
        });
    }

    @Test
    public void lumbarCloseupForLowBackPoints() throws Exception {
        assertEquals(List.of("low-back", "back"), DATA.set("lumbar").views());
        assertEquals("lumbar", DATA.setForRegion("waist").id());
        assertEquals("lumbar", DATA.setForRegion("buttock").id());
        for (String code : List.of("GV4", "GV3", "GV2", "BL23", "BL22", "BL28", "BL30", "BL34", "BL52", "BL54")) {
            AcupointData.Point pt = DATA.find(code);
            assertTrue(code + " 在腰臀近照上", pt.hasMark("low-back"));
            assertEquals(code + " 選中用腰臀近照", "lumbar", DATA.bestSetFor(pt).id());
        }
        assertEquals("環跳維持側面", "side", DATA.bestSetFor(DATA.find("GB30")).id());
        AcupointsPanel p = panel(freshPrefs(), 900, 640);
        SwingUtilities.invokeAndWait(() -> {
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            p.selectGroup("GV");
            p.selectPoint("GV3");
            assertEquals("lumbar", p.viewSet().id());
            assertTrue(p.viewBarLabels().contains("● 腰臀特寫"));
            assertTrue(p.viewBarLabels().contains("全身"));
            p.clickViewChoice("全身");
            assertEquals(AcupointData.BODY_SET, p.viewSet().id());
            p.clickViewChoice("腰臀特寫");
            assertEquals("lumbar", p.viewSet().id());
        });
    }

    @Test
    public void switchingGroupPicksFirstPointWhenSelectionLeaves() throws Exception {
        AcupointsPanel p = panel(freshPrefs(), 900, 640);
        SwingUtilities.invokeAndWait(() -> {
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            p.selectGroup("KI");
            p.selectPoint("KI23");
            p.selectGroup("GV");
            AcupointData.Point first = p.data().find(p.data().meridian("GV").allCodes().get(0));
            assertEquals("換到督脈自動選第一個", first.code(), p.selected().code());
            assertEquals(0, p.pointList().getSelectedIndex());
            assertEquals(first.loc().isEmpty() ? "（講義未列）" : first.loc(), p.locText());
            assertEquals("總覽圖不因自動選穴跳走", DATA.setForMeridian(DATA.meridian("GV")).id(), p.viewSet().id());
            // 原選穴還在新清單裡就保留
            p.selectPoint("GV14");
            p.setMode(AcupointsPanel.Mode.REGION);
            p.selectGroup("head-neck");
            assertEquals("GV14", p.selected().code());
        });
    }

    @Test
    public void closeBilateralRingsShrinkAndDoNotOverlap() throws Exception {
        AcupointsPanel p = panel(freshPrefs(), 900, 640);
        SwingUtilities.invokeAndWait(() -> {
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            p.selectGroup("KI");
            p.selectPoint("KI23");
            layout(p);
            layout(p);
            FigureView front = p.frontView();
            Rectangle r = front.imageBounds();
            assertTrue(p.viewSet().id() + " " + front.getSize() + " " + front.isShowing(), r.width > 0);
            double unit = Math.max(0.8, r.height / 640.0);
            double ring = front.selectedRing(r, unit);
            List<AcupointData.Mark> ms = marks(DATA.find("KI23"), "front");
            double d = front.screenPoint(ms.get(0)).distance(front.screenPoint(ms.get(1)));
            assertTrue("神封選取圈要縮小：" + ring, ring < 8 * unit);
            assertTrue("兩圈（含白邊）不重疊：ring=" + ring + " d=" + d, 2 * (ring + unit) <= d || ring <= 5.6 * unit + 1e-9);
            assertTrue("圈還是比紅點大", ring > 4.6 * unit);
            p.selectPoint("ST36");
            assertEquals("遠的雙側點維持原大小", 8 * unit, front.selectedRing(r, unit), 1e-9);
        });
    }

    @Test
    public void flowTagsNeverCoverDots() throws Exception {
        AcupointsPanel p = panel(freshPrefs(), 1000, 700);
        BufferedImage scratch = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scratch.createGraphics();
        g.setFont(UiFonts.chinesePlain(11));
        FontMetrics fm = g.getFontMetrics();
        List<String> bad = new ArrayList<>();
        int[] tags = {0};
        SwingUtilities.invokeAndWait(() -> {
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            for (AcupointData.Group m : DATA.meridians()) {
                p.selectGroup(m);
                List<String> codes = m.allCodes();
                for (int i = 0; i < codes.size(); i += Math.max(1, codes.size() / 6)) {
                    p.selectPoint(codes.get(i));
                    layout(p);
                    layout(p);
                    for (FigureView fv : p.shownViews()) {
                        Rectangle r = fv.imageBounds();
                        if (r.width <= 0) {
                            continue;
                        }
                        double unit = Math.max(0.8, r.height / 640.0);
                        List<Rectangle> dots = fv.dotBounds(r, unit);
                        for (FigureView.PlacedTag t : fv.placeTags(r, unit, fm)) {
                            tags[0]++;
                            for (Rectangle d : dots) {
                                if (d.intersects(t.box)) {
                                    bad.add(m.id() + "/" + codes.get(i) + "/" + fv.viewId() + " " + t.text);
                                }
                            }
                        }
                    }
                }
            }
        });
        g.dispose();
        assertTrue("要真的有畫到接續標示", tags[0] > 10);
        assertTrue("標示壓到點：" + bad, bad.isEmpty());
    }

    @Test
    public void emptyIndicationLineIsHidden() throws Exception {
        AcupointData.Point noFx = DATA.find("KI23");
        assertTrue(noFx.fx().isEmpty());
        AcupointsPanel p = panel(freshPrefs(), 900, 640);
        SwingUtilities.invokeAndWait(() -> {
            p.selectPoint("KI23");
            assertEquals("", p.fxText());
            p.selectPoint("GV20");
            assertTrue(p.fxText().startsWith("主治："));
        });
    }

    @Test
    public void leftListsSplitterRemembersAndResets() throws Exception {
        Preferences prefs = freshPrefs();
        AcupointsPanel p = panel(prefs, 900, 640);
        int[] def = new int[1];
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JSplitPane split = p.leftSplit();
            assertNotNull("寬版左欄有分隔線", split);
            def[0] = split.getDividerLocation();
            assertTrue("預設位置合理：" + def[0], def[0] > 100 && def[0] < 560);
            split.setDividerLocation(180);
            assertEquals("180", prefs.get(AcupointsPanel.KEY_SPLIT, null));
        });
        AcupointsPanel again = panel(prefs, 900, 640);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("重開保留位置", 180, again.leftSplit().getDividerLocation());
            again.resetLeftSplit();
            assertEquals("雙擊回預設", def[0], again.leftSplit().getDividerLocation(), 8);
            assertNull(prefs.get(AcupointsPanel.KEY_SPLIT, null));
            // 拖到最底：下面清單仍保有最小高度
            again.leftSplit().setDividerLocation(10_000);
            resize(again, 900, 640);
            javax.swing.JSplitPane s = again.leftSplit();
            int bottomH = s.getHeight() - s.getDividerLocation() - s.getDividerSize();
            assertTrue("穴位清單不會消失：" + bottomH, bottomH >= s.getBottomComponent().getMinimumSize().height - 1);
            // 視窗變矮：上半部（含搜尋框）不被擠掉
            resize(again, 900, 300);
            s = again.leftSplit();
            assertTrue("搜尋框還在：" + s.getDividerLocation(),
                    s.getDividerLocation() >= s.getTopComponent().getMinimumSize().height);
        });
        AcupointsPanel narrow = panel(freshPrefs(), 380, 560);
        SwingUtilities.invokeAndWait(() -> assertNotNull("#1798 窄版也保留左欄分隔線", narrow.leftSplit()));
    }

    /** -Dacu.shots=目錄 時輸出 #1532 截圖（CI 不寫）。 */
    @Test
    public void writesShots() throws Exception {
        String base = System.getProperty("acu.shots");
        if (base == null || base.isBlank()) {
            return;
        }
        File dir = new File(base);
        dir.mkdirs();
        AcupointsPanel p = panel(freshPrefs(), 1100, 760);
        SwingUtilities.invokeAndWait(() -> {
            try {
                p.selectGroup("head-neck");
                p.selectPoint(DATA.find("GV14"), false);
                shot(p, new File(dir, "1532-1-gv14-body.png"));
                p.selectGroup("waist");
                p.selectPoint(DATA.find("GV4"), false);
                shot(p, new File(dir, "1532-2-waist-lumbar.png"));
                p.setMode(AcupointsPanel.Mode.MERIDIAN);
                p.selectGroup("BL");
                p.selectPoint(DATA.find("BL34"), false);
                shot(p, new File(dir, "1532-3-bl34-lumbar.png"));
                p.selectGroup("KI");
                p.selectPoint(DATA.find("KI23"), false);
                shot(p, new File(dir, "1532-4-ki23-rings.png"));
                p.selectGroup("GV");
                shot(p, new File(dir, "1532-5-gv-autopick.png"));
                p.selectGroup("ST");
                p.selectPoint(DATA.find("ST18"), false);
                p.leftSplit().setDividerLocation(160);
                shot(p, new File(dir, "1532-6-st18-split.png"));
                p.setMode(AcupointsPanel.Mode.REGION);
                p.selectGroup("buttock");
                p.selectPoint(DATA.find("BL34"), false);
                resize(p, 380, 560);
                shot(p, new File(dir, "1532-7-narrow-buttock.png"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static AcupointsPanel panel(Preferences prefs, int w, int h) throws Exception {
        AcupointsPanel[] out = new AcupointsPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            out[0] = new AcupointsPanel(AcupointData.load(), prefs);
            com.example.ui.NightTheme.apply(out[0]);
            resize(out[0], w, h);
        });
        return out[0];
    }

    private static void resize(AcupointsPanel p, int w, int h) {
        p.setSize(w, h);
        p.arrange(w >= AcupointsPanel.WIDE_MIN);
        layout(p);
        layout(p);
    }

    private static void layout(Component c) {
        c.doLayout();
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                layout(k);
            }
        }
    }

    private static void shot(AcupointsPanel p, File f) throws Exception {
        layout(p);
        layout(p);
        BufferedImage img = new BufferedImage(p.getWidth(), p.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(CandyTheme.PANEL);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        p.paint(g);
        g.dispose();
        ImageIO.write(img, "png", f);
        assertFalse(f.length() == 0);
    }
}
