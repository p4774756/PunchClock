package com.example.plugin.peers;

import com.example.ui.CandyTheme;
import com.example.ui.NightTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JTable;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 好友表「好友」欄畫頭像、好友名稱與狀態（#1278）；過長狀態以省略號裁切，
 * 名稱與狀態區的 tooltip 分開（完整名稱／完整狀態）。
 */
public class Issue858PeerStatusMarqueeTest {

    private static final int COL_W = 180;
    private static final Color STATUS_MUTED = PeerFriendNameCell.STATUS_MUTED;
    private static final Color STATUS_HIGH = PeerFriendNameCell.STATUS_HIGH;

    @Test
    public void noStatusShowsAvatarAndName() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerTableFixture fx = build(new RowSpec("AA123", "", true), COL_W);
            assertEquals(30, fx.table.getRowHeight());
            assertFalse(fx.nameCell(0).needsStatusMarquee());
            assertEquals("AA123", fx.nameCell(0).displayId());
            assertEquals("", fx.nameCell(0).statusText());
            assertEquals("", fx.nameCell(0).visibleStatusText());
            BufferedImage shot = paintNameCell(fx, 0, false);
            maybeWrite(shot, "no-status");
            // #1278：沒有狀態時只畫名稱（沒有暱稱就退回裝置名稱）。
            assertEquals("AA123", fx.nameCell(0).visibleNameText());
            PeerTableFixture withStatus = build(new RowSpec("BB456", "忙碌", true), COL_W);
            assertEquals(fx.table.getRowHeight(), withStatus.table.getRowHeight());
        });
    }

    @Test
    public void shortStatusVisibleOnUnselectedAndSelectedRowsAfterName() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerTableFixture fx = build(new RowSpec("小貓", "弱掃處理中", true), COL_W);
            PeerFriendNameCell cell = fx.nameCell(0);
            assertEquals("弱掃處理中", cell.statusText());
            assertEquals("弱掃處理中", cell.visibleStatusText());
            assertEquals(cell.avatarEndX(), cell.nameStartX());
            assertEquals("小貓", cell.visibleNameText());
            assertTrue(cell.statusStartX() > cell.nameStartX());
            assertFalse(cell.needsStatusMarquee());

            BufferedImage unselected = paintNameCell(fx, 0, false);
            maybeWrite(unselected, "short-status-unselected");
            assertTrue("unselected status should be dark on white",
                    paintsColorBeyondBadge(unselected, STATUS_MUTED, 56));

            fx.table.setRowSelectionInterval(0, 0);
            BufferedImage selected = paintNameCell(fx, 0, true);
            maybeWrite(selected, "short-status-selected");
            assertTrue("selected status should be white on navy",
                    paintsColorBeyondBadge(selected, STATUS_HIGH, 56));

            // #1278：不同好友名稱、相同狀態：頭像右側畫面應不同，證明名稱有畫出來。
            PeerTableFixture other = build(new RowSpec("ZZZZLONGNAME", "弱掃處理中", true), COL_W);
            BufferedImage otherShot = paintNameCell(other, 0, false);
            assertFalse("friend name should be painted beside the avatar",
                    textRegionSimilar(unselected, otherShot));
        });
    }

    @Test
    public void longStatusIsEllipsizedInCell() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String status = "一二三四五六七八九十長長長長長長";
            PeerTableFixture fx = build(new RowSpec("yes123Mac", status, true), 130);
            PeerFriendNameCell cell = fx.nameCell(0);
            String visible = cell.visibleStatusText();
            assertEquals(status, cell.statusText());
            assertNotEquals(status, visible);
            assertTrue(visible.endsWith("…"));
            assertFalse(visible.contains("yes123Mac"));
            assertEquals(30, fx.table.getRowHeight());
            assertFalse(cell.needsStatusMarquee());

            BufferedImage shot = paintNameCell(fx, 0, false);
            maybeWrite(shot, "long-status-ellipsis");
            assertTrue("truncated status still uses status color",
                    paintsColorBeyondBadge(shot, STATUS_MUTED, 56));
        });
    }

    @Test
    public void splitTooltipsOnAvatarAndStatus() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String status = "弱掃處理中";
            PeerTableFixture fx = build(new RowSpec("小貓", status, true), COL_W);
            PeerFriendNameCell cell = fx.nameCell(0);
            int midY = fx.table.getRowHeight() / 2;
            Rectangle rect = fx.table.getCellRect(0, 0, false);

            String avatarTip = fx.table.getToolTipText(mouse(fx.table, rect.x + 6, rect.y + midY));
            assertEquals("小貓", avatarTip);
            assertFalse(avatarTip.contains(status));
            assertFalse(avatarTip.contains("·"));

            int statusX = rect.x + cell.statusStartX() + 2;
            String statusTip = fx.table.getToolTipText(mouse(fx.table, statusX, rect.y + midY));
            assertEquals(status, statusTip);
            assertFalse(statusTip.contains("小貓"));

            assertEquals("小貓", cell.tooltipForX(2));
            assertEquals(status, cell.tooltipForX(cell.statusStartX() + 1));
        });
    }

    @Test
    public void emptyStatusTooltipIsNullBesideAvatar() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerTableFixture fx = build(new RowSpec("AA123", "", true), COL_W);
            PeerFriendNameCell cell = fx.nameCell(0);
            Rectangle rect = fx.table.getCellRect(0, 0, false);
            int midY = fx.table.getRowHeight() / 2;
            assertEquals("AA123", fx.table.getToolTipText(mouse(fx.table, rect.x + 6, rect.y + midY)));
            assertNull(fx.table.getToolTipText(mouse(fx.table, rect.x + cell.statusStartX() + 8, rect.y + midY)));
            assertNull(cell.tooltipForX(cell.statusStartX() + 8));
        });
    }

    @Test
    public void longStatusTooltipShowsFullTextOverStatusArea() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String status = "一二三四五六七八九十長長長長長長";
            PeerTableFixture fx = build(new RowSpec("yes123Mac", status, true), 130);
            PeerFriendNameCell cell = fx.nameCell(0);
            Rectangle rect = fx.table.getCellRect(0, 0, false);
            int midY = fx.table.getRowHeight() / 2;

            assertEquals("yes123Mac", fx.table.getToolTipText(mouse(fx.table, rect.x + 6, rect.y + midY)));
            assertEquals(status, fx.table.getToolTipText(
                    mouse(fx.table, rect.x + cell.statusStartX() + 2, rect.y + midY)));
            assertTrue(cell.visibleStatusText().endsWith("…"));
        });
    }

    @Test
    public void timerStaysStoppedWhenStatusOverflows() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String status = "一二三四五六七八九十長長長長長長";
            PeerTableFixture fx = build(new RowSpec("yes123Mac", status, true), 130);
            PeerStatusMarquee.sync(fx.table);
            assertFalse(PeerStatusMarquee.timerRunning(fx.table));
            assertFalse(fx.nameCell(0).needsStatusMarquee());
        });
    }

    @Test
    public void writeAcceptanceScreenshot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerTableFixture fx = build(
                    COL_W,
                    new RowSpec("小貓", "弱掃處理中", true),
                    new RowSpec("yes123Mac", "一二三四五六七八九十長長長長長長", true),
                    new RowSpec("AA123", "", false));
            fx.table.setRowSelectionInterval(0, 0);
            BufferedImage shot = paintTable(fx, 300);
            maybeWrite(shot, "friend-table-300");
            assertNotNull(shot);
            assertEquals(300, shot.getWidth());
            assertTrue(paintsColor(shot, CandyTheme.ROW_SELECT, 8));
        });
    }

    private static MouseEvent mouse(Component component, int x, int y) {
        return new MouseEvent(component, MouseEvent.MOUSE_MOVED, 0L, 0, x, y, 0, false);
    }

    private static PeerTableFixture build(RowSpec row, int colW) {
        return build(colW, row);
    }

    private static PeerTableFixture build(int colW, RowSpec... rows) {
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);
        PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
        JPanel panel = PeerPanelFactory.createPeerInteractionPanel(refs, main, bold);
        JPanel host = new JPanel();
        host.add(panel);
        Map<String, Boolean> online = new LinkedHashMap<>();
        Map<String, String> statuses = new LinkedHashMap<>();
        for (RowSpec row : rows) {
            online.put(row.id, row.online);
            statuses.put(row.id, row.status);
            refs.peerTableModel.addRow(new Object[]{row.id, PeerPanelFactory.PEER_FAVORITE_OFF});
        }
        refs.peerTable.putClientProperty(PeerPanelFactory.PEER_ONLINE_CLIENT_KEY, online);
        refs.peerTable.putClientProperty(PeerPanelFactory.PEER_STATUS_TEXTS_KEY, statuses);
        NightTheme.apply(refs.peerTable);
        int tableW = Math.max(colW + 56, 300);
        refs.peerTable.setSize(tableW, 30 * Math.max(1, rows.length) + 8);
        refs.peerTable.doLayout();
        if (colW > 0) {
            refs.peerTable.getColumnModel().getColumn(0).setWidth(colW);
        }
        PeerStatusMarquee.sync(refs.peerTable);
        return new PeerTableFixture(refs.peerTable, refs.peerTableScroll);
    }

    private static BufferedImage paintNameCell(PeerTableFixture fx, int row, boolean selected) {
        PeerFriendNameCell cell = fx.nameCell(row);
        int rowH = fx.table.getRowHeight();
        int colW = fx.table.getColumnModel().getColumn(0).getWidth();
        cell.setBackground(selected ? CandyTheme.ROW_SELECT : CandyTheme.ROW);
        cell.setSize(colW, rowH);
        BufferedImage image = new BufferedImage(colW, rowH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            cell.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static BufferedImage paintTable(PeerTableFixture fx, int width) {
        JTable table = fx.table;
        table.setSize(width, table.getRowHeight() * Math.max(1, table.getRowCount()) + 4);
        table.doLayout();
        javax.swing.table.JTableHeader header = table.getTableHeader();
        int headerH = Math.max(22, header.getPreferredSize().height);
        int tableH = table.getRowHeight() * table.getRowCount() + 2;
        header.setSize(width, headerH);
        table.setSize(width, tableH);
        table.doLayout();
        BufferedImage image = new BufferedImage(width, headerH + tableH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, headerH + tableH);
            header.paint(g);
            g.translate(0, headerH);
            table.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static boolean paintsColorBeyondBadge(BufferedImage image, Color target, int tol) {
        int midY = image.getHeight() / 2;
        int start = Math.min(image.getWidth() - 1, 4 + 18 + 8);
        for (int x = start; x < image.getWidth(); x++) {
            Color c = new Color(image.getRGB(x, midY), true);
            if (c.getAlpha() > 200 && colorNear(c, target, tol)) {
                return true;
            }
        }
        return false;
    }

    private static boolean textRegionSimilar(BufferedImage a, BufferedImage b) {
        int midY = Math.min(a.getHeight(), b.getHeight()) / 2;
        int start = Math.min(Math.min(a.getWidth(), b.getWidth()) - 1, 4 + 18 + 8);
        int end = Math.min(a.getWidth(), b.getWidth());
        int compared = 0;
        int close = 0;
        for (int x = start; x < end; x++) {
            Color ca = new Color(a.getRGB(x, midY), true);
            Color cb = new Color(b.getRGB(x, midY), true);
            compared++;
            if (colorNear(ca, cb, 24)) {
                close++;
            }
        }
        return compared > 0 && close * 100 / compared >= 90;
    }

    private static boolean paintsColor(BufferedImage image, Color target, int tol) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                Color c = new Color(image.getRGB(x, y), true);
                if (c.getAlpha() > 200 && colorNear(c, target, tol)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean colorNear(Color a, Color b, int tol) {
        return Math.abs(a.getRed() - b.getRed()) <= tol
                && Math.abs(a.getGreen() - b.getGreen()) <= tol
                && Math.abs(a.getBlue() - b.getBlue()) <= tol;
    }

    private static void maybeWrite(BufferedImage image, String stem) {
        String dirProp = System.getProperty("friendlist.shots", System.getProperty("shotsmed858.dir"));
        if (dirProp == null || dirProp.isBlank()) {
            return;
        }
        try {
            Path dir = Path.of(dirProp);
            Files.createDirectories(dir);
            ImageIO.write(image, "png", dir.resolve(stem + ".png").toFile());
        } catch (Exception ignored) {
            // optional artifact for local verify
        }
    }

    private static final class RowSpec {
        final String id;
        final String status;
        final boolean online;

        RowSpec(String id, String status, boolean online) {
            this.id = id;
            this.status = status;
            this.online = online;
        }
    }

    private static final class PeerTableFixture {
        final JTable table;
        final JScrollPane scroll;

        PeerTableFixture(JTable table, JScrollPane scroll) {
            this.table = table;
            this.scroll = scroll;
        }

        PeerFriendNameCell nameCell(int row) {
            Component cell = table.prepareRenderer(table.getCellRenderer(row, 0), row, 0);
            assertTrue(cell instanceof PeerFriendNameCell);
            return (PeerFriendNameCell) cell;
        }
    }
}
