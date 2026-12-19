package com.example.ui.hud;

import com.example.plugin.PluginCategory;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.UiFonts;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import javax.swing.Box;
import javax.swing.BoxLayout;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * #1281 底部「工具」頁籤的內容：已啟用的外掛以卡片呈現，點一下直接切進該外掛畫面。
 * 外掛變多也不會撐寬底部導覽列。
 * #1434 卡片用固定尺寸靠左排列、自動換行；只有視窗窄到放不下一張時才縮寬，高度與字級不變。
 */
final class ToolsLauncherPanel extends JPanel {

    /** #1434 固定卡片寬高；視窗變寬時多排幾張，不把卡片拉大或縮小。 */
    static final int CARD_W = 260;
    static final int CARD_H = 64;
    static final int CARD_GAP = 8;
    /** #1728 分區標題高度與上一區之間的額外間距。 */
    static final int HEADER_H = 20;
    static final int SECTION_GAP = 6;
    static final String HINT = "點一下開啟；右上角小圖釘可釘選到底部列";
    /** #1785 卡片右上角小釘選鈕的大小、離卡片邊緣的距離與提示文字。 */
    static final int PIN_SIZE = 18;
    static final int PIN_MARGIN = 5;
    static final String PIN_TIP = "釘選到底部列";
    static final String UNPIN_TIP = "取消釘選";

    private final CardGrid grid = new CardGrid();
    private final JLabel empty = new JLabel("目前沒有啟用的外掛（可在下方清單啟用或下載安裝）");
    /** 外掛管理清單（原本「設定 → 外掛」那一頁）：放在卡片下方，同一頁管理與開啟外掛。 */
    private javax.swing.JComponent management;
    private final JPanel body = new JPanel();
    private final JLabel inactiveHeader = new JLabel("未啟用或未安裝的外掛");
    private com.example.ui.PluginSettingsPanel managementPanel;
    private PluginCategory categoryFilter;
    private List<AnimeShell.ExtraNavItem> lastItems = List.of();
    private Consumer<AnimeShell.ExtraNavItem> lastOpen = item -> { };
    /** #1676 卡片右上角的未讀小圓點（例如好友傳檔未讀）：外掛 id → 未讀數。 */
    private final java.util.Map<String, Integer> unread = new java.util.HashMap<>();
    /** #1785 已釘選到底部列的外掛 id（卡片右上角小釘選鈕呈按下狀態）與切換回呼。 */
    private final java.util.Set<String> pinned = new java.util.HashSet<>();
    private java.util.function.BiConsumer<String, Boolean> onPinToggled = (id, on) -> { };

    ToolsLauncherPanel() {
        super(new BorderLayout(0, 8));
        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(new EmptyBorder(10, 10, 10, 10));
        JLabel title = new JLabel("工具");
        title.setFont(UiFonts.chineseBold(14));
        title.setForeground(com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_YELLOW, CandyTheme.INK));
        JLabel hint = new JLabel(HINT);
        hintRef = hint;
        hint.setFont(UiFonts.chinesePlain(11));
        hint.setForeground(CandyTheme.MUTED);
        JPanel head = new JPanel(new BorderLayout(0, 1));
        head.setOpaque(false);
        head.add(hint, BorderLayout.SOUTH);
        JPanel titleRow = new JPanel(new BorderLayout());
        titleRowRef = titleRow;
        titleRow.setOpaque(false);
        titleRow.add(title, BorderLayout.WEST);
        head.add(titleRow, BorderLayout.NORTH);
        add(head, BorderLayout.NORTH);
        grid.setOpaque(false);
        empty.setFont(UiFonts.chinesePlain(12));
        empty.setForeground(CandyTheme.MUTED);
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        grid.setAlignmentX(LEFT_ALIGNMENT);
        body.add(grid);
        inactiveHeader.setFont(UiFonts.chineseBold(12));
        inactiveHeader.setForeground(com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_CYAN, CandyTheme.MUTED));
        inactiveHeader.setBorder(new EmptyBorder(12, 2, 4, 0));
        inactiveHeader.setAlignmentX(LEFT_ALIGNMENT);
        inactiveHeader.setName("toolsInactiveHeader");
        inactiveHeader.setVisible(false);
        body.add(inactiveHeader);
        add(body, BorderLayout.CENTER);
    }

    /**
     * 把外掛管理清單接到卡片下方，並把它的「檢查更新」、狀態文字與分類篩選列搬到「工具」標題下方。
     * 已安裝且啟用的外掛以卡片呈現，清單裡只留下未啟用或未安裝的外掛。
     */
    void setManagement(com.example.ui.PluginSettingsPanel panel) {
        if (panel == null || managementPanel == panel) {
            return;
        }
        managementPanel = panel;
        panel.setUnifiedToolsMode(true);
        javax.swing.JComponent controls = panel.controlsForToolsHeader();
        JPanel head = (JPanel) ((BorderLayout) getLayout()).getLayoutComponent(BorderLayout.NORTH);
        head.removeAll();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        titleRowRef.setAlignmentX(LEFT_ALIGNMENT);
        head.add(titleRowRef);
        controls.setAlignmentX(LEFT_ALIGNMENT);
        head.add(Box.createVerticalStrut(6));
        head.add(controls);
        management = panel;
        panel.setAlignmentX(LEFT_ALIGNMENT);
        body.add(panel);
        panel.setUnifiedChangeListener(this::refreshSections);
        refreshSections();
        revalidate();
        repaint();
    }

    void showCardMenu(String id, java.awt.Component anchor) {
        if (managementPanel != null) {
            managementPanel.showMoreMenuFor(id, anchor);
        }
    }

    void updateCard(String id) {
        if (managementPanel != null) {
            managementPanel.triggerUpdateFor(id);
        }
    }

    void refreshCardActions() {
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof Card) {
                ((Card) c).refreshActions();
            }
        }
    }

    private JPanel titleRowRef;
    private JLabel hintRef;

    /** #1785 同步哪些外掛已釘選到底部列（不觸發回呼）；就地更新卡片上的小釘選鈕。 */
    void setPinnedIds(java.util.Collection<String> ids) {
        pinned.clear();
        if (ids != null) {
            pinned.addAll(ids);
        }
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof Card) {
                ((Card) c).pin.refresh();
            }
        }
    }

    /** #1785 按下卡片上的小釘選鈕時呼叫（外掛 id、是否釘選到底部列）。 */
    void setOnPinToggled(java.util.function.BiConsumer<String, Boolean> handler) {
        this.onPinToggled = handler == null ? (id, on) -> { } : handler;
    }

    /** 測試用：卡片上的小釘選鈕。 */
    PinToggle pinToggleForTests(String pluginId) {
        JComponent card = cardForPluginIdForTests(pluginId);
        return card == null ? null : ((Card) card).pin;
    }


    void setUnreadFor(String pluginId, int count) {
        if (count > 0) {
            unread.put(pluginId, count);
        } else {
            unread.remove(pluginId);
        }
        grid.repaint();
    }

    int unreadForTests(String pluginId) {
        return unread.getOrDefault(pluginId, 0);
    }

    void setItems(List<AnimeShell.ExtraNavItem> items, Consumer<AnimeShell.ExtraNavItem> open) {
        lastItems = items == null ? List.of() : List.copyOf(items);
        lastOpen = open == null ? item -> { } : open;
        rebuildCards();
    }

    /** 整合模式下分類篩選改變、或清單狀態改變時，重新整理卡片與下方區塊標題。 */
    private void refreshSections() {
        if (managementPanel != null) {
            categoryFilter = managementPanel.categoryFilter();
        }
        rebuildCards();
        refreshCardActions();
        if (managementPanel != null) {
            inactiveHeader.setVisible(managementPanel.hasInactiveRowsForTools());
        }
    }

    private void rebuildCards() {
        List<AnimeShell.ExtraNavItem> items = new ArrayList<>();
        for (AnimeShell.ExtraNavItem item : lastItems) {
            if (categoryFilter == null || item.category() == categoryFilter) {
                items.add(item);
            }
        }
        Consumer<AnimeShell.ExtraNavItem> open = lastOpen;
        grid.removeAll();
        if (items.isEmpty()) {
            grid.add(empty);
        }
        // #1728 依分類分區（工具／社群／遊戲）；沒有外掛的分類不佔版面，分區內維持原本的順序
        for (PluginCategory category : PluginCategory.values()) {
            boolean header = false;
            for (AnimeShell.ExtraNavItem item : items) {
                if (item.category() != category) {
                    continue;
                }
                if (!header) {
                    grid.add(new SectionHeader(category));
                    header = true;
                }
                grid.add(new Card(item, open, id -> unread.getOrDefault(id, 0), this));
            }
        }
        grid.revalidate();
        grid.repaint();
    }

    /** 視窗窄於一張卡片時才縮寬；否則永遠用固定 {@link #CARD_W}。 */
    static int cardWidthFor(int gridWidth) {
        if (gridWidth <= 0) {
            return CARD_W;
        }
        return Math.min(CARD_W, gridWidth);
    }

    /** 依格子寬度計算一行可放幾張固定寬卡片。 */
    static int columnsFor(int gridWidth) {
        int cardW = cardWidthFor(gridWidth);
        return Math.max(1, (Math.max(gridWidth, 0) + CARD_GAP) / (cardW + CARD_GAP));
    }

    /**
     * 說明最多兩行：第一行盡量在空白或標點處換行，第二行放不下就加省略號。
     */
    static List<String> fitTwoLines(String text, FontMetrics metrics, int width) {
        List<String> lines = new ArrayList<>(2);
        if (text == null || text.isEmpty() || width <= 0 || metrics == null) {
            return lines;
        }
        if (metrics.stringWidth(text) <= width) {
            lines.add(text);
            return lines;
        }
        int cut = 0;
        for (int i = 1; i <= text.length(); i++) {
            if (metrics.stringWidth(text.substring(0, i)) <= width) {
                cut = i;
            } else {
                break;
            }
        }
        if (cut <= 0) {
            lines.add(CandyTheme.fit(text, metrics, width));
            return lines;
        }
        int pretty = lastBreak(text, cut);
        if (pretty > 0) {
            cut = pretty;
        }
        String line1 = rtrim(text.substring(0, cut));
        String rest = ltrim(text.substring(cut));
        if (line1.isEmpty() && !rest.isEmpty()) {
            return fitTwoLines(rest, metrics, width);
        }
        lines.add(line1);
        if (!rest.isEmpty()) {
            lines.add(CandyTheme.fit(rest, metrics, width));
        }
        return lines;
    }

    private static int lastBreak(String text, int end) {
        int min = Math.max(1, end / 2);
        for (int i = end; i >= min; i--) {
            char c = text.charAt(i - 1);
            if (c == ' ' || c == '\t' || c == '、' || c == '，' || c == ',' || c == '。' || c == '；'
                    || c == '：' || c == ':' || c == '/' || c == '／') {
                return i;
            }
        }
        return end;
    }

    private static String rtrim(String s) {
        int end = s.length();
        while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(0, end);
    }

    private static String ltrim(String s) {
        int start = 0;
        while (start < s.length() && Character.isWhitespace(s.charAt(start))) {
            start++;
        }
        return s.substring(start);
    }

    /** 依寬度自動換行的卡片格；高度跟著列數走，窄視窗也不會裁掉最後一排。 */
    private static final class CardGrid extends JPanel {
        private int lastWidth = -1;

        CardGrid() {
            super(null);
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    if (getWidth() != lastWidth) {
                        revalidate();
                    }
                }
            });
        }

        /**
         * 由上而下排：卡片靠左排滿一列再換行；分區標題獨佔一列（#1728）。
         * {@code apply} 為 true 時真的擺放元件，否則只量總高度。
         */
        private int flow(int width, boolean apply) {
            int cardW = cardWidthFor(width);
            int cols = columnsFor(width);
            int y = 0;
            int col = 0;
            boolean any = false;
            for (java.awt.Component c : getComponents()) {
                if (c instanceof SectionHeader) {
                    if (col > 0) {
                        y += CARD_H + CARD_GAP;
                        col = 0;
                    }
                    if (any) {
                        y += SECTION_GAP;
                    }
                    if (apply) {
                        c.setBounds(0, y, Math.max(0, width), HEADER_H);
                    }
                    y += HEADER_H + CARD_GAP;
                    any = true;
                } else if (c instanceof Card) {
                    if (apply) {
                        c.setBounds(col * (cardW + CARD_GAP), y, cardW, CARD_H);
                    }
                    col++;
                    any = true;
                    if (col == cols) {
                        col = 0;
                        y += CARD_H + CARD_GAP;
                    }
                } else if (apply) {
                    c.setBounds(0, 0, Math.max(0, width), 24);
                }
            }
            if (col > 0) {
                y += CARD_H + CARD_GAP;
            }
            if (!any) {
                return CARD_H;
            }
            return Math.max(CARD_H, y - CARD_GAP);
        }

        @Override
        public Dimension getPreferredSize() {
            int width = getWidth() > 0 ? getWidth()
                    : (getParent() != null && getParent().getWidth() > 0 ? getParent().getWidth() : 420);
            return new Dimension(cardWidthFor(width), flow(width, false));
        }

        @Override
        public void doLayout() {
            int width = Math.max(0, getWidth());
            flow(width, true);
            lastWidth = width;
        }
    }

    /** #1728 分區標題：粗體分類名稱＋右側一條凹線，Win95 風格。 */
    private static final class SectionHeader extends JComponent {
        private final PluginCategory category;

        SectionHeader(PluginCategory category) {
            this.category = category;
            setName("toolsSection-" + category.key());
            setFocusable(false);
            setPreferredSize(new Dimension(CARD_W, HEADER_H));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(UiFonts.chineseBold(12));
                FontMetrics fm = g.getFontMetrics();
                String text = category.label();
                int baseline = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
                g.setColor(com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_CYAN, CandyTheme.INK));
                g.drawString(text, 2, baseline);
                int lineX = 2 + fm.stringWidth(text) + 8;
                int lineY = getHeight() / 2;
                if (lineX < getWidth() - 2) {
                    g.setColor(CandyTheme.MUTED);
                    g.drawLine(lineX, lineY, getWidth() - 2, lineY);
                    g.setColor(com.example.ui.UiTheme.pick(CandyTheme.EDGE, Color.WHITE));
                    g.drawLine(lineX, lineY + 1, getWidth() - 2, lineY + 1);
                }
            } finally {
                g.dispose();
            }
        }
    }

    /** 測試用：目前依序顯示的分區標題。 */
    java.util.List<String> sectionTitlesForTests() {
        java.util.List<String> titles = new ArrayList<>();
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof SectionHeader) {
                titles.add(((SectionHeader) c).category.label());
            }
        }
        return titles;
    }

    /** 測試用：依序列出（標題或卡片 id）。 */
    java.util.List<String> orderForTests() {
        java.util.List<String> out = new ArrayList<>();
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof SectionHeader) {
                out.add("#" + ((SectionHeader) c).category.label());
            } else if (c instanceof Card) {
                out.add(((Card) c).item.id());
            }
        }
        return out;
    }

    int cardCountForTests() {
        int n = 0;
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof Card) {
                n++;
            }
        }
        return n;
    }

    /** 測試用：依外掛 id 取卡片（#1728 起卡片依分類分區，順序不再等於清單順序）。 */
    JComponent cardForPluginIdForTests(String pluginId) {
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof Card && ((Card) c).item.id().equals(pluginId)) {
                return (Card) c;
            }
        }
        return null;
    }

    JComponent cardForTests(int index) {
        int n = 0;
        for (java.awt.Component c : grid.getComponents()) {
            if (c instanceof Card) {
                if (n++ == index) {
                    return (Card) c;
                }
            }
        }
        return null;
    }

    private static final class Card extends JComponent {
        private final AnimeShell.ExtraNavItem item;
        private final String icon;
        private final java.util.function.ToIntFunction<String> unreadOf;
        private final PinToggle pin;
        private final CandyButton more;
        private final CandyButton update;
        private final ToolsLauncherPanel owner;
        private boolean hover;

        Card(AnimeShell.ExtraNavItem item, Consumer<AnimeShell.ExtraNavItem> open,
             java.util.function.ToIntFunction<String> unreadOf, ToolsLauncherPanel owner) {
            this.item = item;
            this.unreadOf = unreadOf;
            this.owner = owner;
            this.pin = new PinToggle(item, owner);
            add(pin);
            more = new CandyButton("更多", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
            more.setFont(UiFonts.chinesePlain(11));
            more.setFocusable(false);
            more.setName("toolsMore-" + item.id());
            more.setToolTipText("停用、移除或查看這個外掛");
            more.addActionListener(e -> owner.showCardMenu(item.id(), more));
            add(more);
            update = new CandyButton("更新", CandyButton.Variant.PRIMARY, CandyButton.Size.COMPACT);
            update.setFont(UiFonts.chinesePlain(11));
            update.setFocusable(false);
            update.setName("toolsUpdate-" + item.id());
            update.setToolTipText("下載這個外掛的新版，重新啟動後套用");
            update.addActionListener(e -> owner.updateCard(item.id()));
            add(update);
            refreshActions();
            this.icon = TabNavIcon.iconForPlugin(item.id(), item.iconId());
            setPreferredSize(new Dimension(CARD_W, CARD_H));
            setFocusable(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            String tip = item.tooltip().isEmpty() ? item.label() : item.label() + "：" + item.tooltip();
            setToolTipText(tip);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }

                // 不靠 mouseClicked：第一次進工具頁時焦點轉移或指標微移，AWT 會吃掉 clicked，
                // 看起來要點兩下。改在左鍵放開且仍在卡片內時開啟。
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1 && open != null
                            && e.getX() >= 0 && e.getY() >= 0
                            && e.getX() < getWidth() && e.getY() < getHeight()) {
                        open.accept(item);
                    }
                }
            });
        }

        void refreshActions() {
            boolean managed = owner.managementPanel != null && owner.managementPanel.hasMoreMenuFor(item.id());
            more.setVisible(managed);
            update.setVisible(managed && owner.managementPanel.hasUpdateFor(item.id()));
            revalidate();
            repaint();
        }

        @Override
        public void doLayout() {
            pin.setBounds(getWidth() - PIN_SIZE - PIN_MARGIN, PIN_MARGIN, PIN_SIZE, PIN_SIZE);
            Dimension ms = more.getPreferredSize();
            int mw = Math.max(40, ms.width);
            int mh = Math.min(22, Math.max(18, ms.height));
            int my = getHeight() - mh - 5;
            more.setBounds(getWidth() - mw - 6, my, mw, mh);
            Dimension us = update.getPreferredSize();
            int uw = Math.max(40, us.width);
            update.setBounds(getWidth() - mw - 6 - uw - 4, my, uw, mh);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                ClassicBevel.fillRaised(g, 0, 0, getWidth(), getHeight(), hover ? com.example.ui.UiTheme.pick(new Color(0x1A, 0x22, 0x30), new Color(212, 212, 212)) : com.example.ui.UiTheme.pick(ClassicBevel.FACE, CandyTheme.PANEL));
                int size = TabNavIcon.ICON_SIZE * 2;
                int iy = (getHeight() - size) / 2;
                TabNavIcon.draw(g, icon, 8, iy, size, hover);
                int count = unreadOf.applyAsInt(item.id());
                int tx = 8 + size + 8;
                // 右上角留給小釘選鈕（與未讀紅點），文字不會壓到
                int tw = Math.max(0, getWidth() - tx - PIN_SIZE - PIN_MARGIN - 4 - (count > 0 ? 14 : 0));
                if (more.isVisible()) {
                    // 右下角留給「更多」（與「更新」）
                    int reserved = Math.max(more.getWidth(), more.getPreferredSize().width);
                    if (update.isVisible()) {
                        reserved += Math.max(update.getWidth(), update.getPreferredSize().width) + 4;
                    }
                    tw = Math.max(0, getWidth() - tx - reserved - 18);
                }
                String sub = item.tooltip();
                g.setFont(UiFonts.chineseBold(12));
                FontMetrics nm = g.getFontMetrics();
                g.setFont(UiFonts.chinesePlain(11));
                FontMetrics sm = g.getFontMetrics();
                List<String> subLines = sub.isEmpty() ? List.of() : fitTwoLines(sub, sm, tw);
                int block = nm.getHeight() + subLines.size() * sm.getHeight();
                int top = Math.max(0, (getHeight() - block) / 2);
                g.setFont(UiFonts.chineseBold(12));
                g.setColor(CandyTheme.INK);
                g.drawString(CandyTheme.fit(item.label(), nm, tw), tx, top + nm.getAscent());
                if (!subLines.isEmpty()) {
                    g.setFont(UiFonts.chinesePlain(11));
                    g.setColor(CandyTheme.MUTED);
                    int y = top + nm.getHeight();
                    for (String line : subLines) {
                        g.drawString(line, tx, y + sm.getAscent());
                        y += sm.getHeight();
                    }
                }
                if (count > 0) {
                    paintUnreadBadge(g, count);
                }
            } finally {
                g.dispose();
            }
        }

        /** 右上角安靜的紅點（>1 時帶數字），跟底部列徽章同款；不彈窗、不出聲。 */
        private void paintUnreadBadge(Graphics2D g, int count) {
            int badge = 10;
            // 紅點放在小釘選鈕左邊
            int x = getWidth() - PIN_SIZE - PIN_MARGIN - 4 - badge;
            int y = PIN_MARGIN + (PIN_SIZE - badge) / 2;
            g.setColor(new Color(180, 40, 40));
            g.fillOval(x, y, badge, badge);
            if (count > 1) {
                g.setColor(Color.WHITE);
                g.setFont(UiFonts.latinBold(8));
                String label = count > 9 ? "9+" : String.valueOf(count);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(label, x + (badge - fm.stringWidth(label)) / 2,
                        y + (badge + fm.getAscent() - fm.getDescent()) / 2);
            }
        }
    }

    /**
     * #1785 卡片右上角的小釘選切換鈕：未釘選是凸起的灰色圖釘，已釘選是凹下去、底色偏亮的紅色圖釘。
     * 只吃自己的點擊，不會連帶開啟外掛。
     */
    static final class PinToggle extends JComponent {
        private final AnimeShell.ExtraNavItem item;
        private final ToolsLauncherPanel owner;

        PinToggle(AnimeShell.ExtraNavItem item, ToolsLauncherPanel owner) {
            this.item = item;
            this.owner = owner;
            setName("toolsPin-" + item.id());
            setFocusable(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(PIN_SIZE, PIN_SIZE));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1
                            && e.getX() >= 0 && e.getY() >= 0 && e.getX() < getWidth() && e.getY() < getHeight()) {
                        toggle();
                    }
                }
            });
            refresh();
        }

        boolean isPinned() {
            return owner.pinned.contains(item.id());
        }

        /** 切換釘選並通知（等同使用者點一下）。 */
        void toggle() {
            boolean next = !isPinned();
            if (next) {
                owner.pinned.add(item.id());
            } else {
                owner.pinned.remove(item.id());
            }
            refresh();
            owner.onPinToggled.accept(item.id(), next);
        }

        void refresh() {
            boolean on = isPinned();
            setToolTipText(on ? UNPIN_TIP : PIN_TIP);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                boolean on = isPinned();
                int w = getWidth();
                int h = getHeight();
                if (on) {
                    ClassicBevel.fillSunken(g, 0, 0, w, h, com.example.ui.UiTheme.pick(new Color(0x3A, 0x33, 0x0A), new Color(255, 255, 225)));
                } else {
                    ClassicBevel.fillRaised(g, 0, 0, w, h, CandyTheme.PANEL);
                }
                int o = on ? 1 : 0;
                int cx = w / 2 + o;
                g.setColor(on ? com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_YELLOW, new Color(160, 0, 0)) : CandyTheme.MUTED);
                // 小圖釘：釘帽、釘身、底座與針尖
                g.fillRect(cx - 3, 3 + o, 7, 2);
                g.fillRect(cx - 1, 5 + o, 3, 4);
                g.fillRect(cx - 4, 9 + o, 9, 2);
                g.fillRect(cx, 11 + o, 1, 4);
            } finally {
                g.dispose();
            }
        }
    }
}
