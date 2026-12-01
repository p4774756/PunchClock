package com.example.pet;

import javax.swing.JPanel;
import javax.swing.JWindow;
import java.awt.BorderLayout;
import java.awt.Window;

/**
 * macOS 上 per-pixel 透明養成小卡：局部 dirty region 一律擴大成整塊。
 * 只擴大部分面板不夠，視窗 expose／content pane 的重繪也要整窗更新。
 */
final class PetMenuRepaint {

    private PetMenuRepaint() {
    }

    /**
     * 元件已有尺寸時，把即將重繪的矩形改成整塊；尚未 layout 時維持原值。
     *
     * @return {@code {x, y, width, height}}
     */
    static int[] fullBounds(int componentW, int componentH, int x, int y, int width, int height) {
        if (componentW > 0 && componentH > 0) {
            return new int[]{0, 0, componentW, componentH};
        }
        return new int[]{x, y, width, height};
    }

    static JWindow newMenuWindow(Window owner) {
        JWindow window = new JWindow(owner) {
            @Override
            public void repaint(long tm, int x, int y, int width, int height) {
                int[] box = fullBounds(getWidth(), getHeight(), x, y, width, height);
                super.repaint(tm, box[0], box[1], box[2], box[3]);
            }
        };
        window.setContentPane(new Layer());
        return window;
    }

    static final class Layer extends JPanel {
        Layer() {
            super(new BorderLayout());
            setOpaque(false);
        }

        @Override
        public boolean isPaintingOrigin() {
            return true;
        }

        @Override
        public void repaint(long tm, int x, int y, int width, int height) {
            int[] box = fullBounds(getWidth(), getHeight(), x, y, width, height);
            super.repaint(tm, box[0], box[1], box[2], box[3]);
        }

        @Override
        public void paintImmediately(int x, int y, int w, int h) {
            int[] box = fullBounds(getWidth(), getHeight(), x, y, w, h);
            super.paintImmediately(box[0], box[1], box[2], box[3]);
        }
    }
}
