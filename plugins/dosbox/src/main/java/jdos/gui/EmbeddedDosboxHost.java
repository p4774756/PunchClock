package jdos.gui;

import jdos.hardware.AudioLayer;
import jdos.sdl.GUI;

import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 將 jDOSBox 0.74.31 內嵌到 SysHelper Swing 分頁的宿主橋接器。
 * - 實作 {@link GUI} 攔截畫面更新，不建立外部 JFrame
 * - 同一時間只允許一個模擬器實例，停止或切換遊戲時乾淨釋放執行緒與靜態狀態
 * - 預設靜音，支援即時靜音／音效與暫停／繼續切換
 */
public final class EmbeddedDosboxHost implements GUI {

    public static final class FrameSnapshot {
        public final BufferedImage image;
        public final int bufferWidth;
        public final int bufferHeight;
        public final int screenWidth;
        public final int screenHeight;

        FrameSnapshot(BufferedImage image, int bufferWidth, int bufferHeight, int screenWidth, int screenHeight) {
            this.image = image;
            this.bufferWidth = bufferWidth;
            this.bufferHeight = bufferHeight;
            this.screenWidth = screenWidth;
            this.screenHeight = screenHeight;
        }
    }

    private static final Object SESSION_LOCK = new Object();
    private static EmbeddedDosboxHost activeSession;

    private volatile boolean running;
    private volatile boolean muted = true;
    private volatile boolean paused;
    private volatile String currentTitle = "DOS";
    private volatile int screenWidth = 640;
    private volatile int screenHeight = 400;
    private Thread emuThread;

    private Runnable onFrameReady;
    private Consumer<String> onTitleChanged;
    private Consumer<String> onExit;

    public static EmbeddedDosboxHost getActiveSession() {
        synchronized (SESSION_LOCK) {
            return activeSession;
        }
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isMuted() {
        return muted;
    }

    public String getCurrentTitle() {
        return currentTitle;
    }

    public int getScreenWidth() {
        return screenWidth > 0 ? screenWidth : 640;
    }

    public int getScreenHeight() {
        return screenHeight > 0 ? screenHeight : 400;
    }

    public void start(Path confFile,
                      boolean startMuted,
                      Runnable onFrameReady,
                      Consumer<String> onTitleChanged,
                      Consumer<String> onExit) {
        Objects.requireNonNull(confFile, "confFile");

        EmbeddedDosboxHost previous;
        synchronized (SESSION_LOCK) {
            previous = activeSession;
        }
        if (previous != null && previous != this) {
            previous.stop();
        }

        synchronized (SESSION_LOCK) {
            activeSession = this;
            this.onFrameReady = onFrameReady;
            this.onTitleChanged = onTitleChanged;
            this.onExit = onExit;
            this.muted = startMuted;
            this.paused = false;
            this.running = true;

            AudioLayer.hostMuted = startMuted;
            MainBase.hostPaused = false;
            MainBase.stopRequested = false;
            MainBase.embeddedMouse = true;
            MainBase.mouse_locked = false;
            MainBase.paused = false;
            MainBase.keyboardPaused = false;
            MainBase.events.clear();
            Main.defaultKeyboardHandler = null;
            Main.defaultMouseHandler = null;
            Main.front = 0;
            Main.back = 1;
            Main.buffer2[0] = null;
            Main.buffer2[1] = null;

            String[] args = new String[] { "-conf", confFile.toAbsolutePath().toString() };
            emuThread = new Thread(() -> runEmulator(args), "syshelper-dosbox-emu");
            emuThread.setDaemon(true);
            emuThread.start();
        }
    }

    private void runEmulator(String[] args) {
        String exitReason = "已停止";
        try {
            Main.main(this, args);
            exitReason = "DOS 程式已結束";
        } catch (Throwable t) {
            exitReason = "模擬器異常結束：" + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        } finally {
            running = false;
            paused = false;
            MainBase.hostPaused = false;
            MainBase.stopRequested = false;
            MainBase.paused = false;
            MainBase.events.clear();
            synchronized (SESSION_LOCK) {
                if (activeSession == this) {
                    activeSession = null;
                }
            }
            Consumer<String> exitCb = this.onExit;
            if (exitCb != null) {
                exitCb.accept(exitReason);
            }
        }
    }

    public void setPaused(boolean pause) {
        if (!running) {
            this.paused = false;
            return;
        }
        this.paused = pause;
        MainBase.hostPaused = pause;
        if (!pause) {
            synchronized (MainBase.pauseMutex) {
                MainBase.pauseMutex.notifyAll();
            }
        }
    }

    public void setMuted(boolean mute) {
        this.muted = mute;
        AudioLayer.hostMuted = mute;
    }

    public void stop() {
        Thread threadToJoin;
        synchronized (SESSION_LOCK) {
            if (!running && emuThread == null) {
                return;
            }
            MainBase.stopRequested = true;
            MainBase.hostPaused = false;
            this.paused = false;
            synchronized (MainBase.pauseMutex) {
                MainBase.pauseMutex.notifyAll();
            }
            MainBase.addEvent(null);
            threadToJoin = emuThread;
        }

        if (threadToJoin != null && threadToJoin != Thread.currentThread()) {
            try {
                threadToJoin.join(4000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (threadToJoin.isAlive()) {
                threadToJoin.interrupt();
                try {
                    threadToJoin.join(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        synchronized (SESSION_LOCK) {
            running = false;
            emuThread = null;
            if (activeSession == this) {
                activeSession = null;
            }
        }
    }

    public void sendKeyEvent(KeyEvent event) {
        if (!running || paused || event == null) {
            return;
        }
        Main.addKeyEvent(event);
    }

    public void sendMouseEvent(MouseEvent event) {
        if (!running || paused || event == null) {
            return;
        }
        Main.addMouseEvent(event);
    }

    public FrameSnapshot getCurrentFrame() {
        BufferedImage img = Main.buffer2[Main.front];
        if (img == null) {
            return null;
        }
        int bw = Main.buffer_width > 0 ? Main.buffer_width : img.getWidth();
        int bh = Main.buffer_height > 0 ? Main.buffer_height : img.getHeight();
        int sw = Main.screen_width > 0 ? Main.screen_width : bw;
        int sh = Main.screen_height > 0 ? Main.screen_height : bh;
        return new FrameSnapshot(img, bw, bh, sw, sh);
    }

    @Override
    public void setSize(int cx, int cy) {
        if (cx > 0 && cy > 0) {
            this.screenWidth = cx;
            this.screenHeight = cy;
        }
        Runnable cb = this.onFrameReady;
        if (cb != null) {
            cb.run();
        }
    }

    @Override
    public void dopaint() {
        Runnable cb = this.onFrameReady;
        if (cb != null) {
            cb.run();
        }
    }

    @Override
    public void showProgress(String msg, int percent) {
        // 內嵌模式不彈進度視窗
    }

    @Override
    public void setTitle(String title) {
        if (title != null && !title.trim().isEmpty()) {
            this.currentTitle = title.trim();
            Consumer<String> cb = this.onTitleChanged;
            if (cb != null) {
                cb.accept(this.currentTitle);
            }
        }
    }

    @Override
    public void showCursor(boolean on) {
        // 由 Swing 畫布自行管理游標
    }

    @Override
    public void captureMouse(boolean on) {
        // 低調內嵌模式不強制鎖定系統滑鼠
    }

    @Override
    public void fullScreenToggle() {
        // 內嵌分頁不切換全螢幕
    }
}
