package com.example.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** #1448：狀態列每種狀態只出現一次。 */
public class MainStatusTextTest {

    @Test
    public void noPluginKeepsCoreTextUntouched() {
        assertEquals("雲端未啟用", MainStatusText.compose("雲端未啟用", ""));
        assertEquals("雲端未啟用", MainStatusText.compose("雲端未啟用", null));
        assertEquals("已連線 · 最後更新 09:30", MainStatusText.compose("已連線 · 最後更新 09:30", " "));
    }

    @Test
    public void friendPluginRepeatingCloudDisabledShowsItOnce() {
        String text = MainStatusText.compose("雲端未啟用", "雲端未啟用 · 本機獨立運作");
        assertEquals("雲端未啟用  ·  本機獨立運作", text);
        assertEquals(1, text.split("雲端未啟用", -1).length - 1);
    }

    @Test
    public void connectedCloudAppendsFriendSummary() {
        assertEquals("已連線 · 最後更新 09:30  ·  共 2 位好友 · 1 位在線",
                MainStatusText.compose("已連線 · 最後更新 09:30", "共 2 位好友 · 1 位在線"));
    }

    @Test
    public void identicalTextCollapsesToOne() {
        assertEquals("雲端未啟用", MainStatusText.compose("雲端未啟用", "雲端未啟用"));
    }

    @Test
    public void connectingPrefixIsReplacedByTheMoreDetailedPluginLine() {
        assertEquals("連線中…（等待伺服器回傳好友列表）",
                MainStatusText.compose("連線中…", "連線中…（等待伺服器回傳好友列表）"));
    }

    @Test
    public void unrelatedPluginTextIsKept() {
        assertEquals("雲端未啟用  ·  本機獨立運作",
                MainStatusText.compose("雲端未啟用", "本機獨立運作"));
    }
}
