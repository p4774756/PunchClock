package com.example.plugin.dosbox;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;

/**
 * 外掛這邊看得到的模擬器介面（#1649）。實作是 {@code jdos.gui.SysHelperBridge}，每次啟動都由
 * {@link EngineLoader} 用全新的類別載入器載入，所以 jDOSBox 的全域狀態不會殘留到下一次。
 */
public interface DosEngine {

    /** 模擬器回報給畫面的事件；可能在模擬器執行緒呼叫。 */
    interface Display {
        /** 有新的一格畫面。 */
        void frameReady();

        /** DOS 畫面解析度改變。 */
        void screenResized(int width, int height);

        /** 遊戲要求顯示／隱藏滑鼠游標。 */
        void cursorVisible(boolean visible);

        /** 鎖定滑鼠（Ctrl+F10）狀態改變。 */
        void mouseLocked(boolean locked);

        /** 模擬器結束；正常結束時 {@code error} 為 {@code null}。 */
        void ended(Throwable error);
    }

    /** 在新的背景執行緒開機；{@code args} 是 jDOSBox 的命令列參數。 */
    void start(String[] args, Display display);

    /** 暫停時模擬器執行緒停在等待，不吃 CPU。 */
    void setPaused(boolean paused);

    boolean isPaused();

    boolean isRunning();

    /** 要求模擬器結束並等它收尾；回傳執行緒是否已經結束。 */
    boolean stop(long timeoutMillis);

    /** 鍵盤事件（按下／放開）。 */
    void key(KeyEvent event);

    /** 滑鼠事件，座標已換算成 DOS 畫面座標。 */
    void mouse(MouseEvent event);

    /** 鎖定滑鼠時的相對移動量。 */
    void mouseRelative(MouseEvent event, int dx, int dy);

    /** 畫面取得或失去鍵盤焦點（失去時放開 Alt、解除滑鼠鎖定）。 */
    void focus(boolean focused);

    /** 目前的 DOS 畫面大小；還沒開機時回傳 {@code null}。 */
    Dimension screenSize();

    /** 把目前畫面畫到指定區域（最近鄰縮放）。回傳是否有畫面可畫。 */
    boolean paint(Graphics2D g, int x, int y, int width, int height);

    /** 已開啟音效時的即時靜音；以靜音模式開機的話沒有作用。 */
    void setMuted(boolean muted);
}
