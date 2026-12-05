package com.example.ui;

import org.junit.Test;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.Rectangle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 小寶貝滾輪步距：helper 與設定分頁至少 24px。 */
public class UiScrollSpeedTest {

    @Test
    public void tuneRaisesDefaultOnePixelBars() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JScrollPane scroll = new JScrollPane(new JPanel());
            assertEquals(1, scroll.getVerticalScrollBar().getUnitIncrement());
            assertEquals(1, scroll.getHorizontalScrollBar().getUnitIncrement());
            assertEquals(scroll, UiScrollSpeed.tune(scroll));
            assertEquals(UiScrollSpeed.VERTICAL_UNIT, scroll.getVerticalScrollBar().getUnitIncrement());
            assertEquals(UiScrollSpeed.HORIZONTAL_UNIT, scroll.getHorizontalScrollBar().getUnitIncrement());
        });
    }

    @Test
    public void tuneDoesNotSlowAlreadyFasterBars() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JScrollPane scroll = new JScrollPane(new JPanel());
            scroll.getVerticalScrollBar().setUnitIncrement(64);
            scroll.getHorizontalScrollBar().setUnitIncrement(32);
            UiScrollSpeed.tune(scroll);
            assertEquals(64, scroll.getVerticalScrollBar().getUnitIncrement());
            assertEquals(32, scroll.getHorizontalScrollBar().getUnitIncrement());
        });
    }

    @Test
    public void unitIncrementMatchesOrientation() {
        assertEquals(UiScrollSpeed.VERTICAL_UNIT, UiScrollSpeed.unitIncrement(SwingConstants.VERTICAL));
        assertEquals(UiScrollSpeed.HORIZONTAL_UNIT, UiScrollSpeed.unitIncrement(SwingConstants.HORIZONTAL));
        assertTrue(UiScrollSpeed.VERTICAL_UNIT >= 20);
    }

    @Test
    public void settingsTabsUseFasterWheelIncrement() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Font main = UiFonts.chinesePlain(13);
            Font bold = UiFonts.chineseBold(13);
            Font field = UiFonts.latinPlain(13);
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JTabbedPane tabs = PanelFactory.createServerConfigBody(refs, main, bold, field);
            int[] indices = {
                    PanelFactory.SETTINGS_CONNECTION_TAB,
                    PanelFactory.SETTINGS_APPEARANCE_TAB,
                    PanelFactory.SETTINGS_VERSION_TAB
            };
            for (int index : indices) {
                tabs.setSelectedIndex(index);
                JPanel page = new JPanel(new BorderLayout());
                page.setOpaque(false);
                page.add(tabs, BorderLayout.CENTER);
                JScrollPane scroll = CompactShellPanels.wrap(page, true);
                assertFasterWheel(scroll, "settings tab " + index + " " + tabs.getTitleAt(index));
            }
        });
    }

    @Test
    public void compactAndNightPagesUseFasterWheelIncrement() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel body = new JPanel();
            body.setPreferredSize(new java.awt.Dimension(300, 1200));
            assertFasterWheel(CompactShellPanels.wrap(body), "compact wrap");
            assertFasterWheel(CompactShellPanels.wrap(body, true), "compact wrap candy");
            assertFasterWheel(CompactShellPanels.wrapFill(body, true), "compact wrapFill");
            assertFasterWheel((JScrollPane) NightTheme.page(body, true), "night page");
        });
    }

    private static void assertFasterWheel(JScrollPane scroll, String label) {
        assertTrue(label + " vertical bar", scroll.getVerticalScrollBar().getUnitIncrement() >= 20);
        Object view = scroll.getViewport().getView();
        if (view instanceof Scrollable) {
            Rectangle vis = new Rectangle(0, 0, 320, 400);
            int unit = ((Scrollable) view).getScrollableUnitIncrement(vis, SwingConstants.VERTICAL, 1);
            assertTrue(label + " Scrollable unit " + unit, unit >= 20);
        }
    }
}
