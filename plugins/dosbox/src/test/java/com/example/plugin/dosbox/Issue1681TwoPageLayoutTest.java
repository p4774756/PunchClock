package com.example.plugin.dosbox;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1679＋#1681：遊戲庫頁 ↔ 遊玩畫面頁兩頁切換、存檔一～四下拉（舊設定 fallback）、窄視窗控制列折兩列不溢出。
 * 截圖寫到 target/shots-1681；有 /workspace/screenshots-1683 時也寫一份。
 */
public class Issue1681TwoPageLayoutTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static <T> T onEdt(Callable<T> c) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            }
        });
        if (err.get() != null) {
            throw err.get();
        }
        return out.get();
    }

    private static void layout(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layout((Container) k);
            }
        }
    }

    private static BufferedImage render(DosPanel p, int w, int h) {
        p.setSize(new Dimension(w, h));
        layout(p);
        layout(p); // 控制列折行依寬度決定，第二次排版才穩定
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        p.printAll(g);
        g.dispose();
        return img;
    }

    private static void save(BufferedImage img, String name) throws IOException {
        List<Path> dirs = new ArrayList<>();
        dirs.add(Paths.get("target", "shots-1681"));
        Path keep = Paths.get("/workspace/screenshots-1683");
        if (Files.isDirectory(keep)) {
            dirs.add(keep);
        }
        for (Path d : dirs) {
            Files.createDirectories(d);
            ImageIO.write(img, "png", d.resolve(name).toFile());
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static javax.swing.JComboBox<Object> asObject(javax.swing.JComboBox box) {
        return box;
    }

    /** 把存檔槽下拉展開的樣子畫在截圖上（headless 沒辦法真的彈出選單）。 */
    private static BufferedImage withSlotPopup(BufferedImage base, DosPanel p) {
        javax.swing.plaf.basic.BasicComboPopup popup = new javax.swing.plaf.basic.BasicComboPopup(asObject(p.profileBox));
        javax.swing.JList<Object> list = popup.getList();
        list.setSelectedIndex(p.profileBox.getSelectedIndex());
        Rectangle at = SwingUtilities.convertRectangle(p.profileBox.getParent(), p.profileBox.getBounds(), p);
        Dimension d = new Dimension(at.width, list.getPreferredSize().height + 2);
        popup.setSize(d);
        layout(popup);
        BufferedImage img = new BufferedImage(base.getWidth(), base.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.drawImage(base, 0, 0, null);
        g.translate(at.x, at.y + at.height);
        popup.printAll(g);
        g.dispose();
        return img;
    }

    /** 元件（含子元件）都在 {@code root} 範圍內，沒有被擠出去。 */
    private static void assertInside(Container root, Component c) {
        if (!c.isVisible()) {
            return;
        }
        Rectangle r = SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), root);
        assertTrue(c.getClass().getSimpleName() + " 溢出：" + r + " / " + root.getSize(),
                r.x >= 0 && r.y >= 0 && r.x + r.width <= root.getWidth() && r.y + r.height <= root.getHeight());
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                assertInside(root, k);
            }
        }
    }

    static final SaveRemote CLOUD = new SaveRemote() {
        @Override
        public boolean available() {
            return true;
        }

        @Override
        public Meta info(String slot) {
            return null;
        }

        @Override
        public byte[] download(String slot) {
            return null;
        }

        @Override
        public Meta upload(String slot, byte[] zip) {
            return new Meta(zip.length, 1, "x");
        }
    };

    @Test
    public void slotDropdownHasFourChineseSlotsAndFallsBack() throws Exception {
        Path data = tmp.newFolder("data").toPath();
        PluginSettings.inDir(data).putString(DosPanel.KEY_PROFILE, "tina");
        DosPanel p = onEdt(() -> new DosPanel(data, PluginSettings.inDir(data), s -> { }, TestSupport.SYNC, CLOUD));
        onEdt(() -> {
            assertEquals(4, p.profileBox.getItemCount());
            for (int i = 0; i < 4; i++) {
                assertEquals(DosPanel.SLOT_LABELS[i], p.profileBox.getItemAt(i));
            }
            assertEquals("舊的自填名稱回到存檔一", "存檔一", p.profileBox.getSelectedItem());
            assertEquals("default", p.profileName());
            assertFalse("切換存檔槽不搶鍵盤", p.profileBox.isFocusable());
            p.profileBox.setSelectedIndex(2);
            assertEquals("slot-3", p.profileName());
            assertTrue(p.statusText().contains("存檔三"));
            p.dispose();
            return null;
        });
        assertEquals("slot-3", PluginSettings.inDir(data).getString(DosPanel.KEY_PROFILE, ""));
        DosPanel again = onEdt(() -> new DosPanel(data, PluginSettings.inDir(data), s -> { }, TestSupport.SYNC, CLOUD));
        onEdt(() -> {
            assertEquals("存檔三", again.profileBox.getSelectedItem());
            again.dispose();
            return null;
        });
        assertEquals(0, DosPanel.slotIndex("default"));
        assertEquals(0, DosPanel.slotIndex(null));
        assertEquals(0, DosPanel.slotIndex("slot-1"));
        assertEquals(3, DosPanel.slotIndex("slot-4"));
        assertEquals(1, DosPanel.slotIndex("存檔二"));
    }

    @Test
    public void controlBarFoldsIntoTwoRowsWhenNarrow() throws Exception {
        Path data = tmp.newFolder("data2").toPath();
        DosPanel p = onEdt(() -> new DosPanel(data, PluginSettings.inDir(data), s -> { }, TestSupport.SYNC, CLOUD));
        onEdt(() -> {
            p.showPage(DosPanel.PAGE_PLAY);
            p.gameNameLabel.setText("PRINCE.EXE");
            render(p, 1100, 640);
            assertFalse(DosPanel.TwoRowLayout.twoRows(p.playBar));
            assertInside(p, p.playBar);
            int wideHeight = p.playBar.getHeight();
            render(p, 540, 480);
            assertTrue("540px 應折成兩列", DosPanel.TwoRowLayout.twoRows(p.playBar));
            assertTrue("兩列較高：" + p.playBar.getHeight() + " vs " + wideHeight, p.playBar.getHeight() > wideHeight);
            assertInside(p, p.playBar);
            p.dispose();
            return null;
        });
    }

    @Test
    public void libraryAndPlayPagesSwitchAndPause() throws Exception {
        Path games = tmp.newFolder("games").toPath();
        Files.write(games.resolve("HELLO.COM"), TestSupport.helloCom("HELLO FROM THE PLAY PAGE"));
        Files.write(games.resolve("SETUP.EXE"), new byte[] {'M', 'Z', 0, 0});
        Files.write(games.resolve("START.BAT"), "@echo off\r\n".getBytes());
        Path data = tmp.newFolder("data3").toPath();
        Issue1665CloudGameLibraryTest.FakeGames cloud = new Issue1665CloudGameLibraryTest.FakeGames();
        cloud.files.put("pal", new byte[] {1, 2, 3});
        cloud.names.put("pal", "仙劍奇俠傳 (DOS)");
        cloud.files.put("prince", new byte[] {4, 5});
        cloud.names.put("prince", "波斯王子");
        DosPanel p = onEdt(() -> {
            DosPanel x = new DosPanel(data, PluginSettings.inDir(data), s -> { }, TestSupport.SYNC, CLOUD, cloud);
            x.mountFolder(games, false);
            x.refreshLibrary();
            return x;
        });
        onEdt(() -> {
            assertEquals(DosPanel.PAGE_LIBRARY, p.currentPage());
            assertFalse("沒有遊戲在跑時不顯示「回到遊戲」", p.resumeButton.getParent().isVisible());
            save(render(p, 960, 600), "dosbox-library.png");
            assertInside(p, p.libraryLabel.getParent());
            p.launch("HELLO.COM");
            return null;
        });
        EngineLoader.Session session = onEdt(p::session);
        assertNotNull(session);
        onEdt(() -> {
            assertEquals(DosPanel.PAGE_PLAY, p.currentPage());
            assertEquals("HELLO.COM", p.gameNameLabel.getText());
            session.engine.setPaused(false); // 測試裡沒有視窗＝分頁看不到；手動放行好截圖
            return null;
        });
        long deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline && session.engine.screenSize() == null) {
            Thread.sleep(300);
        }
        Thread.sleep(2500);
        onEdt(() -> {
            BufferedImage play = render(p, 960, 600);
            save(play, "dosbox-play.png");
            save(withSlotPopup(play, p), "dosbox-play-slots.png");
            assertInside(p, p.playBar);
            save(render(p, 600, 520), "dosbox-play-narrow.png");
            assertInside(p, p.playBar);

            // ← 遊戲庫：切回選單並暫停，「回到遊戲」出現
            p.backToLibrary();
            assertEquals(DosPanel.PAGE_LIBRARY, p.currentPage());
            assertTrue(session.engine.isPaused());
            assertTrue(p.resumeButton.getParent().isVisible());
            save(render(p, 960, 600), "dosbox-library-running.png");
            p.resumeGame();
            assertEquals(DosPanel.PAGE_PLAY, p.currentPage());
            // 結束：關掉模擬器並回到遊戲庫
            p.stopSession(false);
            assertEquals(DosPanel.PAGE_LIBRARY, p.currentPage());
            assertFalse(p.resumeButton.getParent().isVisible());
            p.dispose();
            return null;
        });
    }
}
