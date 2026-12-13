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
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1490 頭臉、側面、手、腳特寫：資料完整、頭頸 33 點不重疊、選部位／選穴自動換圖。 */
public class Issue1490CloseupsTest {

    private static final AcupointData DATA = AcupointData.load();

    private static List<String> ids(AcupointsPanel p) {
        List<String> out = new ArrayList<>();
        for (FigureView fv : p.shownViews()) {
            out.add(fv.viewId());
        }
        return out;
    }

    private static boolean onAny(String code, String... views) {
        AcupointData.Point p = DATA.find(code);
        for (String v : views) {
            if (p.hasMark(v)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void closeupViewsAndSetsExistWithImages() throws Exception {
        for (String v : new String[] {"front", "back", "side", "head-front", "head-side", "hand-palm", "hand-back",
            "foot-inner", "foot-top", "foot-outer", "foot-sole", "head-back", "elbow-front", "elbow-back"}) {
            AcupointData.View view = DATA.view(v);
            assertNotNull(v, view);
            try (InputStream in = AcupointData.class.getResourceAsStream(view.file())) {
                assertNotNull(view.file(), in);
                BufferedImage img = ImageIO.read(in);
                assertTrue(v + " 圖不要太小", img.getWidth() >= 400 && img.getHeight() >= 400);
            }
        }
        assertEquals(List.of("front", "back"), DATA.set(AcupointData.BODY_SET).views());
        assertEquals("head", DATA.setForRegion("head-neck").id());
        assertEquals("hand", DATA.setForRegion("wrist").id());
        assertEquals("elbow", DATA.setForRegion("elbow").id());
        assertEquals("foot", DATA.setForRegion("ankle").id());
        assertEquals("side", DATA.setForRegion("hip").id());
        assertEquals("沒有特寫的部位維持正背面", AcupointData.BODY_SET, DATA.setForRegion("chest").id());
        assertEquals("膽經總覽用側面", "side", DATA.setForMeridian(DATA.meridian("GB")).id());
        assertEquals(AcupointData.BODY_SET, DATA.setForMeridian(DATA.meridian("CV")).id());
    }

    @Test
    public void regionPointsLiveOnTheirCloseups() {
        for (String code : DATA.region("head-neck").allCodes()) {
            if ("GV14".equals(code)) {
                // #1532 大椎在第七頸椎下，不放頭頸側面角落；#1837 頭頸背面看得到頸根，也標在那裡
                assertTrue(onAny(code, "back", "head-back"));
                assertTrue(!onAny(code, "head-front", "head-side"));
                continue;
            }
            assertTrue("頭頸 " + code, onAny(code, "head-front", "head-side", "head-back"));
        }
        assertEquals(33, DATA.region("head-neck").allCodes().size());
        for (String code : DATA.region("elbow").allCodes()) {
            assertTrue("肘 " + code, onAny(code, "elbow-front", "elbow-back"));
            assertTrue("肘 " + code + " 保留全身圖", onAny(code, "front", "back"));
        }
        for (String code : new String[] {"BL10", "GB20", "GV16", "GV15"}) {
            assertTrue("後頸 " + code, onAny(code, "head-back"));
        }
        for (String code : DATA.region("wrist").allCodes()) {
            assertTrue("腕 " + code, onAny(code, "hand-palm", "hand-back"));
        }
        for (String code : DATA.region("ankle").allCodes()) {
            assertTrue("踝 " + code, onAny(code, "foot-inner", "foot-outer", "foot-top"));
        }
        for (String code : new String[] {"GB30", "GB31", "GB34", "GB37", "GB39"}) {
            assertTrue("側面經線 " + code, DATA.find(code).hasMark("side"));
        }
        for (String code : new String[] {"LU11", "HT9", "PC9", "LI1", "TE1", "SI1"}) {
            assertTrue("指尖井穴 " + code, onAny(code, "hand-palm", "hand-back"));
        }
        for (String code : new String[] {"SP1", "LR1", "ST45", "GB44", "BL67", "KI1", "LR3", "ST44"}) {
            assertTrue("足部 " + code, onAny(code, "foot-inner", "foot-outer", "foot-top", "foot-sole"));
        }
        assertEquals("湧泉在腳底", "foot", DATA.bestSetFor(DATA.find("KI1")).id());
        assertEquals("合谷看手背", "hand", DATA.bestSetFor(DATA.find("LI4")).id());
        assertEquals("環跳看側面", "side", DATA.bestSetFor(DATA.find("GB30")).id());
        assertEquals("膻中沒有特寫", AcupointData.BODY_SET, DATA.bestSetFor(DATA.find("CV17")).id());
    }

    @Test
    public void headNeckPointsDoNotOverlapOnCloseups() throws Exception {
        for (String view : new String[] {"head-front", "head-side", "hand-palm", "hand-back", "foot-inner",
            "foot-outer", "foot-top", "side", "head-back", "elbow-front", "elbow-back"}) {
            BufferedImage img;
            try (InputStream in = AcupointData.class.getResourceAsStream(DATA.view(view).file())) {
                img = ImageIO.read(in);
            }
            List<double[]> pts = new ArrayList<>();
            List<String> codes = new ArrayList<>();
            for (AcupointData.Point p : DATA.points()) {
                for (AcupointData.Mark m : p.marks()) {
                    if (m.on(view)) {
                        pts.add(new double[] {m.x() * img.getWidth(), m.y() * img.getHeight()});
                        codes.add(p.code());
                    }
                }
            }
            for (int i = 0; i < pts.size(); i++) {
                for (int j = i + 1; j < pts.size(); j++) {
                    double d = Math.hypot(pts.get(i)[0] - pts.get(j)[0], pts.get(i)[1] - pts.get(j)[1]);
                    assertTrue(view + " " + codes.get(i) + "／" + codes.get(j) + " 太近 " + d,
                            d >= 0.025 * img.getWidth());
                }
            }
        }
    }

    @Test
    public void selectingRegionOrPointSwitchesCloseups() throws Exception {
        Preferences prefs = Preferences.userRoot().node("island-test/acupoints-1490/" + UUID.randomUUID());
        SwingUtilities.invokeAndWait(() -> {
            AcupointsPanel p = new AcupointsPanel(AcupointData.load(), prefs);
            p.setSize(900, 640);
            p.selectGroup("head-neck");
            assertEquals(List.of("head-front", "head-side", "head-back"), ids(p));
            p.selectPoint("TE21");
            assertEquals("耳門在頭頸組裡就不換", "head", p.viewSet().id());
            assertTrue(p.view("head-side").flashing());
            p.selectGroup("wrist");
            assertEquals(List.of("hand-palm", "hand-back"), ids(p));
            p.selectGroup("ankle");
            assertEquals(List.of("foot-inner", "foot-top", "foot-outer", "foot-sole"), ids(p));
            p.selectGroup("chest");
            assertEquals("沒特寫的部位回正背面", List.of("front", "back"), ids(p));
            p.selectGroup("knee");
            p.selectPoint("BL40");
            assertEquals(List.of("front", "back"), ids(p));
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            p.selectGroup("GB");
            assertEquals("膽經總覽用正面＋側面＋背面", List.of("front", "side", "back"), ids(p));
            p.selectPoint("GB20");
            assertEquals("依經絡選風池自動換頭頸特寫", "head", p.viewSet().id());
            p.selectPoint("GB40");
            assertEquals("丘墟換足部特寫", "foot", p.viewSet().id());
            p.selectGroup("CV");
            assertEquals(List.of("front", "back"), ids(p));
            p.selectPoint("CV17");
            assertEquals(List.of("front", "back"), ids(p));
            p.setSearchText("湧泉");
            p.selectPoint("KI1");
            assertEquals("搜尋後選穴也挑最清楚的圖", "foot", p.viewSet().id());
        });
        prefs.removeNode();
    }

    /** -Dacu.shots=目錄 時輸出各特寫的分頁截圖（CI 不寫）。 */
    @Test
    public void writesCloseupShots() throws Exception {
        String base = System.getProperty("acu.shots");
        if (base == null || base.isBlank()) {
            return;
        }
        File dir = new File(base);
        dir.mkdirs();
        Preferences prefs = Preferences.userRoot().node("island-test/acupoints-1490/" + UUID.randomUUID());
        SwingUtilities.invokeAndWait(() -> {
            try {
                AcupointsPanel p = new AcupointsPanel(AcupointData.load(), prefs);
                com.example.ui.NightTheme.apply(p);
                size(p, 1100, 760);
                p.selectGroup("head-neck");
                p.selectPoint(DATA.find("ST2"), false);
                shot(p, new File(dir, "1490-1-head-neck.png"));
                p.selectGroup("wrist");
                p.selectPoint(DATA.find("TE4"), false);
                shot(p, new File(dir, "1490-2-wrist-hand.png"));
                p.selectGroup("ankle");
                p.selectPoint(DATA.find("KI3"), false);
                shot(p, new File(dir, "1490-3-ankle-foot.png"));
                p.setMode(AcupointsPanel.Mode.MERIDIAN);
                p.selectGroup("GB");
                shot(p, new File(dir, "1490-4-meridian-gb-side.png"));
                p.selectPoint(DATA.find("GB20"), false);
                shot(p, new File(dir, "1490-5-meridian-gb20-head.png"));
                p.setMode(AcupointsPanel.Mode.REGION);
                p.selectGroup("head-neck");
                p.selectPoint(DATA.find("GV20"), false);
                size(p, 364, 430);
                shot(p, new File(dir, "1490-6-narrow-head.png"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        prefs.removeNode();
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
