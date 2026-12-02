package com.example;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1243：背景心跳更新通知只在手動檢查時才套用。 */
public class AppClientUpdateUiTest {

    @Test
    public void backgroundHeartbeatNoticeIsIgnoredUnlessManual() {
        assertFalse(AppClientUpdateUi.acceptServerUpdateNotice(false, false));
        assertFalse(AppClientUpdateUi.acceptServerUpdateNotice(false, true));
        assertFalse(AppClientUpdateUi.acceptServerUpdateNotice(true, true));
        assertTrue(AppClientUpdateUi.acceptServerUpdateNotice(true, false));
    }
}
