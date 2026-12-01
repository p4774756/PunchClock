package com.example.ui;

import com.example.pet.DesktopPetSpriteLoader;

import javax.imageio.ImageIO;
import javax.swing.BoundedRangeModel;
import javax.swing.JComponent;
import javax.swing.JProgressBar;
import javax.swing.Timer;
import javax.swing.event.ChangeListener;
import javax.swing.plaf.basic.BasicProgressBarUI;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 粉紅傳檔進度條：軌道自繪，填充緣站萌寵小人（走路／跑步／待機／完成揮手）。
 */
public final class PetWalkerProgressBarUI extends BasicProgressBarUI {

    static final Color TRACK = new Color(0x2C, 0x20, 0x4C);
    static final Color FILL = new Color(0xFF, 0x78, 0xB5);

    private static final int TEXT_PAD = 4;
    private static final int FOOT_INSET = 2;
    private static final Color TEXT_ON_FILL = new Color(0x2C, 0x20, 0x4C);
    private static final Color TEXT_ON_TRACK = Color.WHITE;
    private static final int PET_TEXT_GAP = 2;
    private static final int WALK_MS = 90;
    private static final int RUN_MS = 55;
    private static final int INDET_MS = 140;
    /** 不確定進度單向來回的幀數（每幀 INDET_MS）。 */
    static final int INDET_HALF_CYCLE = 20;
    private static final int IDLE_MS = 280;
    private static final double CHASE_WALK = 22.0;
    private static final double CHASE_RUN = 48.0;
    private static final int RUN_TARGET_JUMP = 80;
    private static final int WAVE_TICKS = 14;
    private static final int HOP_PEAK = 6;
    private static final int RUN_BOB_PEAK = 3;
    private static final String[] RUN_RIGHT = {
            "/pet/milu/run/right_01.png",
            "/pet/milu/run/right_02.png",
            "/pet/milu/run/right_03.png",
            "/pet/milu/run/right_04.png",
            "/pet/milu/run/right_05.png",
            "/pet/milu/run/right_06.png"
    };

    private enum Motion {
        IDLE, WALK, RUN, WAVE, INDETERMINATE
    }

    private DesktopPetSpriteLoader.Frames frames;
    private BufferedImage[] runFrames;
    private double displayValue;
    private int targetValue;
    private Motion motion = Motion.IDLE;
    private int animTick;
    private int waveLeft;
    private int hopTick = -1;
    private boolean waveDoneAtFull;
    private int indetFrame;
    private long lastTargetChangeMs;
    private int prevTargetValue;
    private Timer motionTimer;
    private ChangeListener modelListener;
    private PropertyChangeListener modelPropertyListener;
    private PropertyChangeListener indeterminateListener;
    private HierarchyListener hierarchyListener;
    private BoundedRangeModel boundModel;
    private int lastFillEdgeX;
    private int lastPetMinX;
    private int lastPetMaxX;
    private int lastTextLeftX;
    private int lastTrackY;
    private int lastTrackHeight;
    private int lastTrackWidth;
    private int lastIndetBoxX;
    private int lastIndetBoxW;
    private boolean facingRight = true;
    private boolean hadFillEdge;

    @Override
    public void installUI(JComponent c) {
        super.installUI(c);
        frames = DesktopPetSpriteLoader.load();
        runFrames = loadRunFrames();
        displayValue = progressBar.getValue();
        targetValue = progressBar.getValue();
        prevTargetValue = targetValue;
        lastTargetChangeMs = System.currentTimeMillis();
        modelListener = e -> onModelValueChanged();
        modelPropertyListener = this::onModelPropertyChanged;
        indeterminateListener = e -> resetIndeterminate();
        hierarchyListener = this::onHierarchyChanged;
        bindModel(progressBar.getModel());
        progressBar.addPropertyChangeListener("model", modelPropertyListener);
        progressBar.addPropertyChangeListener("indeterminate", indeterminateListener);
        progressBar.addHierarchyListener(hierarchyListener);
        syncMotion();
    }

    @Override
    public void uninstallUI(JComponent c) {
        stopMotionTimer();
        if (modelPropertyListener != null) {
            progressBar.removePropertyChangeListener("model", modelPropertyListener);
            modelPropertyListener = null;
        }
        bindModel(null);
        modelListener = null;
        if (indeterminateListener != null) {
            progressBar.removePropertyChangeListener("indeterminate", indeterminateListener);
            indeterminateListener = null;
        }
        if (hierarchyListener != null) {
            progressBar.removeHierarchyListener(hierarchyListener);
            hierarchyListener = null;
        }
        frames = null;
        runFrames = null;
        super.uninstallUI(c);
    }

    /** 對話框關閉或聊天卡結束時停表，避免隱藏後計時器仍重繪。 */
    static void stopMotionIfPresent(JProgressBar bar) {
        if (bar != null && bar.getUI() instanceof PetWalkerProgressBarUI) {
            ((PetWalkerProgressBarUI) bar.getUI()).stopMotionTimer();
        }
    }

    /**
     * 不使用 BasicProgressBarUI 的 Animator：它只會局部重繪 bouncing box，
     * 清不到超出 box 的喵露精靈，會留下水平殘影。改由 {@link #motionTimer} 整段重繪。
     */
    @Override
    protected void startAnimationTimer() {
        // 刻意留空。
    }

    @Override
    protected void stopAnimationTimer() {
        // 刻意留空；實際停表走 {@link #stopMotionTimer()}。
    }

    private void onHierarchyChanged(HierarchyEvent event) {
        long flags = event.getChangeFlags();
        if ((flags & (HierarchyEvent.SHOWING_CHANGED | HierarchyEvent.DISPLAYABILITY_CHANGED)) == 0) {
            return;
        }
        if (isBarActive()) {
            syncMotion();
        } else {
            stopMotionTimer();
        }
    }

    private boolean isBarActive() {
        return progressBar != null && progressBar.isVisible() && progressBar.isDisplayable();
    }

    private void onModelPropertyChanged(PropertyChangeEvent event) {
        if (event == null || !"model".equals(event.getPropertyName())) {
            return;
        }
        bindModel(progressBar.getModel());
        onModelValueChanged();
    }

    private void ensureBoundToCurrentModel() {
        if (progressBar == null) {
            return;
        }
        BoundedRangeModel current = progressBar.getModel();
        if (current != boundModel) {
            bindModel(current);
            onModelValueChanged();
        }
    }

    private void bindModel(BoundedRangeModel model) {
        if (boundModel != null && modelListener != null) {
            boundModel.removeChangeListener(modelListener);
        }
        boundModel = model;
        if (boundModel != null && modelListener != null) {
            boundModel.addChangeListener(modelListener);
        }
    }

    private void onModelValueChanged() {
        int next = progressBar.getValue();
        long now = System.currentTimeMillis();
        if (Math.abs(next - prevTargetValue) >= RUN_TARGET_JUMP) {
            lastTargetChangeMs = now;
        }
        prevTargetValue = next;
        targetValue = next;
        if (targetValue < progressBar.getMaximum() && waveDoneAtFull) {
            waveDoneAtFull = false;
            hopTick = -1;
            waveLeft = 0;
        }
        syncMotion();
    }

    private void resetIndeterminate() {
        if (progressBar.isIndeterminate()) {
            motion = Motion.INDETERMINATE;
            indetFrame = 0;
            ensureMotionTimer(INDET_MS);
        } else {
            syncMotion();
        }
    }

    void syncMotion() {
        ensureBoundToCurrentModel();
        int timerMs = updateMotionState();
        if (!isBarActive() || timerMs <= 0) {
            stopMotionTimer();
            return;
        }
        ensureMotionTimer(timerMs);
    }

    /**
     * 依目前進度更新動作；回傳建議的計時間隔毫秒，0 表示不用跑表。
     * 不顯示時仍要更新狀態，離屏測試才能用 {@link #advanceAnimationTickForTest()} 追趕。
     */
    private int updateMotionState() {
        if (progressBar.isIndeterminate()) {
            motion = Motion.INDETERMINATE;
            return INDET_MS;
        }
        int max = Math.max(1, progressBar.getMaximum());
        if (targetValue >= max && Math.abs(displayValue - max) < 0.5) {
            if (!waveDoneAtFull) {
                if (motion != Motion.WAVE) {
                    motion = Motion.WAVE;
                    waveLeft = WAVE_TICKS;
                    hopTick = 0;
                }
                return WALK_MS;
            }
            motion = Motion.IDLE;
            return IDLE_MS;
        }
        if (chasing()) {
            if (shouldRun()) {
                motion = Motion.RUN;
                return RUN_MS;
            }
            motion = Motion.WALK;
            return WALK_MS;
        }
        motion = Motion.IDLE;
        return IDLE_MS;
    }

    private boolean chasing() {
        return Math.abs(targetValue - displayValue) > 0.4;
    }

    private boolean shouldRun() {
        if (Math.abs(targetValue - displayValue) >= RUN_TARGET_JUMP) {
            return true;
        }
        long elapsed = System.currentTimeMillis() - lastTargetChangeMs;
        return elapsed < 450 && Math.abs(targetValue - displayValue) > 40;
    }

    private void ensureMotionTimer(int delayMs) {
        if (!isBarActive()) {
            stopMotionTimer();
            return;
        }
        if (motionTimer != null && motionTimer.getDelay() == delayMs && motionTimer.isRunning()) {
            return;
        }
        stopMotionTimer();
        motionTimer = new Timer(delayMs, e -> tick());
        motionTimer.setRepeats(true);
        motionTimer.start();
    }

    private void stopMotionTimer() {
        if (motionTimer != null) {
            motionTimer.stop();
            motionTimer = null;
        }
    }

    private void tick() {
        ensureBoundToCurrentModel();
        if (progressBar.isIndeterminate()) {
            indetFrame++;
            animTick++;
            progressBar.repaint();
            return;
        }
        if (motion == Motion.IDLE) {
            animTick++;
            progressBar.repaint();
            return;
        }
        int max = Math.max(1, progressBar.getMaximum());
        if (motion == Motion.WAVE) {
            animTick++;
            if (hopTick >= 0 && hopTick < WAVE_TICKS / 2) {
                hopTick++;
            } else if (hopTick >= WAVE_TICKS / 2) {
                hopTick++;
            }
            waveLeft--;
            if (waveLeft <= 0) {
                displayValue = max;
                waveDoneAtFull = true;
                motion = Motion.IDLE;
                hopTick = -1;
                stopMotionTimer();
            }
            progressBar.repaint();
            syncMotion();
            return;
        }
        double step = motion == Motion.RUN ? CHASE_RUN : CHASE_WALK;
        if (displayValue < targetValue) {
            displayValue = Math.min(targetValue, displayValue + step);
        } else if (displayValue > targetValue) {
            displayValue = Math.max(targetValue, displayValue - step);
        }
        animTick++;
        syncStringFromDisplay();
        progressBar.repaint();
        syncMotion();
    }

    boolean isMotionTimerRunning() {
        return motionTimer != null && motionTimer.isRunning();
    }

    /** Headless 測試：定住進度並停住動畫。 */
    void freezeAtValue(int value) {
        stopMotionTimer();
        targetValue = value;
        displayValue = value;
        int max = Math.max(1, progressBar.getMaximum());
        if (value <= 0) {
            waveDoneAtFull = false;
            motion = Motion.IDLE;
            animTick = 0;
        } else if (value >= max) {
            waveDoneAtFull = true;
            motion = Motion.IDLE;
            animTick = 0;
        } else {
            waveDoneAtFull = false;
            motion = Motion.RUN;
            animTick = 2; // 第 3 幀跨步最明顯
        }
        hopTick = -1;
        syncStringFromDisplay();
        progressBar.repaint();
    }

    /** 下載結束時立刻對齊填色與 100%，避免百分比超前。 */
    void completeNow() {
        int max = Math.max(1, progressBar.getMaximum());
        if (progressBar.isIndeterminate()) {
            progressBar.setIndeterminate(false);
        }
        progressBar.setValue(max);
        targetValue = max;
        displayValue = max;
        prevTargetValue = max;
        waveDoneAtFull = false;
        motion = Motion.WAVE;
        hopTick = 0;
        waveLeft = WAVE_TICKS;
        progressBar.setStringPainted(true);
        progressBar.setString("100%");
        if (isBarActive()) {
            ensureMotionTimer(WALK_MS);
        } else {
            stopMotionTimer();
        }
        progressBar.repaint();
    }

    int displayPercent() {
        int max = Math.max(1, progressBar.getMaximum());
        return (int) Math.min(100L, Math.round(100.0 * displayValue / max));
    }

    private String percentText() {
        return displayPercent() + "%";
    }

    private void syncStringFromDisplay() {
        if (progressBar == null || progressBar.isIndeterminate() || !progressBar.isStringPainted()) {
            return;
        }
        String next = percentText();
        if (!next.equals(progressBar.getString())) {
            progressBar.setString(next);
        }
    }

    /** Headless 測試：定住進度並指定跑步影格（0-based）。 */
    void freezeAtRunFrame(int value, int frame) {
        freezeAtValue(value);
        motion = Motion.RUN;
        facingRight = true;
        animTick = Math.max(0, frame);
        progressBar.repaint();
    }

    /** Headless 測試：定住進度並指定走路影格（0-based）。 */
    void freezeAtWalkFrame(int value, int frame) {
        freezeAtValue(value);
        motion = Motion.WALK;
        facingRight = true;
        animTick = Math.max(0, frame);
        progressBar.repaint();
    }

    /** Headless 測試：連續追趕用。 */
    void setTargetValueForTest(int value) {
        targetValue = value;
        progressBar.setValue(value);
        syncMotion();
    }

    /** Headless 測試：推進一幀動畫。 */
    void advanceAnimationTickForTest() {
        tick();
    }

    double displayValueForTest() {
        return displayValue;
    }

    int targetValueForTest() {
        return targetValue;
    }

    String motionForTest() {
        return motion.name();
    }

    BufferedImage spriteForTest() {
        return pickSprite();
    }

    int lastFillEdgeXForTest() {
        return lastFillEdgeX;
    }

    int lastPetMinXForTest() {
        return lastPetMinX;
    }

    int lastPetMaxXForTest() {
        return lastPetMaxX;
    }

    int lastTextLeftXForTest() {
        return lastTextLeftX;
    }

    int lastTrackYForTest() {
        return lastTrackY;
    }

    int lastTrackHeightForTest() {
        return lastTrackHeight;
    }

    int lastTrackWidthForTest() {
        return lastTrackWidth;
    }

    int lastIndetBoxXForTest() {
        return lastIndetBoxX;
    }

    int lastIndetBoxWForTest() {
        return lastIndetBoxW;
    }

    boolean facingRightForTest() {
        return facingRight;
    }

    void setFacingRightForTest(boolean facingRight) {
        this.facingRight = facingRight;
        progressBar.repaint();
    }

    /**
     * Headless 測試：停在不確定進度的指定幀（0 為左端往右，
     * {@link #INDET_HALF_CYCLE} 為右端往左）。
     */
    void freezeIndeterminateFrame(int frame) {
        stopMotionTimer();
        if (!progressBar.isIndeterminate()) {
            progressBar.setIndeterminate(true);
        }
        motion = Motion.INDETERMINATE;
        indetFrame = Math.max(0, frame);
        animTick = indetFrame;
        IndetBox box = computeIndetBox(0, Math.max(1, progressBar.getWidth()));
        facingRight = box.facingRight;
        progressBar.repaint();
    }

    @Override
    protected void paintDeterminate(Graphics g, JComponent c) {
        paintBar(g, c, false);
    }

    @Override
    protected void paintIndeterminate(Graphics g, JComponent c) {
        paintBar(g, c, true);
    }

    private void paintBar(Graphics g, JComponent c, boolean indeterminate) {
        ensureBoundToCurrentModel();
        Insets b = progressBar.getInsets();
        int width = progressBar.getWidth() - (b.right + b.left);
        int height = progressBar.getHeight() - (b.top + b.bottom);
        if (width <= 0 || height <= 0) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int x = b.left;
            int y = b.top;
            // 先清掉整個元件（含邊框內距），避免局部重繪或透明殘留上一幀喵露。
            Color bg = progressBar.getBackground();
            g2.setColor(bg != null ? bg : TRACK);
            g2.fillRect(0, 0, progressBar.getWidth(), progressBar.getHeight());
            int arc = Math.max(6, Math.min(height, 12));
            Shape trackShape = new RoundRectangle2D.Float(x, y, width, height, arc, arc);
            g2.setColor(TRACK);
            g2.fill(trackShape);

            int fillEdgeX;
            int indetBoxX = x;
            int indetBoxW = 0;
            if (indeterminate) {
                IndetBox box = computeIndetBox(x, width);
                facingRight = box.facingRight;
                indetBoxX = box.x;
                indetBoxW = box.width;
                if (indetBoxW > 0) {
                    fillTrack(g2, trackShape, indetBoxX, y, indetBoxW, height);
                }
                // 喵露站在行進方向的前緣。
                fillEdgeX = box.facingRight ? indetBoxX + indetBoxW : indetBoxX;
            } else {
                facingRight = true;
                int max = Math.max(1, progressBar.getMaximum());
                int amount = (int) Math.round(width * (displayValue / max));
                amount = Math.min(width, Math.max(0, amount));
                if (amount > 0) {
                    fillTrack(g2, trackShape, x, y, amount, height);
                }
                fillEdgeX = x + amount;
            }
            // 面向已在繪製填色前決定，才能選對精靈。
            PetMetrics pet = measurePet();
            String text = !indeterminate && progressBar.isStringPainted() ? percentText() : null;
            int textLeft = x + width;
            if (text != null && !text.isEmpty()) {
                FontMetrics fm = g2.getFontMetrics();
                int sw = fm.stringWidth(text);
                textLeft = x + width - sw - TEXT_PAD;
            }
            int petMinX = x;
            int petMaxX = Math.max(petMinX, text == null || text.isEmpty() ? x + width : textLeft - PET_TEXT_GAP);
            lastFillEdgeX = fillEdgeX;
            hadFillEdge = true;
            lastPetMinX = petMinX;
            lastPetMaxX = petMaxX;
            lastTextLeftX = textLeft;
            lastTrackY = y;
            lastTrackHeight = height;
            lastTrackWidth = width;
            lastIndetBoxX = indetBoxX;
            lastIndetBoxW = indetBoxW;

            int footBaselineY = y + height - FOOT_INSET;
            drawPet(g2, fillEdgeX, footBaselineY, pet, petMinX, petMaxX);

            if (text != null && !text.isEmpty()) {
                paintStringRight(g2, x, y, width, height, text, fillEdgeX);
            }
        } finally {
            g2.dispose();
        }
    }

    private void fillTrack(Graphics2D g2, Shape trackShape, int fillX, int fillY, int fillW, int fillH) {
        Shape oldClip = g2.getClip();
        g2.clip(trackShape);
        g2.setColor(FILL);
        g2.fillRect(fillX, fillY, fillW, fillH);
        g2.setClip(oldClip);
    }

    private void paintStringRight(Graphics2D g2, int x, int y, int width, int height, String text,
                                  int fillEdgeX) {
        FontMetrics fm = g2.getFontMetrics();
        int sw = fm.stringWidth(text);
        int sx = x + width - sw - TEXT_PAD;
        int sy = y + (height - fm.getHeight()) / 2 + fm.getAscent();
        boolean overFill = fillEdgeX >= sx - 2;
        Color ink = overFill ? TEXT_ON_FILL : TEXT_ON_TRACK;
        Color halo = overFill ? new Color(255, 255, 255, 120) : new Color(0, 0, 0, 90);
        g2.setColor(halo);
        g2.drawString(text, sx, sy + 1);
        g2.setColor(ink);
        g2.drawString(text, sx, sy);
    }

    private void drawPet(Graphics2D g2, int footX, int footBaselineY, PetMetrics pet, int minX, int maxX) {
        if (pet.sprite == null || pet.drawW <= 0 || pet.drawH <= 0) {
            return;
        }
        int hop = hopOffsetY();
        int footFromLeft = facingRight ? pet.footOffsetX : pet.drawW - pet.footOffsetX;
        int drawX = footX - footFromLeft;
        int drawY = footBaselineY - pet.footOffsetY - hop;
        if (drawX < minX) {
            drawX = minX;
        }
        if (drawX + pet.drawW > maxX) {
            drawX = maxX - pet.drawW;
        }
        if (drawX < minX) {
            drawX = minX;
        }
        if (facingRight) {
            g2.drawImage(pet.sprite, drawX, drawY, pet.drawW, pet.drawH, null);
        } else {
            g2.drawImage(pet.sprite, drawX + pet.drawW, drawY, -pet.drawW, pet.drawH, null);
        }
        if (showsMotionFx()) {
            drawRunFx(g2, drawX, footBaselineY - hop, minX, maxX);
        }
    }

    private boolean showsMotionFx() {
        return motion == Motion.RUN || motion == Motion.INDETERMINATE;
    }

    private void drawRunFx(Graphics2D g2, int petLeft, int footY, int minX, int maxX) {
        int phase = Math.floorMod(currentRunFrame(), 6);
        int dir = facingRight ? 1 : -1;
        int originX = facingRight ? petLeft + 6 : petLeft + 22;
        Color puff = new Color(255, 214, 232, 140);
        Color line = new Color(255, 230, 244, 180);
        g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 0; i < 3; i++) {
            int px = originX - dir * (6 + i * 5 + (phase % 3));
            int py = footY - 3 - ((phase + i) % 3);
            int r = 2 + ((phase + i) % 3);
            if (px - r >= minX && px + r <= maxX) {
                g2.setColor(puff);
                g2.fillOval(px - r, py - r, r * 2, r * 2);
            }
        }
        g2.setColor(line);
        for (int i = 0; i < 2; i++) {
            int y = footY - 10 - i * 5;
            int xNear = originX - dir * 2;
            int xFar = xNear - dir * (8 + phase % 3);
            int x1 = Math.min(xNear, xFar);
            int x2 = Math.max(xNear, xFar);
            if (x1 >= minX && x2 <= maxX) {
                g2.drawLine(xFar, y, xNear, y - 1);
            }
        }
    }

    private int hopOffsetY() {
        if (motion == Motion.WAVE && hopTick >= 0) {
            double phase = hopTick / (double) (WAVE_TICKS / 2);
            if (phase > 1) {
                phase = 2 - phase;
            }
            return (int) Math.round(HOP_PEAK * Math.sin(phase * Math.PI));
        }
        if (motion == Motion.RUN || motion == Motion.WALK || motion == Motion.INDETERMINATE) {
            int[] bob = {0, 2, RUN_BOB_PEAK, 1, 2, RUN_BOB_PEAK - 1};
            return bob[Math.floorMod(currentRunFrame(), bob.length)];
        }
        if (motion == Motion.IDLE) {
            return (int) Math.round((1 + Math.sin(animTick * 0.5)) * 0.8);
        }
        return 0;
    }

    private PetMetrics measurePet() {
        PetMetrics metrics = new PetMetrics();
        metrics.sprite = pickSprite();
        if (metrics.sprite == null) {
            return metrics;
        }
        double petScale = computePetScale(metrics.sprite);
        metrics.drawW = Math.max(1, (int) Math.round(metrics.sprite.getWidth() * petScale));
        metrics.drawH = Math.max(1, (int) Math.round(metrics.sprite.getHeight() * petScale));
        metrics.footOffsetX = (int) Math.round(DesktopPetSpriteLoader.ANCHOR_X * petScale);
        metrics.footOffsetY = (int) Math.round(DesktopPetSpriteLoader.ANCHOR_Y * petScale);
        metrics.rightOverhang = Math.max(0, metrics.drawW - metrics.footOffsetX);
        return metrics;
    }

    private double computePetScale(java.awt.image.BufferedImage sprite) {
        Insets insets = progressBar.getInsets();
        int inner = Math.max(1, progressBar.getHeight() - insets.top - insets.bottom);
        // 頭上留跳躍空間，腳下留一點內距，避免滿版軌道把小人裁切。
        int targetHeight = Math.max(18, inner - HOP_PEAK - FOOT_INSET - 2);
        int srcFoot = DesktopPetSpriteLoader.ANCHOR_Y;
        return targetHeight / (double) Math.max(1, srcFoot);
    }

    private BufferedImage pickSprite() {
        if (motion == Motion.WAVE) {
            if (frames != null && frames.waveCount() > 0) {
                return frames.wave(Math.floorDiv(animTick, 2));
            }
        } else if (motion == Motion.IDLE) {
            if (frames != null) {
                return frames.breath(Math.floorDiv(animTick, 2));
            }
        } else if (motion == Motion.WALK) {
            if (frames != null) {
                if (!facingRight && frames.walkLeftCount() > 0) {
                    return frames.walkLeft(animTick);
                }
                if (frames.walkRightCount() > 0) {
                    return frames.walkRight(animTick);
                }
            }
        } else {
            BufferedImage running = runFrame(currentRunFrame());
            if (running != null) {
                return running;
            }
            if (frames != null) {
                if (!facingRight && frames.walkLeftCount() > 0) {
                    return frames.walkLeft(Math.floorMod(
                            motion == Motion.INDETERMINATE ? indetFrame : animTick,
                            frames.walkLeftCount()));
                }
                if (frames.walkRightCount() > 0) {
                    int walkFrames = Math.max(1, frames.walkRightCount());
                    int index = motion == Motion.INDETERMINATE ? indetFrame : animTick;
                    return frames.walkRight(Math.floorMod(index, walkFrames));
                }
            }
        }
        return null;
    }

    private int currentRunFrame() {
        if (motion == Motion.IDLE || motion == Motion.WAVE) {
            return 0;
        }
        if (motion == Motion.INDETERMINATE) {
            return indetFrame;
        }
        return animTick;
    }

    int runFrameCountForTest() {
        return runFrames == null ? 0 : runFrames.length;
    }

    BufferedImage runFrame(int index) {
        if (runFrames == null || runFrames.length == 0) {
            return null;
        }
        return runFrames[Math.floorMod(index, runFrames.length)];
    }

    private static final Object RUN_FRAMES_LOCK = new Object();
    private static BufferedImage[] cachedRunFrames;
    private static final java.util.concurrent.atomic.AtomicInteger RUN_DECODE_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();

    /** 跑步影格只解碼一次，之後共用同一份唯讀陣列，避免每次建進度條都在 EDT 讀 PNG。 */
    static BufferedImage[] loadRunFrames() {
        synchronized (RUN_FRAMES_LOCK) {
            if (cachedRunFrames == null) {
                cachedRunFrames = decodeRunFrames();
            }
            return cachedRunFrames;
        }
    }

    /** 背景預載用。 */
    public static void preloadRunFrames() {
        loadRunFrames();
    }

    static int runDecodeCountForTest() {
        return RUN_DECODE_COUNT.get();
    }

    static void clearRunFramesCacheForTest() {
        synchronized (RUN_FRAMES_LOCK) {
            cachedRunFrames = null;
        }
    }

    private static BufferedImage[] decodeRunFrames() {
        RUN_DECODE_COUNT.incrementAndGet();
        List<BufferedImage> loaded = new ArrayList<BufferedImage>();
        for (String path : RUN_RIGHT) {
            try (InputStream in = PetWalkerProgressBarUI.class.getResourceAsStream(path)) {
                if (in == null) {
                    continue;
                }
                BufferedImage image = ImageIO.read(in);
                if (image != null) {
                    loaded.add(image);
                }
            } catch (IOException ignored) {
                // 單張失敗就略過，其餘影格照常。
            }
        }
        return loaded.toArray(new BufferedImage[0]);
    }

    @Override
    protected Color getSelectionForeground() {
        return Color.WHITE;
    }

    @Override
    protected Color getSelectionBackground() {
        return new Color(30, 41, 59);
    }

    /**
     * 用自己的幀計數計算不確定進度色塊，不走 {@code getBox()}，
     * 以免綁定父類 Animator 的局部重繪。
     */
    private IndetBox computeIndetBox(int trackX, int trackW) {
        IndetBox box = new IndetBox();
        int boxW = Math.max(1, Math.min(trackW, Math.max(24, trackW / 5)));
        int travel = Math.max(0, trackW - boxW);
        int half = INDET_HALF_CYCLE;
        int phase = Math.floorMod(indetFrame, half * 2);
        boolean goingRight = phase < half;
        int offset = 0;
        if (travel > 0 && half > 1) {
            if (goingRight) {
                offset = (int) Math.round(travel * (phase / (double) (half - 1)));
            } else {
                int back = phase - half;
                offset = (int) Math.round(travel * (1.0 - (back / (double) (half - 1))));
            }
            offset = Math.min(travel, Math.max(0, offset));
        } else {
            goingRight = true;
        }
        box.x = trackX + offset;
        box.width = boxW;
        box.facingRight = goingRight;
        return box;
    }

    private static final class IndetBox {
        int x;
        int width;
        boolean facingRight;
    }

    private static final class PetMetrics {
        java.awt.image.BufferedImage sprite;
        int drawW;
        int drawH;
        int footOffsetX;
        int footOffsetY;
        int rightOverhang;
    }
}
