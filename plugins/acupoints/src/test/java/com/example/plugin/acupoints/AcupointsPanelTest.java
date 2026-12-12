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
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1462 分頁行為：切換依部位／依經絡、亮點、詳情（取穴在最上面）、點圖選穴、搜尋、記住上次選擇。 */
public class AcupointsPanelTest {

    private static Preferences freshPrefs() {
        return Preferences.userRoot().node("island-test/acupoints-1462/" + UUID.randomUUID());
    }

    private static AcupointsPanel panel(Preferences prefs) throws Exception {
        return panel(prefs, 900, 640);
    }

    private static AcupointsPanel panel(Preferences prefs, int w, int h) throws Exception {
        AcupointsPanel[] out = new AcupointsPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            out[0] = new AcupointsPanel(AcupointData.load(), prefs);
            com.example.ui.NightTheme.apply(out[0]); // 和主程式一樣套主題，截圖才準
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

    @Test
    public void defaultsToHeadNeckRegionWithAllPointsLit() throws Exception {
        AcupointsPanel p = panel(freshPrefs());
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(AcupointsPanel.Mode.REGION, p.mode());
            assertEquals("head-neck", p.group().id());
            assertEquals(33, p.pointList().getModel().getSize());
            assertEquals(12, p.groupList().getModel().getSize());
            assertNull(p.selected());
            assertEquals(AcupointsPanel.EMPTY_DETAIL, p.locText());
            int marks = p.frontView().litMarkCount() + p.backView().litMarkCount();
            assertTrue("頭頸部的點要亮在正面和背面：" + marks, p.frontView().litMarkCount() > 20 && p.backView().litMarkCount() > 5);
        });
    }

    @Test
    public void selectingPointShowsLocationFirstAndFlashes() throws Exception {
        AcupointsPanel p = panel(freshPrefs());
        SwingUtilities.invokeAndWait(() -> {
            p.selectPoint("GV20");
            assertEquals("GV20", p.selected().code());
            assertEquals(p.data().find("GV20").loc(), p.locText());
            assertTrue(p.nameText().startsWith("百會"));
            assertTrue(p.nameText().contains("ㄅㄞˇ ㄏㄨㄟˋ"));
            assertTrue(p.meridianText().contains("督脈"));
            assertTrue(p.fxText().startsWith("主治："));
            assertTrue("選中會閃一下", p.frontView().flashing() || p.backView().flashing());
            assertEquals(0, p.pointList().getSelectedIndex());
        });
    }

    @Test
    public void meridianModeListsStomachInHandoutOrder() throws Exception {
        AcupointsPanel p = panel(freshPrefs());
        SwingUtilities.invokeAndWait(() -> {
            p.setMode(AcupointsPanel.Mode.MERIDIAN);
            assertEquals(15, p.groupList().getModel().getSize());
            p.selectGroup("ST");
            assertEquals("ST", p.group().id());
            assertEquals(p.data().meridian("ST").codes().size(), p.pointList().getModel().getSize());
            assertEquals("承泣", p.pointList().getModel().getElementAt(0).point.name());
            p.setMode(AcupointsPanel.Mode.REGION);
            assertEquals("切回依部位，回到上次的區", "head-neck", p.group().id());
        });
    }

    @Test
    public void backRegionShowsShuPointsUnderHeader() throws Exception {
        AcupointsPanel p = panel(freshPrefs());
        SwingUtilities.invokeAndWait(() -> {
            p.selectGroup("back");
            assertEquals(4 + 1 + 13, p.pointList().getModel().getSize());
            assertTrue(p.pointList().getModel().getElementAt(4).isHeader());
            assertEquals("大杼", p.pointList().getModel().getElementAt(5).point.name());
            assertTrue(p.backView().litMarkCount() >= 30);
            assertEquals("#1532 換區自動選第一個穴", p.pointList().getModel().getElementAt(0).point, p.selected());
            p.pointList().setSelectedIndex(4); // 小標題不能選
            assertEquals(p.pointList().getModel().getElementAt(0).point, p.selected());
            assertEquals(0, p.pointList().getSelectedIndex());
        });
    }

    @Test
    public void clickingDotOnFigurePicksPoint() throws Exception {
        AcupointsPanel p = panel(freshPrefs());
        SwingUtilities.invokeAndWait(() -> {
            p.selectGroup("knee");
            layout(p); // #1490 預設在頭頸特寫，換回正背面後要重新排版
            layout(p);
            FigureView back = p.backView();
            AcupointData.Point weizhong = p.data().find("BL40");
            java.awt.Point s = back.screenPoint(weizhong.marks().get(0));
            AcupointData.Point hit = back.pointAt(s.x + 2, s.y - 1);
            assertSame(weizhong, hit);
            assertTrue("離點太遠不算", back.pointAt(s.x + 60, s.y + 60) != weizhong);
        });
    }

    @Test
    public void searchFiltersAcrossAllPointsIncludingZhuyin() throws Exception {
        AcupointsPanel p = panel(freshPrefs());
        SwingUtilities.invokeAndWait(() -> {
            p.setSearchText("ㄗㄨˊ ㄙㄢ");
            assertEquals("足三里", p.pointList().getModel().getElementAt(0).point.name());
            assertEquals(-1, p.groupList().getSelectedIndex());
            p.setSearchText("");
            assertEquals("清空搜尋回到原本的區", 33, p.pointList().getModel().getSize());
        });
    }

    @Test
    public void remembersModeGroupAndPoint() throws Exception {
        Preferences prefs = freshPrefs();
        AcupointsPanel first = panel(prefs);
        SwingUtilities.invokeAndWait(() -> {
            first.setMode(AcupointsPanel.Mode.MERIDIAN);
            first.selectGroup("ST");
            first.selectPoint("ST36");
        });
        AcupointsPanel again = panel(prefs);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(AcupointsPanel.Mode.MERIDIAN, again.mode());
            assertEquals("ST", again.group().id());
            assertNotNull(again.selected());
            assertEquals("ST36", again.selected().code());
            assertFalse("重開不閃", again.frontView().flashing());
        });
        prefs.removeNode();
    }

    /** 產生 PR 用的截圖（target/acupoints-shots/），順便確認整個分頁畫得出來。 */
    @Test
    public void rendersShots() throws Exception {
        File dir = new File("target/acupoints-shots");
        dir.mkdirs();
        AcupointsPanel p = panel(freshPrefs());
        SwingUtilities.invokeAndWait(() -> {
            try {
                p.selectGroup("head-neck");
                p.selectPoint(p.data().find("GV20"), false);
                shot(p, new File(dir, "1-region-head-neck.png"));
                p.setMode(AcupointsPanel.Mode.MERIDIAN);
                p.selectGroup("ST");
                p.selectPoint(p.data().find("ST36"), false);
                shot(p, new File(dir, "2-meridian-stomach.png"));
                p.setMode(AcupointsPanel.Mode.REGION);
                p.selectGroup("back");
                p.selectPoint(p.data().find("BL43"), false);
                shot(p, new File(dir, "3-region-back.png"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        assertTrue(new File(dir, "3-region-back.png").length() > 10_000);
    }

    @Test
    public void narrowDefaultWindowKeepsLeftTwoListsAndStillShowsBothFigures() throws Exception {
        File dir = new File("target/acupoints-shots");
        dir.mkdirs();
        AcupointsPanel p = panel(freshPrefs(), 364, 430);
        SwingUtilities.invokeAndWait(() -> {
            try {
                assertTrue("#1798 窄視窗也維持左欄上下兩欄", p.wideLayout());
                assertTrue("#1798 分類清單仍在左邊", p.groupList().isShowing() || p.groupList().getWidth() > 0);
                p.selectGroup("knee");
                p.selectPoint(p.data().find("BL40"), false);
                resize(p, 364, 430);
                // #1798 窄視窗左欄保留寬度，圖依剩下空間縮小，只要仍清楚看得到即可
                assertTrue("正面圖要看得到 " + p.frontView().imageBounds(), p.frontView().imageBounds().height > 60);
                assertTrue("背面圖要看得到 " + p.backView().imageBounds(), p.backView().imageBounds().height > 60);
                shot(p, new File(dir, "4-narrow-knee.png"));
                resize(p, 900, 640);
                assertTrue(p.wideLayout());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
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
    }
}
