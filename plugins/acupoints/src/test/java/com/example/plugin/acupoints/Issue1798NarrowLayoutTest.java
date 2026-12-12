package com.example.plugin.acupoints;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JList;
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
import static org.junit.Assert.assertTrue;

/** #1798 縮窄視窗仍維持左欄上下兩欄（不改成上方下拉選單），穴位名稱＋注音不被右側切掉。 */
public class Issue1798NarrowLayoutTest {

    private static final int[] WIDTHS = {340, 364, 380, 480, 560, 640, 720, 900};

    private static Preferences freshPrefs() {
        return Preferences.userRoot().node("island-test/acupoints-1798/" + UUID.randomUUID());
    }

    private static AcupointsPanel panel(int w, int h) throws Exception {
        AcupointsPanel[] out = new AcupointsPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            com.example.ui.NightTheme.installLook(); // 和主程式一樣先裝主題，選取列才是深藍底白字
            out[0] = new AcupointsPanel(AcupointData.load(), freshPrefs());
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

    private static boolean showingIn(Component c, Container root) {
        if (c == null || !c.isVisible() || c.getWidth() <= 0 || c.getHeight() <= 0) {
            return false;
        }
        for (Component k = c; k != null; k = k.getParent()) {
            if (k == root) {
                return true;
            }
            if (!k.isVisible()) {
                return false;
            }
        }
        return false;
    }

    private static boolean hasCombo(Container c) {
        for (Component k : c.getComponents()) {
            if (k instanceof JComboBox) {
                return true;
            }
            if (k instanceof Container && hasCombo((Container) k)) {
                return true;
            }
        }
        return false;
    }

    private static int viewportWidth(JList<?> list) {
        return list.getParent() == null ? list.getWidth() : list.getParent().getWidth();
    }

    /** 每一列「穴名＋注音」畫出來需要的寬度（含 renderer 內距）。 */
    private static int widestRow(JList<AcupointsPanel.Row> list) {
        int max = 0;
        for (int i = 0; i < list.getModel().getSize(); i++) {
            Component c = list.getCellRenderer().getListCellRendererComponent(list, list.getModel().getElementAt(i),
                    i, false, false);
            max = Math.max(max, c.getPreferredSize().width);
        }
        return max;
    }

    private static void selectLung(AcupointsPanel p) {
        p.setMode(AcupointsPanel.Mode.MERIDIAN);
        p.selectGroup("LU");
        p.selectPoint(p.data().find("LU6"), false); // 孔最
    }

    @Test
    public void narrowWindowsKeepBothLeftListsAndNoDropdown() throws Exception {
        for (int w : WIDTHS) {
            AcupointsPanel p = panel(w, 560);
            SwingUtilities.invokeAndWait(() -> {
                selectLung(p);
                resize(p, w, 560);
                assertTrue(w + "：分類清單要看得到", showingIn(p.groupList(), p));
                assertTrue(w + "：穴位清單要看得到", showingIn(p.pointList(), p));
                assertNotNull(w + "：左欄上下分隔線要在", p.leftSplit());
                assertFalse(w + "：不該有分類下拉選單", hasCombo(p));
                assertEquals("LU", p.group().id());
                assertTrue(w + "：分類清單選中肺經", p.groupList().getSelectedValue() != null
                        && "LU".equals(p.groupList().getSelectedValue().id()));
                // 上下兩欄：分類清單在穴位清單上面
                int gy = SwingUtilities.convertPoint(p.groupList(), 0, 0, p).y;
                int py = SwingUtilities.convertPoint(p.pointList(), 0, 0, p).y;
                assertTrue(w + "：分類清單在上、穴位清單在下 " + gy + " / " + py, gy < py);
                // 分類清單在左側
                int gx = SwingUtilities.convertPoint(p.groupList(), 0, 0, p).x;
                assertTrue(w + "：分類清單在左側 " + gx, gx < w / 2);
            });
        }
    }

    @Test
    public void narrowPointListFitsNameAndZhuyin() throws Exception {
        for (int w : WIDTHS) {
            AcupointsPanel p = panel(w, 560);
            SwingUtilities.invokeAndWait(() -> {
                selectLung(p);
                resize(p, w, 560);
                JList<AcupointsPanel.Row> list = p.pointList();
                int need = widestRow(list);
                int have = viewportWidth(list);
                assertTrue(w + "：肺經清單寬度要放得下穴名＋注音 need=" + need + " have=" + have, have >= need);
                assertTrue(w + "：左欄不小於最小寬度 " + list.getWidth(),
                        SwingUtilities.getAncestorOfClass(javax.swing.JSplitPane.class, list).getWidth()
                                >= AcupointsPanel.LEFT_MIN_WIDTH);
                // 全部經絡／部位裡最長的一列（陽陵泉）也要放得下
                int longest = 0;
                for (AcupointsPanel.Mode m : AcupointsPanel.Mode.values()) {
                    p.setMode(m);
                    JList<AcupointData.Group> gl = p.groupList();
                    for (int gi = 0; gi < gl.getModel().getSize(); gi++) {
                        p.selectGroup(gl.getModel().getElementAt(gi).id());
                        longest = Math.max(longest, widestRow(list));
                    }
                }
                resize(p, w, 560);
                assertTrue(w + "：最長穴名＋注音也要放得下 need=" + longest + " have=" + viewportWidth(list),
                        viewportWidth(list) >= longest);
            });
        }
    }

    @Test
    public void narrowFiguresStillVisibleBesideLeftColumn() throws Exception {
        for (int w : new int[] {340, 380, 560, 720}) {
            AcupointsPanel p = panel(w, 560);
            SwingUtilities.invokeAndWait(() -> {
                selectLung(p);
                resize(p, w, 560);
                assertTrue(w + "：正面圖要看得到 " + p.frontView().getWidth(), p.frontView().getWidth() > 40);
                assertTrue(w + "：背面圖要看得到 " + p.backView().getWidth(), p.backView().getWidth() > 40);
                int right = SwingUtilities.convertPoint(p.backView(), p.backView().getWidth(), 0, p).x;
                assertTrue(w + "：背面圖不超出視窗 " + right, right <= w);
            });
        }
    }

    /** 截圖放到 /tmp/shots-1798（或 -Dacu1798.shots=目錄）：寬版與窄版，肺經＋孔最選中，檢查選取列對比。 */
    @Test
    public void writesWideAndNarrowShots() throws Exception {
        String base = System.getProperty("acu1798.shots", "/tmp/shots-1798");
        File dir = new File(base);
        dir.mkdirs();
        int[][] sizes = {{900, 640}, {720, 600}, {560, 600}, {380, 560}, {340, 520}};
        for (int[] s : sizes) {
            AcupointsPanel p = panel(s[0], s[1]);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    selectLung(p);
                    resize(p, s[0], s[1]);
                    shot(p, new File(dir, "lung-" + s[0] + "x" + s[1] + ".png"));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
        assertTrue(new File(dir, "lung-560x600.png").length() > 5_000);
    }

    private static void shot(AcupointsPanel p, File f) throws Exception {
        layout(p);
        BufferedImage img = new BufferedImage(p.getWidth(), p.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(com.example.ui.CandyTheme.PANEL);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        p.paint(g);
        g.dispose();
        ImageIO.write(img, "png", f);
    }
}
