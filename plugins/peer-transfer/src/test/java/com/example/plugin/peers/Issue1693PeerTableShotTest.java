package com.example.plugin.peers;

import com.example.ui.CompactShellPanels;
import com.example.ui.NightTheme;
import com.example.ui.UiFonts;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertTrue;

/** #1693：好友表格套核心主題後表頭有欄位分隔線、內容有直向欄線（含選取列）；截圖寫到 target 與 /workspace/screenshots-1693。 */
public class Issue1693PeerTableShotTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void peerTableHasColumnLines() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            Font main = UiFonts.chinesePlain(13);
            Font bold = UiFonts.chineseBold(13);
            PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
            JPanel panel = PeerPanelFactory.createPeerInteractionPanel(refs, main, bold);
            Map<String, Boolean> online = new LinkedHashMap<>();
            online.put("company-worker2", true);
            online.put("company-worker3", false);
            refs.peerTable.putClientProperty(PeerPanelFactory.PEER_ONLINE_CLIENT_KEY, online);
            refs.peerTableModel.addRow(new Object[]{"company-worker2", "★"});
            refs.peerTableModel.addRow(new Object[]{"company-worker3", "☆"});
            JScrollPane scroll = CompactShellPanels.wrap(panel);
            NightTheme.apply(scroll);
            assertTrue(refs.peerTable.getShowVerticalLines());
            shot(scroll, "peer-table-unselected.png");
            refs.peerTable.setRowSelectionInterval(0, 0);
            shot(scroll, "peer-table-selected.png");
        });
    }

    private static void shot(JScrollPane scroll, String name) {
        try {
            BufferedImage img = WindowChrome.renderOffscreen(scroll, 380, 460, null);
            for (Path d : new Path[] {Paths.get("target", "shots-1693"), Paths.get("/workspace/screenshots-1693")}) {
                if (d.isAbsolute() && !Files.isDirectory(d)) {
                    continue;
                }
                Files.createDirectories(d);
                ImageIO.write(img, "png", d.resolve(name).toFile());
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
