package com.example.plugin.peers;

import com.example.service.HeartbeatService.PeerInfo;
import com.example.ui.NightTheme;
import com.example.ui.UiTheme;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/** 好友列表分組標題列截圖：BBS 深黑與經典灰底各一張，含選取列。輸出 /workspace/peer-starred-sections-{bbs,classic}.png。 */
public class PeerStarredSectionsShotTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static PeerInfo peer(String id) {
        return new PeerInfo(id, "ONLINE", "1", 0, 0, "", "");
    }

    @Test
    public void shots() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            FriendsController c = PeerStarredSectionsTestSupport.controller();
            JComponent panel = (JComponent) c.buildPanel(() -> {
            });
            c.favoritePeerIds.add("言承旭");
            List<PeerInfo> peers = Arrays.asList(peer("AA123"), peer("yes123"), peer("言承旭"),
                    peer("yes123Mac"), peer("筆電"));
            c.onPeers(peers);
            for (int i = 0; i < c.peerRefs.peerTable.getRowCount(); i++) {
                if ("yes123".equals(PeerSections.friendIdAt(c.peerRefs.peerTable, i))) {
                    c.peerRefs.peerTable.setRowSelectionInterval(i, i);
                }
            }
            assertEquals("yes123", c.getSelectedPeerClientId());
            NightTheme.apply(panel);
            try {
                BufferedImage img = WindowChrome.renderOffscreen(panel, 760, 520, null);
                String theme = UiTheme.bbs() ? "bbs" : "classic";
                // CI 上沒有 /workspace；一律寫到 target，另外只在本機有 /workspace 時多存一份。
                Path target = Paths.get("target", "shots-peer-starred-sections");
                java.nio.file.Files.createDirectories(target);
                ImageIO.write(img, "png", target.resolve("peer-starred-sections-" + theme + ".png").toFile());
                Path workspace = Paths.get("/workspace");
                if (java.nio.file.Files.isDirectory(workspace) && java.nio.file.Files.isWritable(workspace)) {
                    ImageIO.write(img, "png",
                            workspace.resolve("peer-starred-sections-" + theme + ".png").toFile());
                }
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }
}
