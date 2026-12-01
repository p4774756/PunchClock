package com.example.ui;

import org.junit.Test;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.FontMetrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1205 / #1206：共用排程設定的 ID 下拉要和下方「瀏覽器」下拉同寬（不再 240px），
 * 短 ID 看得清楚，較長項目仍可選取。
 */
public class Issue1205IdComboWidthTest {

    private static PanelFactory.SlotPanelRefs build() {
        PanelFactory.SlotPanelRefs refs = new PanelFactory.SlotPanelRefs();
        JPanel root = PanelFactory.createSlotPanel(refs,
                UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
        root.setSize(320, 900);
        layoutTree(root);
        return refs;
    }

    @Test
    public void idComboLaidOutAtSameWidthAsBrowserCombo() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.SlotPanelRefs refs = build();
            assertEquals(refs.browserCombo.getWidth(), refs.buttonIdCombo.getWidth());
            assertEquals(refs.browserCombo.getX(), refs.buttonIdCombo.getX());
            assertTrue("ID 下拉不應再是 240px 寬：" + refs.buttonIdCombo.getWidth(),
                    refs.buttonIdCombo.getWidth() < 240);
            assertTrue(refs.buttonIdCombo.getWidth() <= 260);
        });
    }

    @Test
    public void idComboStillShowsShortIdsAndAcceptsLongerItems() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.SlotPanelRefs refs = build();
            FontMetrics metrics = refs.buttonIdCombo.getFontMetrics(refs.buttonIdCombo.getFont());
            assertTrue(refs.buttonIdCombo.getWidth() > metrics.stringWidth("finance") + 40);
            assertEquals("finance", RecentValuesHelper.getValue(refs.buttonIdCombo));

            for (int i = 0; i < 15; i++) {
                refs.buttonIdCombo.addItem("#button-" + i);
            }
            String longer = "#very-long-selector > div.container .action-button[data-id='finance-submit']";
            refs.buttonIdCombo.addItem(longer);
            refs.buttonIdCombo.setSelectedItem(longer);
            assertEquals(longer, RecentValuesHelper.getValue(refs.buttonIdCombo));
            assertTrue(refs.buttonIdCombo.getItemCount() > refs.buttonIdCombo.getMaximumRowCount());
            assertEquals("選單寬度不因長項目改變", refs.browserCombo.getWidth(), refs.buttonIdCombo.getWidth());
        });
    }

    private static void layoutTree(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layoutTree((Container) k);
            }
        }
    }
}
