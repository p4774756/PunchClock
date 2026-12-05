package com.example.plugin.peers;

import com.example.ui.AppBranding;
import com.example.ui.CandyTheme;
import com.example.ui.NightTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;
import com.example.ui.UiScrollSpeed;
import com.example.ui.WindowChrome;

import org.junit.Test;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1252 折疊點擊、對話框按鈕字、精確滾輪、標題列 SysHelper。
 */
public class Issue1252DesktopUiTest {

    @Test
    public void collapsibleHeaderTogglesOnLeftMousePressedWithoutClicked() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Font font = UiFonts.chineseBold(13);
            JPanel content = new JPanel();
            JPanel group = PanelFactory.createCollapsibleGroupPanel("共用排程設定", content, font, false);
            assertTrue(content.isVisible());
            JPanel header = headerPanel(group);
            JLabel title = findLabel(header, "共用排程設定");
            JLabel toggle = findLabel(header, "▼ 點擊折疊收起");
            assertNotNull(title);
            assertNotNull(toggle);

            header.dispatchEvent(pressed(header, MouseEvent.BUTTON3));
            assertTrue("right click must be ignored", content.isVisible());

            title.dispatchEvent(pressed(title, MouseEvent.BUTTON1));
            assertFalse("left press on title should collapse", content.isVisible());
            assertEquals("► 點擊展開設定", toggle.getText());

            toggle.dispatchEvent(pressed(toggle, MouseEvent.BUTTON1));
            assertTrue(content.isVisible());
            assertEquals("▼ 點擊折疊收起", toggle.getText());
        });
    }

    @Test
    public void nightThemeButtonForegroundIsDarkInk() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            Color fg = UIManager.getColor("Button.foreground");
            assertEquals(NightTheme.INK, fg);
            assertEquals(Color.BLACK, NightTheme.INK);
            int luma = fg.getRed() + fg.getGreen() + fg.getBlue();
            assertTrue("dialog button text must be dark, not white", luma < 80);
            assertNotEquals(NightTheme.PINK_INK, fg);
        });
    }

    @Test
    public void brandingUsesSysHelperAndPixelUtilityIcon() {
        assertEquals("SysHelper", AppBranding.DISPLAY_NAME);
        assertEquals("SysHelper · 小貓  v4.4.11", AppBranding.windowTitle("v4.4.11", "小貓"));
        BufferedImage icon = AppBranding.titleBarIcon();
        assertEquals(16, icon.getWidth());
        assertEquals(16, icon.getHeight());
        // 不是整張透明，也不是純白女孩照：中間應有深藍標題列與黑畫面
        Color title = new Color(icon.getRGB(4, 3), true);
        Color screen = new Color(icon.getRGB(8, 10), true);
        assertTrue("title bar should be navy", title.getBlue() > 80 && title.getRed() < 40);
        assertTrue("screen should be dark", screen.getRed() + screen.getGreen() + screen.getBlue() < 80);
        assertEquals(16, WindowChrome.titleBarIconSize(icon).width);
        assertEquals(16, WindowChrome.titleBarIconSize(icon).height);
    }

    @Test
    public void friendCellPaintsNameThenStatus() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Font main = UiFonts.chinesePlain(13);
            Font bold = UiFonts.chineseBold(13);
            PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
            PeerPanelFactory.createPeerInteractionPanel(refs, main, bold);
            Map<String, Boolean> online = new LinkedHashMap<>();
            online.put("小貓", true);
            Map<String, String> statuses = new LinkedHashMap<>();
            statuses.put("小貓", "弱掃處理中");
            refs.peerTable.putClientProperty(PeerPanelFactory.PEER_ONLINE_CLIENT_KEY, online);
            refs.peerTable.putClientProperty(PeerPanelFactory.PEER_STATUS_TEXTS_KEY, statuses);
            refs.peerTableModel.addRow(new Object[]{"小貓", PeerPanelFactory.PEER_FAVORITE_OFF});
            refs.peerTable.setSize(240, 40);
            refs.peerTable.doLayout();
            JTable table = refs.peerTable;
            Component raw = table.prepareRenderer(table.getCellRenderer(0, 0), 0, 0);
            assertTrue(raw instanceof PeerFriendNameCell);
            PeerFriendNameCell cell = (PeerFriendNameCell) raw;
            assertEquals("小貓", cell.displayId());
            assertEquals("弱掃處理中", cell.statusText());
            assertEquals("弱掃處理中", cell.visibleStatusText());
            // #1278：頭像旁先顯示好友名稱，狀態接在名稱之後。
            assertEquals("小貓", cell.visibleNameText());
            assertEquals(cell.avatarEndX(), cell.nameStartX());
            assertTrue(cell.statusStartX() > cell.nameStartX());

            cell.setBackground(CandyTheme.ROW);
            cell.setSize(table.getColumnModel().getColumn(0).getWidth(), table.getRowHeight());
            BufferedImage image = new BufferedImage(cell.getWidth(), cell.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            try {
                cell.paint(g);
            } finally {
                g.dispose();
            }
            int midY = image.getHeight() / 2;
            boolean sawStatus = false;
            for (int x = cell.statusStartX(); x < image.getWidth(); x++) {
                Color c = new Color(image.getRGB(x, midY), true);
                if (c.getAlpha() > 200 && Math.abs(c.getRed() - PeerFriendNameCell.STATUS_MUTED.getRed()) <= 56
                        && Math.abs(c.getGreen() - PeerFriendNameCell.STATUS_MUTED.getGreen()) <= 56
                        && Math.abs(c.getBlue() - PeerFriendNameCell.STATUS_MUTED.getBlue()) <= 56) {
                    sawStatus = true;
                    break;
                }
            }
            assertTrue("status text should be painted beside the avatar", sawStatus);

            Rectangle rect = table.getCellRect(0, 0, false);
            int y = rect.y + rect.height / 2;
            assertEquals("小貓", table.getToolTipText(new MouseEvent(
                    table, MouseEvent.MOUSE_MOVED, 0L, 0, rect.x + 6, y, 0, false)));
            assertEquals("弱掃處理中", table.getToolTipText(new MouseEvent(
                    table, MouseEvent.MOUSE_MOVED, 0L, 0, rect.x + cell.statusStartX() + 2, y, 0, false)));
        });
    }

    @Test
    public void preciseWheelAccumulatesFractionalPixels() {
        JScrollBar bar = new JScrollBar(SwingConstants.VERTICAL);
        bar.setUnitIncrement(UiScrollSpeed.VERTICAL_UNIT);
        MouseWheelEvent first = precise(bar, 0.4d);
        MouseWheelEvent second = precise(bar, 0.4d);
        int a = UiScrollSpeed.pixelDelta(bar, first);
        int b = UiScrollSpeed.pixelDelta(bar, second);
        // 0.4 * 24 = 9.6 → 9，剩餘 0.6；再 9.6 → 10.2 → 10。合計 19。
        assertEquals(9, a);
        assertEquals(10, b);
        JScrollBar fresh = new JScrollBar(SwingConstants.VERTICAL);
        fresh.setUnitIncrement(UiScrollSpeed.VERTICAL_UNIT);
        int small = UiScrollSpeed.pixelDelta(fresh, precise(fresh, 0.1d));
        assertEquals(2, small); // 2.4 → 2，不會一次跳 24
        JScrollBar notch = new JScrollBar(SwingConstants.VERTICAL);
        notch.setUnitIncrement(UiScrollSpeed.VERTICAL_UNIT);
        MouseWheelEvent full = new MouseWheelEvent(
                notch, MouseWheelEvent.MOUSE_WHEEL, System.currentTimeMillis(),
                0, 0, 0, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1);
        // wheelRotation=1 且 precise 預設為 1.0，應走 24px 而不是 unitsToScroll=3
        assertEquals(UiScrollSpeed.VERTICAL_UNIT, UiScrollSpeed.pixelDelta(notch, full));
    }

    private static MouseWheelEvent precise(Component source, double rotation) {
        return new MouseWheelEvent(
                source, MouseWheelEvent.MOUSE_WHEEL, System.currentTimeMillis(),
                0, 0, 0, 0, 0, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 0, rotation);
    }

    private static MouseEvent pressed(Component source, int button) {
        return new MouseEvent(
                source, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                0, 5, 5, 1, false, button);
    }

    private static JPanel headerPanel(JPanel group) {
        java.awt.LayoutManager layout = group.getLayout();
        if (layout instanceof java.awt.BorderLayout) {
            Component north = ((java.awt.BorderLayout) layout).getLayoutComponent(java.awt.BorderLayout.NORTH);
            assertTrue(north instanceof JPanel);
            return (JPanel) north;
        }
        throw new AssertionError("expected BorderLayout");
    }

    private static JLabel findLabel(JPanel header, String text) {
        for (Component child : header.getComponents()) {
            if (child instanceof JLabel && text.equals(((JLabel) child).getText())) {
                return (JLabel) child;
            }
        }
        return null;
    }
}
