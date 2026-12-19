package com.example.ui;

import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** 預覽：-Dchooser.preview.out=/path.png */
public class FileChooserPreviewShot {

    @Test
    public void render() throws Exception {
        String out = System.getProperty("chooser.preview.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        Path dir = Files.createTempDirectory("dos-demos");
        for (String n : new String[] {"cc-dos-demo", "doom-shareware", "duke3d-shareware", "warcraft2-demo"}) {
            Files.createDirectory(dir.resolve(n));
        }
        NightTheme.installLook();
        FileChooserColumns.install();
        boolean list = "list".equals(System.getProperty("chooser.preview.view"));
        BufferedImage plugin = shot(dir.toFile(), true, list);
        BufferedImage core = shot(dir.toFile(), false, list);
        int gap = 16;
        BufferedImage all = new BufferedImage(plugin.getWidth() + core.getWidth() + gap * 3,
                Math.max(plugin.getHeight(), core.getHeight()) + gap * 2, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = all.createGraphics();
        g.setColor(new java.awt.Color(0x1A, 0x1F, 0x2B));
        g.fillRect(0, 0, all.getWidth(), all.getHeight());
        g.drawImage(plugin, gap, gap, null);
        g.drawImage(core, plugin.getWidth() + gap * 2, gap, null);
        g.dispose();
        ImageIO.write(all, "PNG", new File(out));
    }

    static BufferedImage shot(File dir, boolean plugin, boolean list) throws Exception {
        JFileChooser chooser;
        if (plugin) {
            chooser = new JFileChooser(dir);
            chooser.setDialogTitle("選擇 DOS 遊戲資料夾");
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            chooser.setAcceptAllFileFilterUsed(false);
        } else {
            chooser = UiFonts.fileChooser();
            chooser.setCurrentDirectory(dir);
            chooser.setDialogTitle("選擇檔案");
        }
        Thread opener = new Thread(() -> chooser.showOpenDialog(null), "chooser-open");
        opener.setDaemon(true);
        opener.start();
        JDialog dialog = null;
        for (int i = 0; i < 100 && dialog == null; i++) {
            Thread.sleep(50);
            JDialog[] found = new JDialog[1];
            SwingUtilities.invokeAndWait(() -> {
                Window w = SwingUtilities.getWindowAncestor(chooser);
                if (w instanceof JDialog && w.isShowing()) {
                    found[0] = (JDialog) w;
                }
            });
            dialog = found[0];
        }
        if (dialog == null) {
            throw new IllegalStateException("chooser dialog not shown");
        }
        Thread.sleep(500);
        JDialog d = dialog;
        BufferedImage[] out = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            if (plugin) {
                MacSwingContrast.scan(d);
            }
        });
        Thread.sleep(300);
        SwingUtilities.invokeAndWait(() -> {
            if (list) {
                javax.swing.Action a = chooser.getActionMap().get("viewTypeList");
                if (a != null) {
                    a.actionPerformed(new java.awt.event.ActionEvent(chooser, 0, "list"));
                }
            }
            d.validate();
            BufferedImage img = new BufferedImage(d.getWidth(), d.getHeight(), BufferedImage.TYPE_INT_RGB);
            d.paint(img.getGraphics());
            out[0] = img;
            chooser.cancelSelection();
            d.dispose();
        });
        opener.join(3000);
        return out[0];
    }
}
