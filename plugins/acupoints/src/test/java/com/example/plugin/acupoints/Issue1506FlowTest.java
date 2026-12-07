package com.example.plugin.acupoints;

import com.example.ui.CandyTheme;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1506 經絡走向：十四經順序與方向、走向說明、人形圖連線與箭頭、跨圖接續、開關與不影響點穴位。 */
public class Issue1506FlowTest {

    private static final AcupointData DATA = AcupointData.load();
    private static final List<String> FOURTEEN = List.of("LU", "LI", "ST", "SP", "HT", "SI", "BL", "KI", "PC", "TE",
            "GB", "LR", "CV", "GV");

    private static List<String> codes(List<AcupointData.Point> path) {
        List<String> out = new ArrayList<>();
        for (AcupointData.Point p : path) {
            out.add(p.code());
        }
        return out;
    }

    private static double y(AcupointData.Point p) {
        for (String v : new String[] {"front", "back"}) {
            double sum = 0;
            int n = 0;
            for (AcupointData.Mark m : p.marks()) {
                if (m.on(v)) {
                    sum += m.y();
                    n++;
                }
            }
            if (n > 0) {
                return sum / n;
            }
        }
        throw new AssertionError(p.code() + " 前後圖都沒有點");
    }

    @Test
    public void everyMeridianHasOneOrTwoPathsInFlowOrder() {
        for (String id : FOURTEEN) {
            AcupointData.Group g = DATA.meridian(id);
            assertNotNull(id, g);
            List<List<AcupointData.Point>> paths = MeridianFlow.paths(DATA, g);
            assertFalse(id + " 要有路線", paths.isEmpty());
            Set<String> seen = new HashSet<>();
            for (List<AcupointData.Point> path : paths) {
                Set<String> inPath = new HashSet<>();
                for (AcupointData.Point p : path) {
                    assertTrue(id + " 路線只放這條經的穴位 " + p.code(), g.allCodes().contains(p.code()));
                    assertTrue(id + " 同一條路線不重複 " + p.code(), inPath.add(p.code()));
                    seen.add(p.code());
                }
            }
            assertEquals(id + " 每個穴位都在路線上", new HashSet<>(g.allCodes()), seen);
        }
        assertTrue("經外奇穴沒有走向", MeridianFlow.paths(DATA, DATA.meridian("EX")).isEmpty());
        assertNull(MeridianFlow.info("EX"));
    }

    @Test
    public void midlineVesselsRunUpwardAndBladderHasOuterBranch() {
        List<String> cv = codes(MeridianFlow.paths(DATA, DATA.meridian("CV")).get(0));
        assertEquals("任脈由下往上：CV3 起，CV24 止", "CV3", cv.get(0));
        assertEquals("CV24", cv.get(cv.size() - 1));
        List<String> gv = codes(MeridianFlow.paths(DATA, DATA.meridian("GV")).get(0));
        assertEquals("GV2", gv.get(0));
        assertEquals("GV26", gv.get(gv.size() - 1));
        List<List<AcupointData.Point>> bl = MeridianFlow.paths(DATA, DATA.meridian("BL"));
        assertEquals(2, bl.size());
        assertEquals("BL1", codes(bl.get(0)).get(0));
        assertEquals("BL67", codes(bl.get(0)).get(bl.get(0).size() - 1));
        assertFalse("主線不含外側那條", codes(bl.get(0)).contains("BL43"));
        assertEquals(List.of("BL43", "BL52", "BL53", "BL54", "BL40"), codes(bl.get(1)));
        // 十二經其餘照穴位編號由小到大
        List<String> lu = codes(MeridianFlow.paths(DATA, DATA.meridian("LU")).get(0));
        assertEquals(List.of("LU1", "LU2", "LU5", "LU6", "LU7", "LU9", "LU10", "LU11"), lu);
    }

    /** 手三陰胸→手、手三陽手→頭、足三陽頭→足、足三陰足→腹胸；任督往上。用圖上的高低驗證資料沒有排反。 */
    @Test
    public void endpointsRunInTheClassicalDirection() {
        List<String> handYin = List.of("LU", "HT", "PC");
        List<String> handYang = List.of("LI", "SI", "TE");
        List<String> footYang = List.of("ST", "BL", "GB");
        List<String> footYin = List.of("SP", "KI", "LR");
        for (String id : FOURTEEN) {
            List<AcupointData.Point> trunk = MeridianFlow.paths(DATA, DATA.meridian(id)).get(0);
            double start = y(trunk.get(0));
            double end = y(trunk.get(trunk.size() - 1));
            if (handYin.contains(id) || footYang.contains(id)) {
                assertTrue(id + " 起點在上、終點在下", end > start);
            } else if (handYang.contains(id) || footYin.contains(id) || "CV".equals(id) || "GV".equals(id)) {
                assertTrue(id + " 起點在下、終點在上", end < start);
            } else {
                throw new AssertionError("沒分類 " + id);
            }
        }
    }

    @Test
    public void summaryNamesStartEndAndNeighbours() {
        assertEquals("手太陰肺經：從胸走手，起於中府，止於少商", MeridianFlow.summary(DATA, DATA.meridian("LU")));
        assertEquals("上一條：足厥陰肝經（肺中交接）　下一條：手陽明大腸經（食指端交接）",
                MeridianFlow.links(DATA, DATA.meridian("LU")));
        assertEquals("足陽明胃經：從頭走足，起於承泣，止於厲兌", MeridianFlow.summary(DATA, DATA.meridian("ST")));
        assertEquals("足少陰腎經：從足走腹胸，起於湧泉，止於俞府", MeridianFlow.summary(DATA, DATA.meridian("KI")));
        assertTrue(MeridianFlow.summary(DATA, DATA.meridian("CV")).contains("由下往上"));
        assertTrue(MeridianFlow.links(DATA, DATA.meridian("CV")).contains("督脈"));
        assertTrue(MeridianFlow.links(DATA, DATA.meridian("GV")).contains("任脈"));
        assertTrue(MeridianFlow.summary(DATA, DATA.meridian("EX")).contains("沒有固定走向"));
        assertEquals("", MeridianFlow.links(DATA, DATA.meridian("EX")));
        // 十二經接成一圈：肺→…→肝→回到肺，且上一條的下一條就是自己
        String id = "LU";
        for (int i = 0; i < 12; i++) {
            MeridianFlow.Info info = MeridianFlow.info(id);
            assertEquals(id, MeridianFlow.info(info.nextId).prevId);
            id = info.nextId;
        }
        assertEquals("LU", id);
    }

    private static String nameOf(String viewId) {
        return DATA.view(viewId).name();
    }

    private static FlowGeometry geo(String meridian, String view) {
        AcupointData.View v = DATA.view(view);
        double aspect = 540 / 960.0;
        return FlowGeometry.compute(MeridianFlow.paths(DATA, DATA.meridian(meridian)), view, aspect,
                Issue1506FlowTest::nameOf);
    }

    @Test
    public void linesGoFromEarlierToLaterPointOnTheSameFigure() {
        FlowGeometry lu = geo("LU", "front");
        assertEquals("7 段 × 左右 2 條", 14, lu.segs.size());
        assertTrue("肺經全在正面，沒有跨圖標示", lu.tags.isEmpty());
        AcupointData.Point lu1 = DATA.find("LU1");
        AcupointData.Point lu2 = DATA.find("LU2");
        List<AcupointData.Mark> m1 = FlowGeometry.marksOn(lu1, "front");
        List<AcupointData.Mark> m2 = FlowGeometry.marksOn(lu2, "front");
        FlowGeometry.Seg first = lu.segs.get(0);
        assertEquals(m1.get(0).x(), first.x1, 1e-9);
        assertEquals(m1.get(0).y(), first.y1, 1e-9);
        assertEquals(m2.get(0).x(), first.x2, 1e-9);
        assertEquals(m2.get(0).y(), first.y2, 1e-9);
        assertTrue("左右兩條各自連，不會左右交叉",
                lu.segs.get(0).x1 < 0.5 && lu.segs.get(0).x2 < 0.5 && lu.segs.get(1).x1 > 0.5 && lu.segs.get(1).x2 > 0.5);
        assertTrue("背面沒有肺經的點", geo("LU", "back").segs.isEmpty());
    }

    @Test
    public void routeLeavingOrEnteringAFigureGetsContinuationTags() {
        // 大腸經手背那段在背面，之後接到正面（肩、頸、臉）
        FlowGeometry back = geo("LI", "back");
        assertEquals("商陽→合谷→陽谿→手三里→曲池，4 段 × 2", 8, back.segs.size());
        assertFalse(back.tags.isEmpty());
        for (FlowGeometry.Tag t : back.tags) {
            assertTrue(t.outgoing);
            assertEquals("往正面", t.text);
        }
        FlowGeometry front = geo("LI", "front");
        assertEquals("臂臑→肩髃→天鼎→扶突→迎香，4 段 × 2", 8, front.segs.size());
        assertFalse(front.tags.isEmpty());
        for (FlowGeometry.Tag t : front.tags) {
            assertFalse(t.outgoing);
            assertEquals("自背面", t.text);
        }
        // 手掌特寫：肺經從列缺開始，之前在正面
        FlowGeometry palm = geo("LU", "hand-palm");
        assertEquals("列缺→太淵→魚際→少商", 3, palm.segs.size());
        assertEquals(1, palm.tags.size());
        assertEquals("自正面", palm.tags.get(0).text);
        assertFalse(palm.tags.get(0).outgoing);
        // 中線的任脈：正面、頭臉正面都連得到
        assertFalse(geo("CV", "front").segs.isEmpty());
        assertFalse(geo("CV", "head-front").segs.isEmpty());
        assertTrue("沒有路線時什麼都不畫", FlowGeometry.compute(null, "front", 0.5, null).segs.isEmpty());
    }

    @Test
    public void bladderOuterBranchIsDrawnOnTheBack() {
        FlowGeometry back = geo("BL", "back");
        // 主線 + 外側線：每段 × 2；外側線 BL43→52→53→54→BL40 共 4 段
        assertTrue(back.segs.size() >= 2 * (4 + 25));
        double yOuter = FlowGeometry.marksOn(DATA.find("BL54"), "back").get(0).y();
        boolean reachesWeizhong = false;
        double weizhongY = FlowGeometry.marksOn(DATA.find("BL40"), "back").get(0).y();
        for (FlowGeometry.Seg s : back.segs) {
            if (Math.abs(s.x1 - FlowGeometry.marksOn(DATA.find("BL54"), "back").get(0).x()) < 1e-9
                    && Math.abs(s.y1 - yOuter) < 1e-9 && Math.abs(s.y2 - weizhongY) < 1e-9) {
                reachesWeizhong = true;
            }
        }
        assertTrue("外側線最後會合到委中", reachesWeizhong);
    }

    // ---- 分頁 ----

    private static Preferences freshPrefs() {
        return Preferences.userRoot().node("island-test/acupoints-1506/" + UUID.randomUUID());
    }

    private static AcupointsPanel panel(Preferences prefs, int w, int h) throws Exception {
        AcupointsPanel[] out = new AcupointsPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            out[0] = new AcupointsPanel(AcupointData.load(), prefs);
            com.example.ui.NightTheme.apply(out[0]);
            size(out[0], w, h);
        });
        return out[0];
    }

    private static void size(AcupointsPanel p, int w, int h) {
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

    private static int segCount(AcupointsPanel p) {
        int n = 0;
        for (FigureView fv : p.shownViews()) {
            n += fv.flowGeometry().segs.size();
        }
        return n;
    }

    @Test
    public void meridianModeShowsFlowTextAndLinesAndToggleHidesLines() throws Exception {
        Preferences prefs = freshPrefs();
        AcupointsPanel p = panel(prefs, 1000, 700);
        SwingUtilities.invokeAndWait(() -> {
            assertFalse("依部位時不顯示走向", p.flowPanelShowing());
            assertEquals(0, segCount(p));
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            p.selectGroup("LU");
            assertTrue(p.flowPanelShowing());
            assertEquals("手太陰肺經：從胸走手，起於中府，止於少商", p.flowSummaryText());
            assertTrue(p.flowLinksText().contains("足厥陰肝經"));
            assertTrue(p.flowLinksText().contains("手陽明大腸經"));
            assertTrue("預設開啟", p.flowToggle().isSelected());
            assertEquals(14, segCount(p));
            p.flowToggle().doClick();
            assertFalse(p.flowToggle().isSelected());
            assertEquals("關閉後不畫線", 0, segCount(p));
            assertTrue("說明文字仍在", p.flowPanelShowing());
            p.flowToggle().doClick();
            assertEquals(14, segCount(p));
            p.selectGroup("CV");
            assertTrue(p.flowSummaryText().startsWith("任脈"));
            assertTrue(segCount(p) > 0);
            p.selectGroup("EX");
            assertTrue(p.flowSummaryText().contains("沒有固定走向"));
            assertEquals(0, segCount(p));
            assertFalse("奇穴沒有走向可關", p.flowToggle().isVisible());
            p.selectGroup("LI");
            assertTrue(p.flowToggle().isVisible());
            p.setSearchText("合谷");
            assertFalse("搜尋時不顯示走向", p.flowPanelShowing());
            assertEquals(0, segCount(p));
            p.setSearchText("");
            assertTrue(p.flowPanelShowing());
            assertTrue(segCount(p) > 0);
            p.setMode(AcupointsPanel.Mode.REGION);
            assertFalse(p.flowPanelShowing());
            assertEquals(0, segCount(p));
        });
        prefs.removeNode();
    }

    @Test
    public void toggleChoiceIsRemembered() throws Exception {
        Preferences prefs = freshPrefs();
        AcupointsPanel p = panel(prefs, 1000, 700);
        SwingUtilities.invokeAndWait(() -> {
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            p.flowToggle().doClick();
        });
        AcupointsPanel again = panel(prefs, 1000, 700);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(AcupointsPanel.Mode.MERIDIAN, again.mode());
            assertFalse("上次關掉就維持關閉", again.flowToggle().isSelected());
            assertEquals(0, segCount(again));
        });
        prefs.removeNode();
    }

    @Test
    public void flowLinesDoNotInterceptPointClicksAndFollowCloseups() throws Exception {
        Preferences prefs = freshPrefs();
        AcupointsPanel p = panel(prefs, 1000, 700);
        SwingUtilities.invokeAndWait(() -> {
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            p.selectGroup("LU");
            size(p, 1000, 700);
            FigureView front = p.view("front");
            AcupointData.Point lu5 = DATA.find("LU1");
            java.awt.Point at = front.screenPoint(lu5.marks().get(0));
            assertEquals("點在連線上的穴位照樣點得到", lu5.code(), front.pointAt(at.x, at.y).code());
            // 選手腕上的穴位換成手部特寫，連線跟著畫在特寫圖上
            p.selectPoint(DATA.find("LU9"), false);
            assertEquals("hand", p.viewSet().id());
            FigureView palm = p.view("hand-palm");
            assertEquals(3, palm.flowGeometry().segs.size());
            assertTrue(p.shownViews().contains(palm));
        });
        prefs.removeNode();
    }

    @Test
    public void flowActuallyPaintsOnTheFigure() throws Exception {
        Preferences prefs = freshPrefs();
        AcupointsPanel p = panel(prefs, 1000, 700);
        BufferedImage[] imgs = new BufferedImage[2];
        SwingUtilities.invokeAndWait(() -> {
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            p.selectGroup("ST");
            FigureView front = p.view("front");
            front.setSize(300, 560);
            p.flowToggle().doClick(); // 關
            imgs[0] = paint(front);
            p.flowToggle().doClick(); // 開
            imgs[1] = paint(front);
        });
        int diff = 0;
        for (int x = 0; x < imgs[0].getWidth(); x++) {
            for (int y = 0; y < imgs[0].getHeight(); y++) {
                if (imgs[0].getRGB(x, y) != imgs[1].getRGB(x, y)) {
                    diff++;
                }
            }
        }
        assertTrue("開關走向畫面要不一樣，差 " + diff + " 像素", diff > 300);
        prefs.removeNode();
    }

    private static BufferedImage paint(Component c) {
        BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(CandyTheme.PANEL);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        c.paint(g);
        g.dispose();
        return img;
    }

    /** -Dacu.shots=目錄 時輸出幾條經的分頁截圖（CI 不寫）。 */
    @Test
    public void writesFlowShots() throws Exception {
        String base = System.getProperty("acu.shots");
        if (base == null || base.isBlank()) {
            return;
        }
        File dir = new File(base);
        dir.mkdirs();
        Preferences prefs = freshPrefs();
        SwingUtilities.invokeAndWait(() -> {
            try {
                AcupointsPanel p = new AcupointsPanel(AcupointData.load(), prefs);
                com.example.ui.NightTheme.apply(p);
                size(p, 1100, 780);
                p.setMode(AcupointsPanel.Mode.MERIDIAN);
                for (String id : FOURTEEN) {
                    p.selectGroup(id);
                    shot(p, new File(dir, "1506-" + id + ".png"));
                }
                p.selectGroup("LU");
                p.selectPoint(DATA.find("LU9"), false);
                shot(p, new File(dir, "1506-LU-hand-closeup.png"));
                p.selectGroup("LI");
                p.selectPoint(DATA.find("LI4"), false);
                shot(p, new File(dir, "1506-LI-hand-closeup.png"));
                p.selectGroup("ST");
                p.selectPoint(DATA.find("ST2"), false);
                shot(p, new File(dir, "1506-ST-head-closeup.png"));
                p.selectGroup("GB");
                p.selectPoint(DATA.find("GB34"), false);
                shot(p, new File(dir, "1506-GB-side.png"));
                p.selectGroup("LU");
                p.flowToggle().doClick();
                shot(p, new File(dir, "1506-LU-toggle-off.png"));
                p.flowToggle().doClick();
                size(p, 364, 520);
                p.selectGroup("KI");
                shot(p, new File(dir, "1506-narrow-KI.png"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        prefs.removeNode();
    }

    private static void shot(AcupointsPanel p, File f) throws Exception {
        layout(p);
        layout(p);
        ImageIO.write(paint(p), "png", f);
        assertTrue(f.length() > 0);
    }
}
