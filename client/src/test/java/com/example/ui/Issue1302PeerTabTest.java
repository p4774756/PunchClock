package com.example.ui;

import com.example.plugin.builtin.PeerTransferPlugin;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1302 好友傳檔頁：單捲軸、底部按鈕、可收合我的身分、離線變灰、窄星號欄。 */
public class Issue1302PeerTabTest {

    @Test
    public void pluginFillsHeightSoOnlyTheTableScrolls() {
        assertTrue(new PeerTransferPlugin(new PanelFactory.PeerInteractionRefs(), () -> { }).fillsHeight());
    }

    @Test
    public void identityCardStartsCollapsedAndToggles() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.PeerInteractionRefs refs = refs();
            assertNotNull(refs.identityToggle);
            assertFalse(refs.identityBody.isVisible());
            assertEquals("▸ 我的身分", refs.identityToggle.getText());
            refs.identityToggle.doClick();
            assertTrue(refs.identityBody.isVisible());
            assertEquals("▾ 我的身分", refs.identityToggle.getText());
            refs.identityToggle.doClick();
            assertFalse(refs.identityBody.isVisible());
            // 身分欄位都收在卡片裡
            assertTrue(SwingUtilities.isDescendingFrom(refs.clientIdCombo, refs.identityBody));
            assertTrue(SwingUtilities.isDescendingFrom(refs.statusTextField, refs.identityBody));
            assertTrue(SwingUtilities.isDescendingFrom(refs.avatarRow, refs.identityBody));
        });
    }

    @Test
    public void bottomButtonsAndNoConfirmSquares() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.PeerInteractionRefs refs = refs();
            assertEquals("開啟聊天", refs.openChatButton.getText());
            assertEquals("傳檔", refs.transferButton.getText());
            assertTrue(refs.openChatButton.getParent() == refs.transferButton.getParent());
            // ✓ ✗ 不在版面上
            assertTrue(refs.clientIdApplyButton.getParent() == null);
            assertTrue(refs.statusApplyButton.getParent() == null);
        });
    }

    @Test
    public void defaultSizeHasNoOuterScrollBarEvenWhenExpanded() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.PeerInteractionRefs refs = new PanelFactory.PeerInteractionRefs();
            JComponent body = new PeerTransferPlugin(refs, () -> { }).createPanel(null);
            JScrollPane outer = CompactShellPanels.wrapFill(body, true);
            NightTheme.apply(body);
            int w = 380;
            int h = 410;
            for (boolean expanded : new boolean[] {false, true}) {
                PanelFactory.setIdentityExpanded(refs, expanded);
                outer.setSize(w, h);
                layoutTree(outer);
                Dimension pref = outer.getViewport().getView().getPreferredSize();
                assertTrue("preferred height " + pref.height + " must fit " + h + " (expanded=" + expanded + ")",
                        pref.height <= h);
                assertFalse("outer scrollbar must stay hidden", outer.getVerticalScrollBar().isVisible());
            }
        });
    }

    @Test
    public void favoriteColumnIsNarrowStarAndOfflineRowsAreGrey() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.PeerInteractionRefs refs = refs();
            assertEquals("★", PanelFactory.PEER_FAVORITE_HEADER);
            Map<String, Boolean> online = new LinkedHashMap<>();
            online.put("a", true);
            online.put("b", false);
            refs.peerTable.putClientProperty(PanelFactory.PEER_ONLINE_CLIENT_KEY, online);
            refs.peerTableModel.addRow(new Object[]{"a", "☆"});
            refs.peerTableModel.addRow(new Object[]{"b", "☆"});
            refs.peerTable.setSize(340, 200);
            refs.peerTable.doLayout();
            assertTrue("star column " + refs.peerTable.getColumnModel().getColumn(1).getWidth(),
                    refs.peerTable.getColumnModel().getColumn(1).getWidth() <= 40);
            Component onlineStar = refs.peerTable.prepareRenderer(refs.peerTable.getCellRenderer(0, 1), 0, 1);
            Component offlineStar = refs.peerTable.prepareRenderer(refs.peerTable.getCellRenderer(1, 1), 1, 1);
            assertEquals(PanelFactory.PEER_OFFLINE_INK, offlineStar.getForeground());
        });
    }

    @Test
    public void helpTextIsPlainLanguage() {
        assertEquals("顯示同一群組的好友，會自動更新", PanelFactory.PEER_LIST_SYNC_HINT);
        assertFalse(PanelFactory.PEER_LIST_SYNC_HINT.contains("心跳"));
        assertTrue(PanelFactory.PEER_LIST_TECH_HINT.contains("心跳"));
        assertFalse(PanelFactory.PEER_CLOUD_DISABLED_HINT.contains("單向"));
    }

    private static PanelFactory.PeerInteractionRefs refs() {
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);
        PanelFactory.PeerInteractionRefs refs = new PanelFactory.PeerInteractionRefs();
        JPanel panel = PanelFactory.createPeerInteractionPanel(refs, main, bold);
        NightTheme.apply(panel);
        return refs;
    }

    private static void layoutTree(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container) {
                if (child.getWidth() <= 0 && child != container) {
                    child.setSize(Math.max(1, container.getWidth()), Math.max(1, child.getPreferredSize().height));
                }
                layoutTree((Container) child);
            }
        }
    }
}
