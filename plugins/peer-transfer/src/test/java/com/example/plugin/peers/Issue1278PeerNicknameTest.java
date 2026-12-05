package com.example.plugin.peers;

import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import org.junit.Test;

import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1278：好友清單在頭像旁顯示名稱，過長以 … 截斷並用 tooltip 顯示全名。 */
public class Issue1278PeerNicknameTest {

    @Test
    public void displayNamePrefersNicknameThenDeviceName() {
        assertEquals("阿明", PeerFriendNameCell.displayName("阿明", "DESKTOP-01"));
        assertEquals("DESKTOP-01", PeerFriendNameCell.displayName("  ", "DESKTOP-01"));
        assertEquals("DESKTOP-01", PeerFriendNameCell.displayName(null, " DESKTOP-01 "));
    }

    private static PeerFriendNameCell cell(String id, String status, int tableWidth) {
        PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
        PeerPanelFactory.createPeerInteractionPanel(refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
        Map<String, Boolean> online = new LinkedHashMap<>();
        online.put(id, true);
        Map<String, String> statuses = new LinkedHashMap<>();
        statuses.put(id, status);
        refs.peerTable.putClientProperty(PeerPanelFactory.PEER_ONLINE_CLIENT_KEY, online);
        refs.peerTable.putClientProperty(PeerPanelFactory.PEER_STATUS_TEXTS_KEY, statuses);
        refs.peerTableModel.addRow(new Object[]{id, PeerPanelFactory.PEER_FAVORITE_OFF});
        refs.peerTable.setSize(tableWidth, 40);
        refs.peerTable.doLayout();
        JTable table = refs.peerTable;
        Component raw = table.prepareRenderer(table.getCellRenderer(0, 0), 0, 0);
        return (PeerFriendNameCell) raw;
    }

    @Test
    public void shortNameShownInFullBesideAvatar() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerFriendNameCell c = cell("小貓", "", 260);
            assertEquals("小貓", c.visibleNameText());
            assertEquals("小貓", c.tooltipForX(c.nameStartX() + 2));
        });
    }

    @Test
    public void longNameIsEllipsizedAtNarrowWidthAndTooltipShowsFullName() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String longName = "研發部超級長長長長長長的裝置名稱-DESKTOP-ABCDEFG";
            PeerFriendNameCell c = cell(longName, "開會中", 150);
            String visible = c.visibleNameText();
            assertTrue(visible, visible.endsWith("…"));
            assertTrue(visible.length() < longName.length());
            assertEquals(longName, c.tooltipForX(c.nameStartX() + 2));
            // 狀態仍有位置，不被名稱擠掉
            assertTrue(c.statusStartX() > c.nameStartX());
            assertEquals("開會中", c.tooltipForX(c.statusStartX() + 1));
            assertTrue("cell must not ask to be wider than its column",
                    c.getPreferredSize().width <= Math.max(1, 150));
        });
    }

    @Test
    public void nameAndStatusBothVisibleWhenRoomy() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerFriendNameCell c = cell("小貓", "弱掃處理中", 320);
            assertEquals("小貓", c.visibleNameText());
            assertEquals("弱掃處理中", c.visibleStatusText());
        });
    }
}
