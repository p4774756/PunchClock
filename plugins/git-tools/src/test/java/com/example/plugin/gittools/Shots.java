package com.example.plugin.gittools;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 離線截圖：寫到 target/shots-&lt;issue&gt;，若存在 /workspace/batch6/shots/&lt;issue&gt; 也複製一份（不進版控）。 */
final class Shots {
    private Shots() {
    }

    static BufferedImage write(JComponent component, int w, int h, String issue, String name) throws Exception {
        component.setSize(w, h);
        layoutAll(component);
        BufferedImage img = WindowChrome.renderOffscreen(component, w, h, ClassicBevel.FACE);
        Path dir = Paths.get("target", "shots-" + issue);
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch6/shots", issue);
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve(name).toFile());
        }
        return img;
    }

    static void layoutAll(java.awt.Component c) {
        c.doLayout();
        if (c instanceof java.awt.Container) {
            for (java.awt.Component k : ((java.awt.Container) c).getComponents()) {
                layoutAll(k);
            }
        }
        c.validate();
    }
}
