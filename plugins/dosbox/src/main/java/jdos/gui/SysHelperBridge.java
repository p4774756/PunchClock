package jdos.gui;

import com.example.plugin.dosbox.DosEngine;
import jdos.hardware.AudioLayer;
import jdos.ints.Mouse;
import jdos.sdl.GUI;

import javax.sound.sampled.BooleanControl;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;

/**
 * SysHelper 新增（#1649）：把 jDOSBox 接到外掛的 Swing 面板。取代原本的 MainFrame／MainApplet：
 * 不開視窗、不全螢幕、不移動系統滑鼠（鎖定滑鼠由外掛面板處理），結束時只結束模擬器執行緒。
 *
 * <p>每次啟動都在全新的類別載入器裡（見 {@code EngineLoader}），所以這裡可以放心使用 jDOSBox 的全域變數。
 */
public final class SysHelperBridge implements DosEngine, GUI {

    private volatile Display display;
    private volatile Thread thread;
    private volatile boolean muted;

    // ---- DosEngine ----

    @Override
    public synchronized void start(final String[] args, Display d) {
        if (thread != null) {
            throw new IllegalStateException("already started");
        }
        this.display = d;
        Thread t = new Thread(() -> {
            Throwable error = null;
            try {
                // 沒有重編譯器：照 jDOSBox 未簽章 applet 的方式關掉相關最佳化
                jdos.Dosbox.allPrivileges = false;
                Main.main(SysHelperBridge.this, args);
            } catch (MainBase.ShutdownException | MainBase.KillException e) {
                // 正常結束
            } catch (Throwable e) {
                error = e;
            } finally {
                Main.hostPaused = false;
                Main.mouse_locked = false;
                try {
                    AudioLayer.stop();
                } catch (Throwable ignored) {
                    // 沒開過音效
                }
                Display out = display;
                if (out != null) {
                    out.ended(error);
                }
            }
        }, "syshelper-dos");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        thread = t;
        t.start();
    }

    @Override
    public void setPaused(boolean paused) {
        synchronized (Main.pauseMutex) {
            Main.hostPaused = paused;
            Main.pauseMutex.notifyAll();
        }
    }

    @Override
    public boolean isPaused() {
        return Main.hostPaused;
    }

    @Override
    public boolean isRunning() {
        Thread t = thread;
        return t != null && t.isAlive();
    }

    @Override
    public boolean stop(long timeoutMillis) {
        Thread t = thread;
        if (t == null) {
            return true;
        }
        synchronized (Main.pauseMutex) {
            Main.hostPaused = false;
            Main.paused = false;
            Main.pauseMutex.notifyAll();
        }
        MainBase.events.add(null);
        try {
            t.join(Math.max(1, timeoutMillis));
            if (t.isAlive()) {
                t.interrupt();
                t.join(500);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return !t.isAlive();
    }

    @Override
    public void key(KeyEvent event) {
        if (isRunning()) {
            Main.addKeyEvent(event);
        }
    }

    @Override
    public void mouse(MouseEvent event) {
        if (isRunning() && !Main.mouse_locked) {
            Main.addMouseEvent(event);
        }
    }

    @Override
    public void mouseRelative(MouseEvent event, int dx, int dy) {
        if (!isRunning() || Mouse.mouse == null) {
            return;
        }
        float sens = Main.mouse_sensitivity / 100.0f;
        float absX = (Mouse.mouse.x + dx * sens) / Math.max(1, Mouse.mouse.max_x);
        float absY = (Mouse.mouse.y + dy * sens) / Math.max(1, Mouse.mouse.max_y);
        Main.addMouseEvent(new Main.MouseEvent2(event, dx, dy, absX, absY, 0, 0));
    }

    @Override
    public void focus(boolean focused) {
        if (isRunning()) {
            Main.addEvent(new MainBase.FocusChangeEvent(focused));
        }
    }

    @Override
    public Dimension screenSize() {
        if (Main.buffer2[Main.front] == null || Main.screen_width <= 0 || Main.screen_height <= 0) {
            return null;
        }
        return new Dimension(Main.screen_width, Main.screen_height);
    }

    @Override
    public boolean paint(Graphics2D g, int x, int y, int width, int height) {
        synchronized (Main.paintMutex) {
            BufferedImage img = Main.buffer2[Main.front];
            if (img == null || width <= 0 || height <= 0) {
                return false;
            }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int bw = Math.min(Main.buffer_width, img.getWidth());
            int bh = Math.min(Main.buffer_height, img.getHeight());
            g.drawImage(img, x, y, x + width, y + height, 0, 0, bw, bh, null);
            return true;
        }
    }

    @Override
    public void setMuted(boolean m) {
        muted = m;
        applyMute();
    }

    private void applyMute() {
        try {
            if (AudioLayer.line != null && AudioLayer.line.isControlSupported(BooleanControl.Type.MUTE)) {
                ((BooleanControl) AudioLayer.line.getControl(BooleanControl.Type.MUTE)).setValue(muted);
            }
        } catch (Throwable ignored) {
            // 音效裝置不支援靜音控制
        }
    }

    // ---- jdos.sdl.GUI ----

    @Override
    public void setSize(int cx, int cy) {
        Display d = display;
        if (d != null) {
            d.screenResized(cx, cy);
        }
        applyMute();
    }

    @Override
    public void dopaint() {
        Display d = display;
        if (d != null) {
            d.frameReady();
        }
    }

    @Override
    public void showProgress(String msg, int percent) {
    }

    @Override
    public void setTitle(String title) {
    }

    @Override
    public void showCursor(boolean on) {
        Display d = display;
        if (d != null) {
            d.cursorVisible(on);
        }
    }

    @Override
    public void captureMouse(boolean on) {
        Display d = display;
        if (d != null) {
            d.mouseLocked(Main.mouse_locked);
        }
    }

    /** 辦公室裡不切全螢幕（Alt+Enter 不做事）。 */
    @Override
    public void fullScreenToggle() {
    }
}
