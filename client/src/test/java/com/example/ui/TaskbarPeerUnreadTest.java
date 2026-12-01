package com.example.ui;

import org.junit.Test;

import java.awt.Window;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TaskbarPeerUnreadTest {

    @Test
    public void badgeText_emptyWhenNoUnread() {
        assertEquals("", TaskbarPeerUnread.badgeTextForPeerUnreadCount(0));
        assertEquals("", TaskbarPeerUnread.badgeTextForPeerUnreadCount(-3));
    }

    @Test
    public void badgeText_showsCountUpToNine() {
        assertEquals("1", TaskbarPeerUnread.badgeTextForPeerUnreadCount(1));
        assertEquals("9", TaskbarPeerUnread.badgeTextForPeerUnreadCount(9));
    }

    @Test
    public void badgeText_capsAtNinePlus() {
        assertEquals("9+", TaskbarPeerUnread.badgeTextForPeerUnreadCount(10));
        assertEquals("9+", TaskbarPeerUnread.badgeTextForPeerUnreadCount(99));
    }

    @Test
    public void shouldRequestAttention_whenNoAppWindowFocused() {
        assertTrue(TaskbarPeerUnread.shouldRequestDockAttention(null, null, Collections.emptyList()));
    }

    @Test
    public void shouldRequestAttention_whenFocusElsewhere() {
        Object other = new Object();
        Object main = new Object();
        assertTrue(TaskbarPeerUnread.shouldRequestDockAttention(other, main, List.of()));
    }

    @Test
    public void shouldNotRequestAttention_whenMainFocused() {
        Object main = new Object();
        assertFalse(TaskbarPeerUnread.shouldRequestDockAttention(main, main, List.of()));
    }

    @Test
    public void shouldNotRequestAttention_whenChatFocused() {
        Object main = new Object();
        Object chat = new Object();
        assertFalse(TaskbarPeerUnread.shouldRequestDockAttention(chat, main, List.of(chat)));
    }

    @Test
    public void incomingMessage_notMarkedUnread_whenChatOpenAndActive() {
        Object chat = new Object();
        assertFalse(TaskbarPeerUnread.shouldMarkPeerUnread(true, true, chat, chat));
        assertFalse(TaskbarPeerUnread.shouldMarkPeerUnread(true, true, chat, new Object()));
    }

    @Test
    public void incomingMessage_notMarkedUnread_whenChatOpenAndFocusedEvenIfNotActive() {
        Object chat = new Object();
        assertFalse(TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, chat));
    }

    @Test
    public void incomingMessage_markedUnread_whenChatClosedOrUnfocused() {
        Object chat = new Object();
        Object other = new Object();
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread((PeerChatWindow) null, (Window) null));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(false, false, chat, other));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(false, true, chat, chat));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, other));
    }

    @Test
    public void focusingOpenChat_clearsUnreadAndUpdatesBadge() {
        Set<String> unread = new LinkedHashSet<>();
        unread.add("yan");
        unread.add("bob");
        assertEquals("2", TaskbarPeerUnread.badgeTextForPeerUnreadCount(unread.size()));

        // 模擬已開著的視窗取得焦點／被啟動
        String badge = TaskbarPeerUnread.clearUnreadAndBadgeText(unread, "yan");
        assertEquals("1", badge);
        assertFalse(unread.contains("yan"));
        assertTrue(unread.contains("bob"));

        badge = TaskbarPeerUnread.clearUnreadAndBadgeText(unread, "bob");
        assertEquals("", badge);
        assertTrue(unread.isEmpty());
    }

    @Test
    public void incomingMessage_appliesMarkOrClearAgainstUnreadSet() {
        Set<String> unread = new LinkedHashSet<>();
        Object chat = new Object();

        // 視窗關閉：標未讀，徽章為 1
        if (TaskbarPeerUnread.shouldMarkPeerUnread((PeerChatWindow) null, (Window) null)) {
            unread.add("yan");
        } else {
            unread.remove("yan");
        }
        assertEquals(Set.of("yan"), unread);
        assertEquals("1", TaskbarPeerUnread.badgeTextForPeerUnreadCount(unread.size()));

        // 視窗已開著且在焦點上：不標未讀，並清掉既有紅點
        if (TaskbarPeerUnread.shouldMarkPeerUnread(true, true, chat, chat)) {
            unread.add("yan");
        } else {
            unread.remove("yan");
        }
        assertTrue(unread.isEmpty());
        assertEquals("", TaskbarPeerUnread.badgeTextForPeerUnreadCount(unread.size()));
    }
}
