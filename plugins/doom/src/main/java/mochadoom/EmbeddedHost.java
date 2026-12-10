/*
 * SysHelper 嵌入模式（PunchClock #1644）。本檔隨 Mocha Doom 以 GNU GPLv3 授權。
 *
 * 讓引擎畫在外掛的 Swing 面板裡，而不是自己開視窗：
 *  - 不建立 DoomFrame／全域 AWT 監聽，畫面交給 {@link #run} 的 frames 回呼；
 *  - System.exit 一律改呼叫 {@link #exit}，嵌入時丟 {@link Exit} 結束迴圈，不會關掉整個 App；
 *  - 設定檔、存檔、tranmap.dat 都寫在外掛資料夾；
 *  - 暫停時引擎迴圈停在 {@link #onFrame}，不吃 CPU；要求停止時下一個畫面就結束。
 *
 * 外掛每次開始遊戲都用新的 ClassLoader 載入引擎，所以這裡的靜態狀態每局都是乾淨的。
 */
package mochadoom;

import doom.event_t;
import g.Signals;
import java.awt.Image;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.function.Consumer;

public final class EmbeddedHost {

    /** 嵌入模式下取代 System.exit：沿呼叫堆疊往外丟，外掛接住後清理。 */
    public static final class Exit extends Error {
        private static final long serialVersionUID = 1L;
        public final int code;

        Exit(int code) {
            super("engine exit " + code, null, false, false);
            this.code = code;
        }
    }

    private static volatile boolean embedded;
    private static volatile String dir = "";
    private static volatile Consumer<Image> frames;
    private static volatile boolean stopRequested;
    private static volatile boolean paused;
    private static final Object GATE = new Object();
    private static volatile Engine engine;

    private EmbeddedHost() {
    }

    public static boolean active() {
        return embedded;
    }

    /**
     * 在目前執行緒跑引擎直到結束（使用者選「離開」、{@link #requestStop()} 或引擎錯誤）。
     * 正常結束回傳 exit code；引擎丟出的其他例外照樣往外丟。
     */
    public static int run(String[] argv, File dataDir, Consumer<Image> frameSink) throws Exception {
        embedded = true;
        dir = dataDir == null ? "" : dataDir.getAbsolutePath() + File.separator;
        frames = frameSink;
        stopRequested = false;
        paused = false;
        try {
            Engine local = Engine.embedded(argv);
            engine = local;
            local.doom().setupLoop();
            return 0;
        } catch (Exit e) {
            return e.code;
        } finally {
            shutdown();
        }
    }

    private static void shutdown() {
        Engine local = engine;
        engine = null;
        if (local == null) {
            return;
        }
        try {
            local.doom().soundDriver.ShutdownSound();
        } catch (Throwable ignored) {
            // 靜音模式根本沒有音效驅動
        }
        try {
            local.doom().music.ShutdownMusic();
        } catch (Throwable ignored) {
            // 同上
        }
        try {
            local.doom().wadLoader.CloseAllHandles();
        } catch (Throwable ignored) {
            // 檔案已關
        }
    }

    /** 取代 System.exit。 */
    public static void exit(int code) {
        if (embedded) {
            throw new Exit(code);
        }
        System.exit(code);
    }

    /** 嵌入時回傳外掛資料夾（含結尾分隔符），否則空字串（目前目錄）。 */
    public static String dirPrefix() {
        return embedded ? dir : "";
    }

    public static String file(String name) {
        return dirPrefix() + name;
    }

    /** 每個畫面結束時由引擎呼叫：先處理停止／暫停，再把畫面交出去。 */
    static void onFrame(Image image) {
        checkpoint();
        Consumer<Image> sink = frames;
        if (sink != null && image != null) {
            sink.accept(image);
        }
    }

    private static void checkpoint() {
        if (stopRequested) {
            throw new Exit(0);
        }
        if (paused) {
            synchronized (GATE) {
                while (paused && !stopRequested) {
                    try {
                        GATE.wait(250);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new Exit(0);
                    }
                }
            }
            if (stopRequested) {
                throw new Exit(0);
            }
        }
    }

    public static void setPaused(boolean value) {
        synchronized (GATE) {
            paused = value;
            GATE.notifyAll();
        }
    }

    public static void requestStop() {
        synchronized (GATE) {
            stopRequested = true;
            GATE.notifyAll();
        }
    }

    /** 鍵盤事件（任何執行緒）。引擎還沒起來就忽略。 */
    public static void key(KeyEvent e, boolean down) {
        Engine local = engine;
        if (local == null || e == null) {
            return;
        }
        Signals.ScanCode sc = Signals.getScanCode(e);
        if (sc == null) {
            return;
        }
        event_t ev = down ? sc.doomEventDown : sc.doomEventUp;
        if (ev != null && ev != event_t.EMPTY_EVENT) {
            local.doom().PostEvent(ev);
        }
    }
}
