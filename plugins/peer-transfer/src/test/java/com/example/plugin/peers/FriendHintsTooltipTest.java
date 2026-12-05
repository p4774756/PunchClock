package com.example.plugin.peers;

import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import org.junit.Test;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 「好友與傳檔」長說明改放到 hover「?」，面板不再塞多行提示文字；
 * 好友列既有 tooltip（頭貼＝裝置 ID、狀態＝完整狀態）維持不變。
 */
public class FriendHintsTooltipTest {

    private static final String OLD_SYNC_HINT = "每 30 秒隨心跳更新";
    private static final String OLD_LIST_PREFIX = "只顯示同一伺服器上的好友";
    private static final String CHAT_HINT_SNIPPET = "雙擊好友，或選取後按";

    @Test
    public void listAndChatHintsLiveOnTooltipsNotInlineLabels() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fonts fonts = fonts();
            PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
            JPanel panel = PeerPanelFactory.createPeerInteractionPanel(refs, fonts.main, fonts.bold);

            assertNotNull(refs.peerHintLabel);
            assertNotNull(refs.openChatHintLabel);
            assertEquals("?", refs.peerHintLabel.getText());
            assertEquals("?", refs.openChatHintLabel.getText());
            assertEquals("peerListHint", refs.peerHintLabel.getName());
            assertEquals("openChatHint", refs.openChatHintLabel.getName());

            assertEquals(PeerPanelFactory.PEER_LIST_SYNC_HINT, refs.peerHintLabel.getToolTipText());
            assertEquals(PeerPanelFactory.PEER_LIST_SYNC_HINT, refs.peerStatusLabel.getToolTipText());
            assertEquals(PeerPanelFactory.PEER_CHAT_OPEN_HINT, refs.openChatHintLabel.getToolTipText());
            assertEquals(PeerPanelFactory.PEER_CHAT_OPEN_HINT, refs.openChatButton.getToolTipText());

            assertFalse("top helper should not remain as an inline label",
                    visibleTextContains(panel, OLD_LIST_PREFIX));
            assertFalse("old polling wording should not remain as an inline label",
                    visibleTextContains(panel, OLD_SYNC_HINT));
            assertFalse("chat helper should not remain as an inline label under the button",
                    visibleTextContains(panel, CHAT_HINT_SNIPPET));
            assertFalse(visibleTextContains(panel, "離線排下面"));

            refs.peerStatusLabel.setText("共 2 位好友 · 1 位在線");
            assertEquals(PeerPanelFactory.PEER_LIST_SYNC_HINT, refs.peerStatusLabel.getToolTipText());
            assertEquals("?", refs.peerHintLabel.getText());

            PeerPanelFactory.applyPeerListHintTooltip(refs, false);
            assertEquals(PeerPanelFactory.PEER_CLOUD_DISABLED_HINT, refs.peerHintLabel.getToolTipText());
            assertEquals(PeerPanelFactory.PEER_CLOUD_DISABLED_HINT, refs.peerStatusLabel.getToolTipText());
            assertEquals("?", refs.peerHintLabel.getText());
            assertFalse("offline guidance should stay in the tooltip, not a new inline paragraph",
                    visibleTextContains(panel, "至「設定」勾選"));

            PeerPanelFactory.applyPeerListHintTooltip(refs, true);
            assertEquals(PeerPanelFactory.PEER_LIST_SYNC_HINT, refs.peerHintLabel.getToolTipText());
            assertEquals(PeerPanelFactory.PEER_LIST_SYNC_HINT, refs.peerStatusLabel.getToolTipText());
        });
    }

    @Test
    public void friendRowTooltipsStillSplitAvatarAndStatus() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fonts fonts = fonts();
            PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
            PeerPanelFactory.createPeerInteractionPanel(refs, fonts.main, fonts.bold);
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
            Rectangle rect = table.getCellRect(0, 0, false);
            int y = rect.y + rect.height / 2;
            assertEquals("小貓", table.getToolTipText(new MouseEvent(
                    table, MouseEvent.MOUSE_MOVED, 0L, 0, rect.x + 6, y, 0, false)));
            assertEquals("弱掃處理中", table.getToolTipText(new MouseEvent(
                    table, MouseEvent.MOUSE_MOVED, 0L, 0, rect.x + cell.statusStartX() + 2, y, 0, false)));
            assertEquals("小貓", cell.tooltipForX(2));
            assertEquals("弱掃處理中", cell.tooltipForX(cell.statusStartX() + 1));
        });
    }

    private static boolean visibleTextContains(Component root, String snippet) {
        for (String text : visibleTexts(root)) {
            if (text.contains(snippet)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> visibleTexts(Component root) {
        List<String> texts = new ArrayList<>();
        collectVisibleTexts(root, texts);
        return texts;
    }

    private static void collectVisibleTexts(Component root, List<String> texts) {
        if (root == null || !root.isVisible()) {
            return;
        }
        if (root instanceof JLabel) {
            addPlain(((JLabel) root).getText(), texts);
        } else if (root instanceof AbstractButton) {
            addPlain(((AbstractButton) root).getText(), texts);
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                collectVisibleTexts(child, texts);
            }
        }
    }

    private static void addPlain(String text, List<String> texts) {
        if (text == null || text.isEmpty()) {
            return;
        }
        texts.add(text.replaceAll("<[^>]+>", "").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&"));
    }

    private static Fonts fonts() {
        return new Fonts(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
    }

    private static final class Fonts {
        final Font main;
        final Font bold;

        Fonts(Font main, Font bold) {
            this.main = main;
            this.bold = bold;
        }
    }
}
