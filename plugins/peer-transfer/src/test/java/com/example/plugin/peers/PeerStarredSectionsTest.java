package com.example.plugin.peers;

import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;
import com.example.service.HeartbeatService.PeerInfo;
import com.example.ui.CandyTheme;
import com.example.ui.NightTheme;
import com.example.ui.UiFonts;
import org.junit.Test;

import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 好友列表：有星號好友時拆成「★ 常用聯絡人」／「其他好友」兩段標題列，標題列不可選取、鍵盤會跳過。 */
public class PeerStarredSectionsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static PeerInfo peer(String id, boolean online) {
        return new PeerInfo(id, online ? "ONLINE" : "OFFLINE", "1", 0, 0, "", "");
    }

    private static final class Fx {
        final FriendsController controller;
        final JTable table;

        Fx() {
            Object host = Proxy.newProxyInstance(PeerStarredSectionsTest.class.getClassLoader(),
                    new Class<?>[]{com.example.plugin.host.PeerHost.class}, new InvocationHandler() {
                        final HeartbeatService hb = new HeartbeatService();
                        final CloudConfig config = new CloudConfig();

                        @Override
                        public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                            switch (method.getName()) {
                                case "heartbeatService":
                                    return hb;
                                case "config":
                                    return config;
                                case "cloudChecked":
                                    return Boolean.TRUE;
                                case "suppressConfigSave":
                                    return Boolean.FALSE;
                                case "serverRefs":
                                    return new com.example.ui.PanelFactory.ServerConfigRefs();
                                case "tasks":
                                    return (java.util.function.Supplier<?>) List::of;
                                case "baseIcons":
                                    return List.of();
                                default:
                                    Class<?> rt = method.getReturnType();
                                    if (rt == boolean.class) {
                                        return Boolean.FALSE;
                                    }
                                    if (rt == int.class) {
                                        return 0;
                                    }
                                    return null;
                            }
                        }
                    });
            controller = new FriendsController((com.example.plugin.host.PeerHost) host);
            controller.heartbeatService.setClientId("me");
            NightTheme.installLook();
            controller.buildPanel(() -> {
            });
            table = controller.peerRefs.peerTable;
            table.setSize(400, 400);
        }

        List<String> rows() {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < table.getRowCount(); i++) {
                Object v = table.getModel().getValueAt(i, 0);
                Object star = table.getModel().getValueAt(i, 1);
                out.add(v instanceof PeerSectionHeader ? "[" + v + "]" : v + " " + star);
            }
            return out;
        }

        String selectedId() {
            return controller.getSelectedPeerClientId();
        }

        void select(String id) {
            for (int i = 0; i < table.getRowCount(); i++) {
                if (id.equals(PeerSections.friendIdAt(table, i))) {
                    table.setRowSelectionInterval(i, i);
                    return;
                }
            }
            throw new AssertionError("no row " + id);
        }

        int rowOf(String id) {
            for (int i = 0; i < table.getRowCount(); i++) {
                if (id.equals(PeerSections.friendIdAt(table, i))) {
                    return i;
                }
            }
            return -1;
        }

        void setField(String name, Object value) {
            try {
                java.lang.reflect.Field f = table.getClass().getDeclaredField(name);
                f.setAccessible(true);
                f.set(table, value);
            } catch (ReflectiveOperationException ex) {
                throw new RuntimeException(ex);
            }
        }

        /** 模擬鍵盤：設定按鍵後執行 JTable 對應的選取動作（headless 下不能真的送滑鼠事件）。 */
        void key(int keyCode) {
            String action;
            switch (keyCode) {
                case KeyEvent.VK_DOWN: action = "selectNextRow"; break;
                case KeyEvent.VK_UP: action = "selectPreviousRow"; break;
                case KeyEvent.VK_HOME: action = "selectFirstRow"; break;
                case KeyEvent.VK_END: action = "selectLastRow"; break;
                case KeyEvent.VK_PAGE_UP: action = "scrollUpChangeSelection"; break;
                case KeyEvent.VK_PAGE_DOWN: action = "scrollDownChangeSelection"; break;
                default: throw new IllegalArgumentException();
            }
            javax.swing.Action a = table.getActionMap().get(action);
            if (a == null) {
                throw new AssertionError("no action " + action);
            }
            setField("peerLastNavKey", keyCode);
            try {
                a.actionPerformed(new java.awt.event.ActionEvent(table, java.awt.event.ActionEvent.ACTION_PERFORMED, action));
            } finally {
                setField("peerLastNavKey", -1);
            }
        }

        /** 模擬滑鼠點在某一列：BasicTableUI 在 mousePressed 會呼叫 changeSelection。 */
        void mouseSelect(int row) {
            setField("peerMouseSelecting", Boolean.TRUE);
            try {
                table.changeSelection(row, 0, false, false);
            } finally {
                setField("peerMouseSelecting", Boolean.FALSE);
            }
        }

        void click(int row, int column, int clickCount) {
            mouseSelect(row);
            Rectangle r = table.getCellRect(row, column, true);
            int x = r.x + r.width / 2;
            int y = r.y + r.height / 2;
            table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                    x, y, clickCount, false, MouseEvent.BUTTON1));
        }
    }

    private static final List<PeerInfo> FIVE = Arrays.asList(
            peer("AA123", true), peer("yes123", true), peer("言承旭", true),
            peer("yes123Mac", true), peer("筆電", true));

    @Test
    public void noStarredFriendsKeepsFlatList() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.onPeers(FIVE);
            assertEquals(Arrays.asList("AA123 ☆", "yes123 ☆", "言承旭 ☆", "yes123Mac ☆", "筆電 ☆"), fx.rows());
            assertTrue(PeerSections.headerRows(fx.table).isEmpty());
        });
    }

    @Test
    public void mixedStarredShowsTwoSectionsWithCounts() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.favoritePeerIds.add("言承旭");
            fx.controller.onPeers(FIVE);
            assertEquals(Arrays.asList("[★ 常用聯絡人（1）]", "言承旭 ★", "[其他好友（4）]",
                    "AA123 ☆", "yes123 ☆", "yes123Mac ☆", "筆電 ☆"), fx.rows());
            assertEquals("", fx.table.getModel().getValueAt(0, 1));
            assertEquals("", fx.table.getModel().getValueAt(2, 1));
            assertNull("標題列不是好友", PeerSections.friendIdAt(fx.table, 0));
            assertNull("標題列不是好友", PeerSections.friendIdAt(fx.table, 2));
            assertEquals("言承旭", PeerSections.friendIdAt(fx.table, 1));
        });
    }

    @Test
    public void offlineStarredFriendStillGoesIntoStarredSection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.favoritePeerIds.add("筆電");
            fx.controller.onPeers(Arrays.asList(peer("AA123", true), peer("筆電", false), peer("yes123", false)));
            assertEquals(Arrays.asList("[★ 常用聯絡人（1）]", "筆電 ★", "[其他好友（2）]", "AA123 ☆", "yes123 ☆"),
                    fx.rows());
        });
    }

    @Test
    public void allStarredShowsOnlyStarredSection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.favoritePeerIds.addAll(Arrays.asList("AA123", "言承旭"));
            fx.controller.onPeers(Arrays.asList(peer("AA123", true), peer("言承旭", false)));
            assertEquals(Arrays.asList("[★ 常用聯絡人（2）]", "AA123 ★", "言承旭 ★"), fx.rows());
        });
    }

    @Test
    public void togglingStarUpdatesSectionsAndKeepsSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.onPeers(FIVE);
            fx.select("yes123");
            // 點 yes123 的星號欄
            fx.click(fx.rowOf("yes123"), 1, 1);
            assertEquals(Arrays.asList("[★ 常用聯絡人（1）]", "yes123 ★", "[其他好友（4）]",
                    "AA123 ☆", "言承旭 ☆", "yes123Mac ☆", "筆電 ☆"), fx.rows());
            assertEquals("加星號後仍選著同一位好友", "yes123", fx.selectedId());

            // 再點一次取消：回到平面列表
            fx.click(fx.rowOf("yes123"), 1, 1);
            // 取消星號後回到平面列表（順序沿用上一次的排列，重新整理後回到原本順序）
            assertTrue(PeerSections.headerRows(fx.table).isEmpty());
            assertEquals(5, fx.table.getRowCount());
            assertEquals("yes123", fx.selectedId());
            fx.controller.onPeers(FIVE);
            assertEquals(Arrays.asList("AA123 ☆", "yes123 ☆", "言承旭 ☆", "yes123Mac ☆", "筆電 ☆"), fx.rows());
            assertEquals("yes123", fx.selectedId());

            // 重新整理（心跳再送一次列表）保留選取
            fx.controller.favoritePeerIds.add("筆電");
            fx.controller.onPeers(FIVE);
            assertEquals("yes123", fx.selectedId());
            assertEquals("[其他好友（4）]", fx.rows().get(2));
        });
    }

    @Test
    public void clickingHeaderRowKeepsSelectionAndDoesNotToggleStar() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.favoritePeerIds.add("言承旭");
            fx.controller.onPeers(FIVE);
            fx.select("yes123");
            fx.click(0, 0, 1);
            assertEquals("yes123", fx.selectedId());
            fx.click(2, 0, 2);
            assertEquals("雙擊標題列不改變選取", "yes123", fx.selectedId());
            fx.click(0, 1, 1);
            fx.click(2, 1, 1);
            assertEquals("點標題列的星號欄不會加星號", Arrays.asList("言承旭"),
                    new ArrayList<>(fx.controller.favoritePeerIds));
            assertEquals("yes123", fx.selectedId());
            fx.table.clearSelection();
            fx.click(0, 0, 1);
            assertEquals(-1, fx.table.getSelectedRow());
        });
    }

    @Test
    public void keyboardNavigationSkipsHeaderRows() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.favoritePeerIds.add("言承旭");
            fx.controller.onPeers(FIVE);
            JTable t = fx.table;
            fx.select("言承旭");
            fx.key(KeyEvent.VK_DOWN);
            assertEquals("往下跳過「其他好友」標題", "AA123", fx.selectedId());
            fx.key(KeyEvent.VK_UP);
            assertEquals("往上跳過「其他好友」標題", "言承旭", fx.selectedId());
            fx.key(KeyEvent.VK_UP);
            assertEquals("最上面的好友再往上不會停在標題", "言承旭", fx.selectedId());
            fx.key(KeyEvent.VK_HOME);
            assertEquals("言承旭", fx.selectedId());
            fx.key(KeyEvent.VK_END);
            assertEquals("筆電", fx.selectedId());
            fx.key(KeyEvent.VK_DOWN);
            assertEquals("筆電", fx.selectedId());
            fx.key(KeyEvent.VK_PAGE_UP);
            assertFalse(PeerSections.isHeaderRow(t, t.getSelectedRow()));
            fx.key(KeyEvent.VK_HOME);
            fx.key(KeyEvent.VK_PAGE_DOWN);
            assertFalse(PeerSections.isHeaderRow(t, t.getSelectedRow()));
            assertNotNull(fx.selectedId());

            // 沒有選取時按 ↓ 從第一位好友開始，不會落在標題
            t.clearSelection();
            fx.key(KeyEvent.VK_DOWN);
            assertFalse(PeerSections.isHeaderRow(t, t.getSelectedRow()));
        });
    }

    @Test
    public void keyboardTargetHelperHandlesEdges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.favoritePeerIds.add("言承旭");
            fx.controller.onPeers(FIVE);
            JTable t = fx.table;
            // rows: 0 header, 1 言承旭, 2 header, 3 AA123, 4 yes123, 5 yes123Mac, 6 筆電
            assertEquals(1, PeerSections.keyboardTarget(t, 1, 0, KeyEvent.VK_HOME));
            assertEquals(1, PeerSections.keyboardTarget(t, 3, 2, KeyEvent.VK_UP));
            assertEquals(3, PeerSections.keyboardTarget(t, 1, 2, KeyEvent.VK_DOWN));
            assertEquals(6, PeerSections.keyboardTarget(t, 3, 6, KeyEvent.VK_END));
            assertEquals(1, PeerSections.keyboardTarget(t, 4, 0, KeyEvent.VK_PAGE_UP));
            assertEquals(3, PeerSections.keyboardTarget(t, 1, 2, KeyEvent.VK_PAGE_DOWN));
            assertEquals(1, PeerSections.keyboardTarget(t, -1, 0, KeyEvent.VK_DOWN));
        });
    }

    private static double luminance(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < v.length; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    @Test
    public void sectionHeaderColorsAreReadableOnCurrentTheme() {
        Color bg = PeerSections.headerBackground();
        String theme = PeerSections.bbsTheme() ? "BBS" : "classic";
        assertTrue(theme + " ★ 常用聯絡人 " + contrast(PeerSections.starredHeaderInk(), bg),
                contrast(PeerSections.starredHeaderInk(), bg) >= 4.5);
        assertTrue(theme + " 其他好友 " + contrast(PeerSections.otherHeaderInk(), bg),
                contrast(PeerSections.otherHeaderInk(), bg) >= 4.5);
        assertTrue(theme + " 分隔線 " + contrast(PeerSections.dividerColor(), bg),
                contrast(PeerSections.dividerColor(), bg) >= 3.0);
        assertTrue(theme + " 選取列文字 " + contrast(CandyTheme.PINK_INK, CandyTheme.ROW_SELECT),
                contrast(CandyTheme.PINK_INK, CandyTheme.ROW_SELECT) >= 4.5);
        System.out.println("theme=" + theme + " starred=" + contrast(PeerSections.starredHeaderInk(), bg)
                + " other=" + contrast(PeerSections.otherHeaderInk(), bg)
                + " divider=" + contrast(PeerSections.dividerColor(), bg));
    }

    @Test
    public void sectionHeaderPaletteReadableOnBothThemes() {
        // 直接檢查兩套配色常數（不依賴測試 JVM 的主題）。
        Color bbsBg = new Color(0x1B, 0x24, 0x33);
        Color classicBg = new Color(0xDC, 0xE3, 0xEE);
        assertTrue(contrast(new Color(0xFF, 0xD0, 0x60), bbsBg) >= 4.5);
        assertTrue(contrast(new Color(0x5E, 0xE6, 0xE6), bbsBg) >= 4.5);
        assertTrue(contrast(new Color(0x6B, 0x45, 0x00), classicBg) >= 4.5);
        assertTrue(contrast(new Color(0x00, 0x00, 0x80), classicBg) >= 4.5);
    }

    @Test
    public void headerRowRendersSectionStripNotFriendCell() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fx fx = new Fx();
            fx.controller.favoritePeerIds.add("言承旭");
            fx.controller.onPeers(FIVE);
            Component c = fx.table.prepareRenderer(fx.table.getCellRenderer(0, 0), 0, 0);
            assertFalse("標題列不用好友名稱元件（不畫頭像）", c instanceof PeerFriendNameCell);
            fx.controller.peerRefs.peerTable.setRowSelectionInterval(1, 1);
            Component sel = fx.table.prepareRenderer(fx.table.getCellRenderer(1, 0), 1, 0);
            assertEquals(CandyTheme.ROW_SELECT, sel.getBackground());
        });
    }
}
