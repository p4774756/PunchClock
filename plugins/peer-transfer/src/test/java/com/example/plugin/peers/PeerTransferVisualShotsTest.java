package com.example.plugin.peers;

import com.example.ui.CompactShellPanels;
import com.example.ui.NightTheme;
import com.example.ui.UiFonts;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.util.LinkedHashMap;
import java.util.Map;
import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * #1752 好友與傳檔：好友清單（在線／離線狀態色），含選取列確認選取底上的狀態色仍清楚。
 * 只有帶 {@code -Dvisual.out=資料夾} 時才輸出，跟 client/src/test/resources/visual-baseline/ 逐像素比對。
 */
public class PeerTransferVisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void peerList() throws Exception {
        Path out = outDir();
        edt(() -> {
            NightTheme.installLook();
            PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
            JPanel panel = PeerPanelFactory.createPeerInteractionPanel(refs,
                    UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            Map<String, Boolean> online = new LinkedHashMap<>();
            online.put("company-worker2", true);
            online.put("company-worker3", false);
            refs.peerTable.putClientProperty(PeerPanelFactory.PEER_ONLINE_CLIENT_KEY, online);
            refs.peerTableModel.addRow(new Object[]{"company-worker2", "★"});
            refs.peerTableModel.addRow(new Object[]{"company-worker3", "☆"});
            JScrollPane scroll = CompactShellPanels.wrap(panel);
            NightTheme.apply(scroll);
            write(out, "peer-transfer-list.png", scroll, 380, 460);
            refs.peerTable.setRowSelectionInterval(0, 0);
            write(out, "peer-transfer-list-selected-online.png", scroll, 380, 460);
            refs.peerTable.setRowSelectionInterval(1, 1);
            write(out, "peer-transfer-list-selected-offline.png", scroll, 380, 460);
        });
    }

    static Path outDir() {
        String out = System.getProperty("visual.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        return Paths.get(out);
    }

    /** 固定在 target 底下（不用亂數暫存資料夾），畫面上若出現路徑也穩定。 */
    static Path freshDir(String name) throws Exception {
        Path dir = Paths.get("target", "visual-data", name).toAbsolutePath();
        if (Files.exists(dir)) {
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        Files.createDirectories(dir);
        return dir;
    }

    static void write(Path out, String name, JComponent c, int w, int h) throws Exception {
        c.setSize(w, h);
        c.doLayout();
        BufferedImage img = WindowChrome.renderOffscreen(c, w, h, ClassicBevel.FACE);
        Files.createDirectories(out);
        ImageIO.write(img, "png", out.resolve(name).toFile());
    }

    interface EdtJob {
        void run() throws Exception;
    }

    static void edt(EdtJob job) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                job.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
