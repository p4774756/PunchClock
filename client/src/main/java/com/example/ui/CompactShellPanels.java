package com.example.ui;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.ScrollPaneConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Rectangle;

/** 380px 小方塊分頁：緊湊邊距、寬度跟著視埠、僅垂直捲動。 */
public final class CompactShellPanels {

    private CompactShellPanels() {
    }

    public static JScrollPane wrap(JComponent body) {
        return wrap(body, false);
    }

    /** @param candyBars 主分頁用粉紫糖果捲軸（與 {@link NightTheme#page} 相同標記）。 */
    public static JScrollPane wrap(JComponent body, boolean candyBars) {
        tighten(body);
        if (candyBars) {
            NightTheme.apply(body);
        }
        JScrollPane scroll = new JScrollPane(new TrackingView(body));
        scroll.setBorder(new EmptyBorder(0, 0, 0, 0));
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        if (candyBars) {
            scroll.putClientProperty(CandyScrollBar.MARK, Boolean.TRUE);
            CandyScrollBar.install(scroll);
            scroll.setOpaque(true);
            scroll.setBackground(NightTheme.PANEL);
            scroll.getViewport().setOpaque(true);
            scroll.getViewport().setBackground(NightTheme.PANEL);
        } else {
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
        }
        UiScrollSpeed.tune(scroll);
        ShellWheelForwarder.install(scroll, body);
        return scroll;
    }

    /**
     * 重建內容後還原垂直捲動位置（#1658 起設定頁的外掛清單、外掛熱載入後重排分頁都用）。
     * 新版面要等 EDT 排完才有正確高度，所以分幾輪在 {@code invokeLater} 裡還原；
     * 只用 {@code setViewPosition}，不呼叫 {@code scrollRectToVisible}，不會被拉回頂端。
     */
    public static void restoreVerticalScroll(JScrollPane scroll, int x, int y) {
        restoreVerticalScroll(scroll, x, y, 3);
    }

    private static void restoreVerticalScroll(JScrollPane scroll, int x, int y, int passes) {
        if (scroll == null || y <= 0) {
            return;
        }
        javax.swing.SwingUtilities.invokeLater(() -> {
            javax.swing.JViewport viewport = scroll.getViewport();
            java.awt.Component view = viewport.getView();
            if (view != null) {
                int max = Math.max(0, view.getPreferredSize().height - viewport.getExtentSize().height);
                int target = Math.min(y, max);
                if (viewport.getViewPosition().y != target) {
                    viewport.setViewPosition(new java.awt.Point(x, target));
                }
            }
            if (passes > 1) {
                restoreVerticalScroll(scroll, x, y, passes - 1);
            }
        });
    }

    /** 內容應隨視窗高度拉長的分頁（例如系統日誌）。 */
    public static JScrollPane wrapFill(JComponent body, boolean candyBars) {
        tighten(body);
        if (candyBars) {
            NightTheme.apply(body);
        }
        JScrollPane scroll = new JScrollPane(new FillTrackingView(body));
        scroll.setBorder(new EmptyBorder(0, 0, 0, 0));
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        if (candyBars) {
            scroll.putClientProperty(CandyScrollBar.MARK, Boolean.TRUE);
            CandyScrollBar.install(scroll);
            scroll.setOpaque(true);
            scroll.setBackground(NightTheme.PANEL);
            scroll.getViewport().setOpaque(true);
            scroll.getViewport().setBackground(NightTheme.PANEL);
        } else {
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
        }
        UiScrollSpeed.tune(scroll);
        ShellWheelForwarder.install(scroll, body);
        return scroll;
    }

    /**
     * 長說明改在約 300px 內換行，避免把分頁撐出小方塊視窗。
     */
    /** 把標籤文字裡的 HTML 拿掉（狀態列等純文字地方用，避免顯示出 {@code <html>}）。 */
    public static String plainText(String text) {
        if (text == null) {
            return "";
        }
        if (!text.contains("<")) {
            return text.trim();
        }
        return text.replaceAll("(?i)<br\\s*/?>", " ")
                .replaceAll("<[^>]+>", "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&nbsp;", " ").replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .trim();
    }

    public static final class WrappingLabel extends JLabel {

        private static final int WRAP = 300;
        private int wrapWidth = WRAP;

        private boolean trackWidth;
        private static final String RELAYOUT_PENDING = "wrapping.relayout.pending";

        // 預估高度的快取：同一段文字、寬度、字型、邊距只量一次（量 HTML 折行很貴，版面每輪都會問好幾次）
        private String sizeText;
        private Font sizeFont;
        private int sizeWrap = -1;
        private int sizePad = -1;
        private Dimension sizeCache;

        /** 測試用計數：實際量了幾次折行、排了幾次父容器重排。 */
        static final java.util.concurrent.atomic.AtomicInteger measures = new java.util.concurrent.atomic.AtomicInteger();
        static final java.util.concurrent.atomic.AtomicInteger relayoutsScheduled =
                new java.util.concurrent.atomic.AtomicInteger();

        public WrappingLabel(String text) {
            super(text);
        }

        /**
         * 依實際分到的寬度折行（#1368）：版面給的寬度比 300px 窄時，不會把右半邊切掉。
         * 寬度改變時重新排版一次，高度跟著變。
         */
        public WrappingLabel trackWidth() {
            trackWidth = true;
            return this;
        }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            super.setBounds(x, y, width, height);
            java.awt.Insets in = getInsets();
            int textWidth = width - in.left - in.right;
            if (trackWidth && textWidth > 20 && textWidth != wrapWidth) {
                int before = getPreferredSize().height;
                setWrapWidth(textWidth);
                if (getPreferredSize().height != before) {
                    scheduleRelayout();
                }
            }
        }

        /**
         * 折行高度變了才需要請父容器重排（#1394）。拖曳縮放時一輪會有很多個標籤同時改寬度，
         * 全部合併成同一個事件裡只排一次，也不再額外整塊重畫，避免重排與重畫連環造成閃爍。
         */
        private void scheduleRelayout() {
            java.awt.Container parent = getParent();
            if (parent == null) {
                return;
            }
            // 同一個父容器只排一次：多個標籤同一輪都改了高度，合併成一個重排。
            if (parent instanceof JComponent) {
                JComponent holder = (JComponent) parent;
                if (Boolean.TRUE.equals(holder.getClientProperty(RELAYOUT_PENDING))) {
                    return;
                }
                holder.putClientProperty(RELAYOUT_PENDING, Boolean.TRUE);
            }
            relayoutsScheduled.incrementAndGet();
            javax.swing.SwingUtilities.invokeLater(() -> {
                if (parent instanceof JComponent) {
                    ((JComponent) parent).putClientProperty(RELAYOUT_PENDING, null);
                }
                java.awt.Container p = getParent();
                if (p != null) {
                    p.revalidate();
                }
            });
        }

        /** 同一列被均分時，用這個寬度折行，避免沿用 300px 把高度算成一行。 */
        public void setWrapWidth(int width) {
            int next = width > 20 ? width : WRAP;
            if (next == wrapWidth) {
                return;
            }
            wrapWidth = next;
            View view = (View) getClientProperty(BasicHTML.propertyKey);
            if (view != null) {
                view.setSize(wrapWidth, Integer.MAX_VALUE);
            }
            revalidate();
        }

        @Override
        public void setText(String text) {
            if (text == null || text.startsWith("<html>")) {
                super.setText(text);
                return;
            }
            super.setText("<html>" + keepUrlsTogether(escape(text)) + "</html>");
        }

        private static final java.util.regex.Pattern URL_TOKEN =
                java.util.regex.Pattern.compile("https?://[A-Za-z0-9._:/\\-\\[\\]\u4e00-\u9fff]+");

        /** 網址不要在 http: 和 // 中間斷行（#1368）。 */
        static String keepUrlsTogether(String html) {
            return URL_TOKEN.matcher(html).replaceAll("<span style=\"white-space:nowrap\">$0</span>");
        }

        @Override
        public Dimension getPreferredSize() {
            java.awt.Insets in = getInsets();
            int padW = in.left + in.right;
            if (isPreferredSizeSet()) {
                return measurePreferred(in, padW);
            }
            String text = getText();
            Font font = getFont();
            if (sizeCache != null && sizeWrap == wrapWidth && sizePad == padW + in.top * 1000 + in.bottom * 100000
                    && java.util.Objects.equals(sizeText, text) && java.util.Objects.equals(sizeFont, font)) {
                return new Dimension(sizeCache);
            }
            Dimension result = measurePreferred(in, padW);
            sizeText = text;
            sizeFont = font;
            sizeWrap = wrapWidth;
            sizePad = padW + in.top * 1000 + in.bottom * 100000;
            sizeCache = new Dimension(result);
            return result;
        }

        private Dimension measurePreferred(java.awt.Insets in, int padW) {
            measures.incrementAndGet();
            Dimension single = super.getPreferredSize();
            if (single.width - padW <= wrapWidth) {
                return single;
            }
            View view = (View) getClientProperty(BasicHTML.propertyKey);
            if (view == null) {
                return new Dimension(wrapWidth + padW, single.height);
            }
            view.setSize(wrapWidth, Integer.MAX_VALUE);
            int w = (int) Math.ceil(view.getPreferredSpan(View.X_AXIS));
            int h = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS)) + in.top + in.bottom;
            return new Dimension(Math.min(wrapWidth, Math.max(1, w)) + padW, Math.max(single.height, h));
        }

        @Override
        public Dimension getMinimumSize() {
            Dimension pref = getPreferredSize();
            return new Dimension(Math.min(40, pref.width), pref.height);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        private static String escape(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }

    /** 視埠多寬，內容就排多寬，水平方向不再另長出一截。 */
    private static final class TrackingView extends JPanel implements Scrollable {

        TrackingView(JComponent body) {
            super(new BorderLayout());
            setOpaque(false);
            add(body, BorderLayout.NORTH);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return UiScrollSpeed.unitIncrement(orientation);
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(UiScrollSpeed.VERTICAL_UNIT, visibleRect.height - UiScrollSpeed.VERTICAL_UNIT);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private static final class FillTrackingView extends JPanel implements Scrollable {

        FillTrackingView(JComponent body) {
            super(new BorderLayout());
            setOpaque(false);
            add(body, BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return UiScrollSpeed.unitIncrement(orientation);
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(UiScrollSpeed.VERTICAL_UNIT, visibleRect.height - UiScrollSpeed.VERTICAL_UNIT);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return true;
        }
    }

    private static void tighten(JComponent root) {
        if (root == null) {
            return;
        }
        if (root.getBorder() instanceof EmptyBorder) {
            Insets in = ((EmptyBorder) root.getBorder()).getBorderInsets();
            int top = Math.min(in.top, 4);
            int left = Math.min(in.left, 4);
            int bottom = Math.min(in.bottom, 6);
            int right = Math.min(in.right, 4);
            if (top != in.top || left != in.left || bottom != in.bottom || right != in.right) {
                root.setBorder(new EmptyBorder(top, left, bottom, right));
            }
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                if (child instanceof JComponent) {
                    tighten((JComponent) child);
                }
            }
        }
    }
}
