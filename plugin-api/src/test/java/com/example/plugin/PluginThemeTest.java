package com.example.plugin;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PluginThemeTest {

    static final PluginTheme LIGHT = new PluginTheme(new Color(192, 192, 192), Color.BLACK, Color.WHITE,
            new Color(0, 0, 128), Color.WHITE, new Color(64, 64, 64));
    static final PluginTheme DARK = new PluginTheme(new Color(30, 32, 38), new Color(230, 230, 230),
            new Color(20, 22, 26), new Color(60, 90, 160), Color.WHITE, new Color(160, 160, 160));

    @Test
    public void darkIsDerivedFromBackground() {
        assertFalse(LIGHT.dark());
        assertTrue(DARK.dark());
        assertEquals(LIGHT, new PluginTheme(new Color(192, 192, 192), Color.BLACK, Color.WHITE,
                new Color(0, 0, 128), Color.WHITE, new Color(64, 64, 64)));
    }

    @Test
    public void fromUiManagerAlwaysGivesColours() {
        PluginTheme t = PluginTheme.fromUIManager();
        assertNotNull(t.background());
        assertNotNull(t.secondaryForeground());
        assertTrue("次要文字要看得清楚", com.example.plugin.ui.StateColors.contrast(t.secondaryForeground(), t.background()) >= 4.5);
    }

    @Test
    public void hubNotifiesOnEdtOnlyWhenThemeChanges() throws Exception {
        List<String> logs = new CopyOnWriteArrayList<>();
        PluginThemeHub hub = new PluginThemeHub(LIGHT, logs::add);
        List<PluginTheme> got = new CopyOnWriteArrayList<>();
        List<Boolean> onEdt = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(1);
        Consumer<PluginTheme> broken = t -> {
            throw new IllegalStateException("監聽器壞了");
        };
        hub.addListener(broken);
        hub.addListener(t -> {
            got.add(t);
            onEdt.add(SwingUtilities.isEventDispatchThread());
            latch.countDown();
        });

        hub.publish(LIGHT);
        hub.publish(DARK);
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> { });
        assertEquals(List.of(DARK), got);
        assertEquals(List.of(true), onEdt);
        assertEquals(DARK, hub.current());
        assertEquals("壞掉的監聽器只寫日誌", 1, logs.size());

        hub.removeListener(broken);
        assertEquals(1, hub.listenerCount());
    }
}
