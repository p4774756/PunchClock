package com.example.plugin.peers;

import com.example.ui.ClassicBevel;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;
import com.example.ui.WindowChrome;

import com.example.ui.hud.ShellDimensions;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * v4.4.18：設定 → 內網迷你伺服器說明框蓋住「複製網址與 Token」；
 * 並檢查其他設定區塊在窄寬度時有沒有同樣的重疊。
 */
public class SettingsLanHubLayoutTest {

    @Test
    public void copyButtonIsNotCoveredAndOtherSectionsDoNotOverlap() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                int[] widths = {280, ShellDimensions.DEFAULT_WIDTH, 720};
                for (int w : widths) {
                    Shot shot = layout(w, 920);
                    assertCopyAboveHelp(shot, w);
                    shot = layout(w, 920);
                    for (int tab = 0; tab < shot.tabs.getTabCount(); tab++) {
                        shot.tabs.setSelectedIndex(tab);
                        validate(shot);
                        assertNoOverlaps(shot.tabs, "tab=" + tab + " w=" + w);
                    }
                }
                writeShot(layout(280, 920), PanelFactory.SETTINGS_CONNECTION_TAB,
                        "settings-connection-narrow.png");
                writeShot(layout(ShellDimensions.DEFAULT_WIDTH, 920), PanelFactory.SETTINGS_CONNECTION_TAB,
                        "settings-connection-default.png");
                writeShot(layout(720, 820), PanelFactory.SETTINGS_CONNECTION_TAB,
                        "settings-connection-wide.png");
                writeShot(layout(ShellDimensions.DEFAULT_WIDTH, 700), PanelFactory.SETTINGS_APPEARANCE_TAB,
                        "settings-appearance-default.png");
                writeShot(layout(ShellDimensions.DEFAULT_WIDTH, 700), PanelFactory.SETTINGS_VERSION_TAB,
                        "settings-about-default.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** #1368 內網迷你伺服器搬到「好友與傳檔」的「內網傳檔」區：展開後檢查。 */
    private static void assertCopyAboveHelp(Shot settingsShot, int w) {
        PeerPanelFactory.PeerInteractionRefs peers = new PeerPanelFactory.PeerInteractionRefs();
        peers.lanHubPanel = settingsShot.refs.lanHubPanel;
        assertFalse("內網設定不在進階連線分頁", isAncestor(settingsShot.tabs, settingsShot.refs.lanHubPanel));
        javax.swing.JPanel peer = PeerPanelFactory.createPeerInteractionPanel(
                peers, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
        assertTrue(isAncestor(peer, settingsShot.refs.lanHubPanel));
        assertFalse("預設收合", peers.lanHubBody.isVisible());
        PeerPanelFactory.setLanHubExpanded(peers, true);
        JTabbedPane host = new JTabbedPane();
        host.addTab("好友與傳檔", peer);
        Shot shot = new Shot(host, settingsShot.refs, w, 1100);
        if (!host.isDisplayable()) {
            host.addNotify();
        }
        validate(shot);
        assertTrue("要看得到複製按鈕", shot.refs.lanHubCopyButton.getWidth() > 8
                && shot.refs.lanHubCopyButton.getHeight() > 8);
        assertTrue("要看得到說明框", shot.refs.lanHubHelpArea != null
                && shot.refs.lanHubHelpArea.getWidth() > 8);
        Rectangle button = SwingUtilities.convertRectangle(
                shot.refs.lanHubCopyButton.getParent(), shot.refs.lanHubCopyButton.getBounds(), shot.tabs);
        Rectangle help = SwingUtilities.convertRectangle(
                shot.refs.lanHubHelpArea.getParent(), shot.refs.lanHubHelpArea.getBounds(), shot.tabs);
        Rectangle hit = button.intersection(help);
        assertFalse("w=" + w + " 說明框蓋住複製按鈕 button=" + button + " help=" + help,
                hit.width > 1 && hit.height > 1);
        assertTrue("複製按鈕要在說明框上面 button=" + button + " help=" + help,
                button.y + button.height <= help.y + 2);
        java.awt.Container row = shot.refs.lanHubCopyButton.getParent();
        Rectangle parent = SwingUtilities.convertRectangle(
                row, new Rectangle(0, 0, row.getWidth(), row.getHeight()), shot.tabs);
        assertTrue("按鈕不可畫在自己那一列外面 button=" + button + " row=" + parent,
                button.y >= parent.y - 2 && button.y + button.height <= parent.y + parent.height + 2);
    }

    private static void assertNoOverlaps(JComponent root, String where) {
        List<JComponent> leaves = new ArrayList<>();
        collectLeaves(root, leaves);
        for (int i = 0; i < leaves.size(); i++) {
            JComponent a = leaves.get(i);
            Rectangle ra = SwingUtilities.convertRectangle(a.getParent(), a.getBounds(), root);
            if (ra.width <= 1 || ra.height <= 1) {
                continue;
            }
            for (int j = i + 1; j < leaves.size(); j++) {
                JComponent b = leaves.get(j);
                if (isAncestor(a, b) || isAncestor(b, a)) {
                    continue;
                }
                Rectangle rb = SwingUtilities.convertRectangle(b.getParent(), b.getBounds(), root);
                if (rb.width <= 1 || rb.height <= 1) {
                    continue;
                }
                Rectangle hit = ra.intersection(rb);
                assertFalse(where + " 重疊：" + name(a) + ra + " vs " + name(b) + rb,
                        hit.width > 1 && hit.height > 1);
            }
        }
    }

    private static void collectLeaves(Component c, List<JComponent> out) {
        if (!c.isVisible()) {
            return;
        }
        if (c instanceof AbstractButton || c instanceof javax.swing.JTextField
                || c instanceof javax.swing.JComboBox || c instanceof javax.swing.JSpinner
                || c instanceof JTextArea || c instanceof javax.swing.JPasswordField) {
            if (c instanceof JComponent) {
                out.add((JComponent) c);
            }
        }
        if (c instanceof JLabel && c.isShowing()) {
            // 標題與狀態列也算，避免被說明框蓋住
            out.add((JComponent) c);
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                collectLeaves(k, out);
            }
        }
    }

    private static boolean isAncestor(Component a, Component b) {
        for (Component p = b; p != null; p = p.getParent()) {
            if (p == a) {
                return true;
            }
        }
        return false;
    }

    private static String name(Component c) {
        String t = c instanceof AbstractButton ? ((AbstractButton) c).getText()
                : c instanceof JLabel ? ((JLabel) c).getText() : c.getClass().getSimpleName();
        return t == null ? c.getClass().getSimpleName() : t;
    }

    private static Shot layout(int w, int h) {
        PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
        JTabbedPane tabs = PanelFactory.createServerConfigBody(
                refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
        tabs.setSize(w, h);
        if (!tabs.isDisplayable()) {
            tabs.addNotify();
        }
        tabs.validate();
        tabs.doLayout();
        return new Shot(tabs, refs, w, h);
    }

    private static void validate(Shot shot) {
        shot.tabs.setSize(shot.w, shot.h);
        shot.tabs.validate();
        shot.tabs.doLayout();
    }

    private static void writeShot(Shot shot, int tab, String name) throws Exception {
        shot.tabs.setSelectedIndex(tab);
        validate(shot);
        BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, shot.w, shot.h, ClassicBevel.FACE);
        Path dir = Paths.get("target", "client5-shots");
        Files.createDirectories(dir);
        Path dest = dir.resolve(name);
        assertTrue(ImageIO.write(img, "png", dest.toFile()));
        try {
            Path extra = Paths.get("/workspace/batch3/shots/client5/after");
            Files.createDirectories(extra);
            Files.copy(dest, extra.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // 本機開發目錄；CI 沒有就略過
        }
    }

    private static final class Shot {
        final JTabbedPane tabs;
        final PanelFactory.ServerConfigRefs refs;
        final int w;
        final int h;

        Shot(JTabbedPane tabs, PanelFactory.ServerConfigRefs refs, int w, int h) {
            this.tabs = tabs;
            this.refs = refs;
            this.w = w;
            this.h = h;
        }
    }
}
