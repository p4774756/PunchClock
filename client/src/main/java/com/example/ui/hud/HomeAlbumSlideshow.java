package com.example.ui.hud;

import com.example.service.HomeIllustrationLibrary;
import com.example.ui.LowFiDither;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntSupplier;

/**
 * 首頁插圖（#865 起；#1368 改成只顯示從伺服器圖庫下載的插圖）。
 * #1621 不再定時自動換圖：只有按「換圖」才換；{@link #preferredId()} 記住目前這張，重新載入或重開 App 時顯示同一張，
 * 那張不在圖庫了才退回第一張。一張都沒下載時 {@link #active()} 為 false，首頁畫乾淨的純色背景。
 */
final class HomeAlbumSlideshow {

    static final int CROSS_FADE_MS = 320;

    private final Runnable repaint;
    private final IntSupplier tickMs;
    private boolean reducedMotion;
    private final Random random = new Random();

    private boolean enabled = true;
    private HomeIllustrationLibrary library = new HomeIllustrationLibrary(HomeIllustrationLibrary.defaultDir());
    private boolean randomOrder;
    /** 要顯示的插圖 id（上次看到／按出來的那張）；null 表示第一張。 */
    private volatile String preferredId;
    private static final int MAX_EDGE = 1600;

    private final Object loadLock = new Object();
    private int loadGeneration;
    private int loadedGeneration = -1;

    private final List<BufferedImage> images = new ArrayList<>();
    private final List<HomeBubbleAnchor.Spec> anchors = new ArrayList<>();
    private final List<String> ids = new ArrayList<>();
    private int index;
    private BufferedImage outgoing;
    private long fadeStart;
    private boolean crossfading;

    HomeAlbumSlideshow(Runnable repaint, IntSupplier tickMs, boolean reducedMotion) {
        this.repaint = repaint == null ? () -> { } : repaint;
        this.tickMs = tickMs == null ? () -> 40 : tickMs;
        this.reducedMotion = reducedMotion;
    }

    void setReducedMotion(boolean reducedMotion) {
        this.reducedMotion = reducedMotion;
    }

    void configure(boolean enabled, HomeIllustrationLibrary library, boolean randomOrder) {
        this.enabled = enabled;
        if (library != null) {
            this.library = library;
        }
        this.randomOrder = randomOrder;
    }

    /** 下次載入時要顯示的插圖 id（例如設定檔記住的上次那張）；null／空白表示第一張。 */
    void setPreferredId(String id) {
        preferredId = id == null || id.isBlank() ? null : id.trim();
    }

    String preferredId() {
        return preferredId;
    }

    /** 目前顯示的插圖 id；沒有插圖時為 null。 */
    String currentId() {
        if (!active()) {
            return null;
        }
        int i = clampIndex(index);
        return i < ids.size() ? ids.get(i) : null;
    }

    void reload() {
        int generation;
        synchronized (loadLock) {
            generation = ++loadGeneration;
            images.clear();
            anchors.clear();
            ids.clear();
            index = 0;
            outgoing = null;
            crossfading = false;
            fadeStart = 0;
            if (!enabled) {
                loadedGeneration = generation;
            }
        }
        if (!enabled) {
            return;
        }
        final int gen = generation;
        final HomeIllustrationLibrary lib = library;
        Thread thread = new Thread(() -> {
            loadGeneration(gen, lib);
            SwingUtilities.invokeLater(() -> {
                if (gen == loadGeneration) {
                    repaint.run();
                }
            });
        }, "home-album-load");
        thread.setDaemon(true);
        thread.start();
    }

    /** 測試用：在呼叫執行緒上等本輪載入結束（EDT 上會改為同步載入，避免跟 invokeLater 互鎖）。 */
    void awaitReloadForTests(long timeoutMs) {
        int gen = loadGeneration;
        if (SwingUtilities.isEventDispatchThread()) {
            loadGeneration(gen, library);
            return;
        }
        long deadline = System.currentTimeMillis() + Math.max(1L, timeoutMs);
        while (System.currentTimeMillis() < deadline) {
            synchronized (loadLock) {
                if (loadedGeneration >= gen) {
                    break;
                }
            }
            try {
                Thread.sleep(15);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void loadGeneration(int generation, HomeIllustrationLibrary lib) {
        synchronized (loadLock) {
            if (loadedGeneration >= generation) {
                return;
            }
            if (generation != loadGeneration) {
                return;
            }
            images.clear();
            anchors.clear();
            ids.clear();
            if (!enabled) {
                loadedGeneration = generation;
                return;
            }
            for (HomeIllustrationLibrary.Entry entry : lib.downloaded()) {
                if (generation != loadGeneration) {
                    return;
                }
                Path path = lib.imageFile(entry.id);
                BufferedImage img = loadImage(path);
                if (img != null) {
                    images.add(img);
                    anchors.add(anchorFor(entry.id, path, img));
                    ids.add(entry.id);
                }
            }
            // #1621 顯示上次那張；不在圖庫了才退回第一張。
            int keep = preferredId == null ? -1 : ids.indexOf(preferredId);
            index = Math.max(0, keep);
            loadedGeneration = generation;
        }
    }

    /** 原本內建的四張用手調過的泡泡位置；伺服器新增的圖走 sidecar／估臉。 */
    static HomeBubbleAnchor.Spec anchorFor(String id, Path path, BufferedImage img) {
        if (HomeBubbleAnchor.hasSpecForId(id)) {
            return HomeBubbleAnchor.specFor(HomeIllustration.fromId(id));
        }
        return HomeAlbumAnchor.resolve(path, img);
    }

    int size() {
        return images.size();
    }

    boolean active() {
        return enabled && !images.isEmpty();
    }

    BufferedImage currentImage() {
        if (!active()) {
            return null;
        }
        return images.get(clampIndex(index));
    }

    int currentWidth() {
        BufferedImage img = currentImage();
        return img == null ? 1 : img.getWidth();
    }

    int currentHeight() {
        BufferedImage img = currentImage();
        return img == null ? 1 : img.getHeight();
    }

    HomeBubbleAnchor.Spec currentAnchor() {
        if (!active() || anchors.isEmpty()) {
            return HomeBubbleAnchor.safeTopFallback();
        }
        int i = clampIndex(index);
        if (i >= anchors.size()) {
            return HomeBubbleAnchor.safeTopFallback();
        }
        HomeBubbleAnchor.Spec spec = anchors.get(i);
        return spec == null ? HomeBubbleAnchor.safeTopFallback() : spec;
    }

    void paint(Graphics2D g, Rectangle content) {
        if (!active() || content == null) {
            return;
        }
        BufferedImage current = currentImage();
        if (current == null) {
            return;
        }
        if (crossfading && outgoing != null && !reducedMotion) {
            float t = crossfadeProgress();
            if (t >= 1f) {
                crossfading = false;
                outgoing = null;
                drawCover(g, current, content, 1f);
            } else {
                drawCover(g, outgoing, content, 1f - t);
                drawCover(g, current, content, t);
            }
        } else {
            drawCover(g, current, content, 1f);
        }
    }

    /** 按「換圖」：照順序（或隨機）換下一張，並記成之後要顯示的那張。 */
    boolean cycleNext() {
        if (!active()) {
            return false;
        }
        if (images.size() > 1) {
            int next = randomOrder ? pickRandomOther(index) : nextSequential(index);
            beginTransition(next);
        }
        preferredId = currentId();
        return true;
    }

    void settleDisplayForTests() {
        crossfading = false;
        outgoing = null;
    }

    boolean tickCrossfade() {
        if (!crossfading || reducedMotion) {
            return false;
        }
        float t = crossfadeProgress();
        if (t >= 1f) {
            crossfading = false;
            outgoing = null;
            repaint.run();
            return true;
        }
        repaint.run();
        return true;
    }

    private void beginTransition(int nextIndex) {
        if (!active()) {
            return;
        }
        BufferedImage next = images.get(clampIndex(nextIndex));
        BufferedImage prev = images.get(clampIndex(index));
        index = clampIndex(nextIndex);
        if (reducedMotion || prev == next) {
            outgoing = null;
            crossfading = false;
            repaint.run();
            return;
        }
        outgoing = prev;
        fadeStart = System.currentTimeMillis();
        crossfading = true;
        repaint.run();
    }

    private float crossfadeProgress() {
        if (!crossfading) {
            return 1f;
        }
        long elapsed = System.currentTimeMillis() - fadeStart;
        return Math.min(1f, elapsed / (float) CROSS_FADE_MS);
    }

    private int nextSequential(int current) {
        return (current + 1) % images.size();
    }

    private int pickRandomOther(int current) {
        if (images.size() <= 1) {
            return current;
        }
        int next = current;
        for (int tries = 0; tries < 8 && next == current; tries++) {
            next = random.nextInt(images.size());
        }
        if (next == current) {
            next = nextSequential(current);
        }
        return next;
    }

    private static int clampIndex(int i) {
        return Math.max(0, i);
    }

    private static BufferedImage loadImage(Path path) {
        try {
            BufferedImage raw = ImageIO.read(path.toFile());
            return downscale(raw, MAX_EDGE);
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    static BufferedImage downscale(BufferedImage raw, int maxEdge) {
        if (raw == null) {
            return null;
        }
        int w = raw.getWidth();
        int h = raw.getHeight();
        if (w <= 0 || h <= 0) {
            return raw;
        }
        int edge = Math.max(w, h);
        if (edge <= maxEdge) {
            return raw;
        }
        double scale = maxEdge / (double) edge;
        int tw = Math.max(1, (int) Math.round(w * scale));
        int th = Math.max(1, (int) Math.round(h * scale));
        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(raw, 0, 0, tw, th, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** 減色抖色結果依（圖片、顯示尺寸）快取；淡入淡出時新舊兩張各一份（#1533）。 */
    private final LowFiDither.Cache lowFiCache = new LowFiDither.Cache(4);

    LowFiDither.Cache lowFiCache() {
        return lowFiCache;
    }

    private void drawCover(Graphics2D g, BufferedImage img, Rectangle content, float alpha) {
        if (img == null || content.width < 1 || content.height < 1) {
            return;
        }
        Rectangle draw = HomeBubbleAnchor.imageDrawRect(content.width, content.height, img.getWidth(), img.getHeight());
        // 拖曳縮放時尺寸天天在變：先拿舊尺寸的結果拉伸頂著，停頓後才在背景重算（#1394）。
        BufferedImage lowFi = lowFiCache.getWhileResizing(img, content.width, content.height, draw, repaint);
        Composite saved = g.getComposite();
        Object savedInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        if (alpha < 1f) {
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        }
        // 高 DPI 螢幕上也保持顆粒感，不做平滑。
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(lowFi, content.x, content.y, content.width, content.height, null);
        if (savedInterp != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, savedInterp);
        }
        g.setComposite(saved);
    }
}
