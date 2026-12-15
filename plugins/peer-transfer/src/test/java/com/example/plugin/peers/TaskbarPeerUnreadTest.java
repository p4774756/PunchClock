package com.example.plugin.peers;

import org.junit.After;
import org.junit.Test;

import java.awt.Window;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TaskbarPeerUnreadTest {

    @After
    public void tearDown() {
        TaskbarPeerUnread.resetAppForegroundStateForTest();
    }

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
    public void incomingMessage_notMarkedUnread_whenChatOpenAndFocused() {
        Object chat = new Object();
        assertFalse(TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, chat));
    }

    @Test
    public void incomingMessage_markedUnread_whenChatOpenActiveButNotFocused() {
        Object chat = new Object();
        Object other = new Object();
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, other));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(true, true, chat, other));
    }

    @Test
    public void incomingMessage_markedUnread_whenChatClosedOrUnfocused() {
        Object chat = new Object();
        Object other = new Object();
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread((PeerChatWindow) null, (Window) null));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(false, false, chat, other));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(false, true, chat, chat));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(true, true, chat, other));
    }

    @Test
    public void incomingMessage_markedUnread_whenChatIconified() {
        Object chat = new Object();
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(true, true, chat, chat));
    }

    @Test
    public void incomingMessage_markedUnread_whenFocusNull_appInBackground() {
        Object chat = new Object();
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, null));
    }

    @Test
    public void incomingMessage_markedUnread_whenAppInBackgroundEvenIfFocusMatches() {
        Object chat = new Object();
        TaskbarPeerUnread.setAppForegroundStateForTest(true, false);
        assertTrue(TaskbarPeerUnread.isPeerChatCurrentlyViewed(true, false, chat, chat, true));
        assertFalse(TaskbarPeerUnread.isPeerChatCurrentlyViewed(true, false, chat, chat, false));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, chat));
    }

    @Test
    public void relayOffer_usesSameUnreadDecisionAsMessages() {
        Object chat = new Object();
        Object other = new Object();
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, other));
        assertFalse(TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, chat));
        assertTrue(TaskbarPeerUnread.shouldMarkPeerUnread((PeerChatWindow) null, (Window) null));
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
        if (TaskbarPeerUnread.shouldMarkPeerUnread(true, false, chat, chat)) {
            unread.add("yan");
        } else {
            unread.remove("yan");
        }
        assertTrue(unread.isEmpty());
        assertEquals("", TaskbarPeerUnread.badgeTextForPeerUnreadCount(unread.size()));
    }

    @Test
    public void foregroundHandler_isReplacedOnReinstallAndClearedOnlyByItsOwner() {
        Runnable first = () -> { };
        Runnable second = () -> { };
        TaskbarPeerUnread.installAppForegroundHandler(first);
        assertEquals(first, TaskbarPeerUnread.appForegroundCallbackForTest());
        TaskbarPeerUnread.installAppForegroundHandler(second);
        assertEquals(second, TaskbarPeerUnread.appForegroundCallbackForTest());
        TaskbarPeerUnread.clearAppForegroundHandler(first);
        assertEquals(second, TaskbarPeerUnread.appForegroundCallbackForTest());
        TaskbarPeerUnread.clearAppForegroundHandler(second);
        org.junit.Assert.assertNull(TaskbarPeerUnread.appForegroundCallbackForTest());
    }
}
