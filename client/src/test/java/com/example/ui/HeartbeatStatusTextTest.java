package com.example.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.ui.hud.CollapsedDesktopClock;
import java.time.LocalTime;
import org.junit.Test;

/** #1304：狀態列用低調文字，不再寫「HTTP POST 正常」。 */
public class HeartbeatStatusTextTest {

    @Test
    public void connectedTextShowsLastUpdateTimeOnly() {
        String text = HeartbeatStatusText.connected(LocalTime.of(9, 5, 33));
        assertEquals("已連線 · 最後更新 09:05", text);
        assertFalse(text.contains("HTTP"));
        assertTrue(HeartbeatStatusText.isConnected(text));
        assertFalse(HeartbeatStatusText.isDisconnected(text));
    }

    @Test
    public void disconnectedTextMentionsLastSuccessWhenKnown() {
        assertEquals("連線中斷 · 最後成功 14:20", HeartbeatStatusText.disconnected(LocalTime.of(14, 20)));
        assertEquals("連線中斷", HeartbeatStatusText.disconnected(null));
        assertTrue(HeartbeatStatusText.isDisconnected(HeartbeatStatusText.disconnected(null)));
    }

    @Test
    public void localNetworkDownIsAnOutageButNotAServerProblemText() {
        String text = HeartbeatStatusText.localNetworkDown();
        assertEquals("本機無網路 · 等待恢復", text);
        assertTrue(HeartbeatStatusText.isDisconnected(text));
        assertFalse(text.contains("伺服器"));
        assertEquals("連線異常", HeartbeatStatusText.cloudLabel(text));
        assertEquals(CollapsedDesktopClock.Heartbeat.ERROR, CollapsedDesktopClock.Heartbeat.of(true, "連線異常"));
    }

    @Test
    public void cloudLabelsFeedHomeBriefAndMiniClockDot() {
        assertEquals("已連上", HeartbeatStatusText.cloudLabel(HeartbeatStatusText.connected(LocalTime.NOON)));
        assertEquals("連線異常", HeartbeatStatusText.cloudLabel(HeartbeatStatusText.disconnected(null)));
        assertEquals("未連線", HeartbeatStatusText.cloudLabel("[離線] 未連線 (已停用)"));
        assertEquals("連線中", HeartbeatStatusText.cloudLabel(""));
        assertEquals(CollapsedDesktopClock.Heartbeat.CONNECTED,
                CollapsedDesktopClock.Heartbeat.of(true, HeartbeatStatusText.connected(LocalTime.NOON)));
        assertEquals(CollapsedDesktopClock.Heartbeat.ERROR,
                CollapsedDesktopClock.Heartbeat.of(true, HeartbeatStatusText.disconnected(null)));
    }
}
