package com.example.plugin.bbs;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.AbstractButton;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1788 站台管理：內建站台的唯讀名稱／網址要有明顯灰底灰字樣式，切回自訂站台或新增時恢復。 */
public class SiteManagerReadOnlyStyleTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private BbsPanel panel(SiteStore sites) throws Exception {
        BbsPanel.Connector connector = (site, listener) -> new BbsPanelLifecycleTest.FakeTransport(listener);
        AtomicReference<BbsPanel> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> ref.set(new BbsPanel(sites, s -> { }, BbsPanelLifecycleTest.SYNC, connector)));
        return ref.get();
    }

    private static void assertReadOnly(JTextField f) {
        assertFalse(f.isEditable());
        assertTrue("唯讀欄位仍要能選取複製，不可 setEnabled(false)", f.isEnabled());
        assertEquals(new Color(0xE4, 0xE4, 0xE4), f.getBackground());
        assertEquals(new Color(0x5A, 0x5A, 0x5A), f.getForeground());
    }

    private static void assertEditable(JTextField f) {
        assertTrue(f.isEditable());
        assertTrue(f.isEnabled());
        Color bg = UIManager.getColor("TextField.background");
        Color fg = UIManager.getColor("TextField.foreground");
        assertEquals(bg != null ? bg : Color.WHITE, f.getBackground());
        assertEquals(fg != null ? fg : Color.BLACK, f.getForeground());
    }

    private static AbstractButton findButton(Container c, String text) {
        for (Component child : c.getComponents()) {
            if (child instanceof AbstractButton && text.equals(((AbstractButton) child).getText())) {
                return (AbstractButton) child;
            }
            if (child instanceof Container) {
                AbstractButton b = findButton((Container) child, text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    @Test
    public void readOnlyStyleTogglesBetweenBuiltInAndCustomSites() throws Exception {
        SiteStore sites = new SiteStore(PluginSettings.inDir(tmp.newFolder().toPath()), null);
        Site custom = sites.add("自訂站", "telnet://bbs.example.org:23", AnsiParser.Encoding.UTF8);
        BbsPanel p = panel(sites);
        SwingUtilities.invokeAndWait(() -> {
            BbsPanel.SiteManager m = p.manager();
            Color userBg = m.loginUserField().getBackground();

            m.refresh(SiteStore.SELF_ID);
            assertReadOnly(m.nameField());
            assertReadOnly(m.urlField());
            assertEquals("帳號欄位維持可編輯樣式", userBg, m.loginUserField().getBackground());

            // 唯讀時仍能反白選取網址
            m.urlField().selectAll();
            assertEquals(m.urlField().getText(), m.urlField().getSelectedText());

            m.refresh(SiteStore.PTT_ID);
            assertReadOnly(m.nameField());
            assertReadOnly(m.urlField());

            m.refresh(custom.id);
            assertEditable(m.nameField());
            assertEditable(m.urlField());

            m.refresh(SiteStore.SELF_ID);
            assertReadOnly(m.nameField());
            AbstractButton add = findButton(m, "新增站台");
            assertNotNull(add);
            add.doClick();
            assertEditable(m.nameField());
            assertEditable(m.urlField());

            m.refresh(SiteStore.PTT_ID);
            assertReadOnly(m.nameField());
            m.refresh(null);
            assertEditable(m.nameField());
            assertEditable(m.urlField());
        });
        SwingUtilities.invokeAndWait(p::dispose);
    }
}
