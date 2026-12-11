package com.example.ui;

import javax.imageio.ImageIO;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 載入 Dock／視窗標題列用的多尺寸 App 圖示。 */
public final class AppIconImages {

    private static final int[] SIZES = {16, 32, 64, 128, 256, 512};

    private AppIconImages() {
    }

    /**
     * 每個尺寸都有現成的 {@code /icons/app-icon-N.png}。1024 原圖只留在 {@code client/packaging/icon-src/}
     * 給打包 .icns 用，不打進 jar（#1368 瘦身）。
     */
    public static List<Image> loadAll() {
        List<Image> images = new ArrayList<>();
        for (int size : SIZES) {
            Image img = loadResource("/icons/app-icon-" + size + ".png");
            if (img != null) {
                images.add(img);
            }
        }
        if (images.isEmpty()) {
            Image fallback = loadResource("/icons/app-icon-512.png");
            if (fallback != null) {
                images.add(fallback);
            }
        }
        return Collections.unmodifiableList(images);
    }

    public static Image primary() {
        List<Image> all = loadAll();
        if (all.isEmpty()) {
            return null;
        }
        return all.get(all.size() - 1);
    }

    private static BufferedImage readBuffered(String path) {
        try (InputStream in = AppIconImages.class.getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            return ImageIO.read(in);
        } catch (Exception ex) {
            return null;
        }
    }

    private static Image loadResource(String path) {
        BufferedImage img = readBuffered(path);
        return img;
    }
}
