package com.example.plugin.acupoints;

import com.example.ui.CandyButton;
import com.example.ui.CandyCheckBox;
import com.example.ui.CandyComboBox;
import com.example.ui.CandyScrollBar;
import com.example.ui.CandyTextField;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.prefs.Preferences;

/**
 * #1462「穴位查找」分頁：左邊切換依部位／依經絡、搜尋與清單；右邊正面／背面人形圖亮點（#1506 依經絡時另畫走向連線與箭頭）（#1490 選頭頸、腕、踝等部位
 * 或單一穴位時自動換成頭臉、手、腳或側面特寫）；下方單穴詳情（取穴放最上面）。
 * 只用畫面提示，不跳視窗、不搶焦點、不出聲。上次的分類與選中的穴位記在 Preferences。
 */
public final class AcupointsPanel extends JPanel {

    public enum Mode { REGION, MERIDIAN }

    static final String PREF_NODE = "com/example/punchclock/acupoints";
    static final String KEY_MODE = "mode";
    static final String KEY_REGION = "region";
    static final String KEY_MERIDIAN = "meridian";
    static final String KEY_POINT = "point";
    static final String KEY_FLOW = "flow";
    /** #1532 左欄分類清單／穴位清單之間分隔線的位置（像素）。 */
    static final String KEY_SPLIT = "split";
    /** #1532 分隔線兩邊至少留的清單列數。 */
    static final int SPLIT_MIN_ROWS = 3;

    static final String REGION_LABEL = "依部位";
    static final String MERIDIAN_LABEL = "依經絡";
    static final String SEARCH_HINT = "搜尋穴名、注音或代碼";
    static final String FLOW_TOGGLE_LABEL = "顯示走向";
    static final String EMPTY_DETAIL = "點左邊清單或圖上的紅點，這裡會顯示取穴方式";

    /** 清單的一列：穴位，或背部的「背俞穴」小標題（不能選）。 */
    static final class Row {
        final AcupointData.Point point;
        final String header;

        Row(AcupointData.Point point) {
            this.point = point;
            this.header = null;
        }

        Row(String header) {
            this.point = null;
            this.header = header;
        }

        boolean isHeader() {
            return header != null;
        }
    }

    private final AcupointData data;
    private final Preferences prefs;
    private final CandyButton regionTab;
    private final CandyButton meridianTab;
    private final CandyTextField search = new CandyTextField("", 12) {
        @Override
        protected void paintComponent(java.awt.Graphics g) {
            super.paintComponent(g);
            if (getText().isEmpty() && !isFocusOwner()) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(getFont());
                g2.setColor(CandyTheme.DISABLED);
                java.awt.Insets in = getInsets();
                java.awt.FontMetrics fm = g2.getFontMetrics();
                g2.drawString(SEARCH_HINT, in.left + 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                g2.dispose();
            }
        }
    };
    private final DefaultListModel<AcupointData.Group> groupModel = new DefaultListModel<>();
    private final JList<AcupointData.Group> groupList = new JList<>(groupModel);
    private final DefaultListModel<Row> rowModel = new DefaultListModel<>();
    private final JList<Row> pointList = new JList<>(rowModel);
    private final JLabel listTitle = new JLabel(" ");
    private final FigureView frontView;
    private final FigureView backView;
    /** #1490 所有圖（正面、背面、側面與特寫），依 view id。 */
    private final java.util.Map<String, FigureView> views = new java.util.LinkedHashMap<>();
    private AcupointData.ViewSet viewSet;
    private final JLabel locCaption = new JLabel("取穴");
    private final JTextArea locText = new JTextArea();
    private final JLabel nameLabel = new JLabel(" ");
    private final JLabel meridianLabel = new JLabel(" ");
    private final JLabel fxLabel = new JLabel(" ");

    private final JComboBox<AcupointData.Group> groupCombo = new JComboBox<>();
    private final JPanel tabs;
    private final JScrollPane groupScroll;
    private final JScrollPane pointScroll;
    private final JPanel figures;
    /** #1532 圖上方的「全身／特寫」切換列。 */
    private final JPanel viewBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    private final JPanel figuresBox = new JPanel(new BorderLayout(0, 4));
    private final List<CandyButton> viewButtons = new ArrayList<>();
    private javax.swing.JSplitPane leftSplit;
    private boolean splitAdjusting;
    private boolean restoring;
    /** 換組時自動選第一個穴：目前這組圖看得到就不換圖，保留這一區／這條經的總覽。 */
    private boolean autoPicking;
    private final javax.swing.JComponent detail;
    private final javax.swing.JComponent facts = new javax.swing.JComponent() { };
    /** #1506 依經絡時顯示走向說明與「顯示走向」開關（預設開）。 */
    private final CandyCheckBox flowToggle = new CandyCheckBox(FLOW_TOGGLE_LABEL, true);
    private final JTextArea flowSummary = new JTextArea();
    private final JTextArea flowLinks = new JTextArea();
    private final JPanel flowPanel = new JPanel(new BorderLayout(0, 2));
    private final JPanel bottom = new JPanel(new BorderLayout(0, 6));
    private Boolean wideLayout;

    /** 寬度夠時左欄放分類清單；預設視窗（380 寬）改成上方下拉選單＋左側窄清單。 */
    static final int WIDE_MIN = 640;

    private Mode mode = Mode.REGION;
    private AcupointData.Group group;
    private AcupointData.Point selected;
    private boolean adjusting;

    public AcupointsPanel(AcupointData data) {
        this(data, Preferences.userRoot().node(PREF_NODE));
    }

    AcupointsPanel(AcupointData data, Preferences prefs) {
        super(new BorderLayout(8, 0));
        this.data = Objects.requireNonNull(data, "data");
        this.prefs = prefs;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 6, 8, 6));
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);

        regionTab = new CandyButton(REGION_LABEL, CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        meridianTab = new CandyButton(MERIDIAN_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        regionTab.setToolTipText("講義基準穴 12 區：六部位＋六大關節");
        meridianTab.setToolTipText("十四經＋奇穴，依講義編號排序");
        regionTab.setFocusable(false);
        meridianTab.setFocusable(false);
        regionTab.addActionListener(e -> setMode(Mode.REGION));
        meridianTab.addActionListener(e -> setMode(Mode.MERIDIAN));

        search.setFont(main);
        search.setToolTipText(SEARCH_HINT + "（注音可不打聲調）");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applySearch();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applySearch();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applySearch();
            }
        });

        groupList.setFont(main);
        groupList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groupList.setVisibleRowCount(12);
        groupList.setFixedCellHeight(22);
        groupList.setBackground(CandyTheme.FIELD);
        groupList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel,
                                                          boolean focus) {
                AcupointData.Group g = (AcupointData.Group) value;
                String text = g.name() + "（" + g.allCodes().size() + "）";
                JLabel l = (JLabel) super.getListCellRendererComponent(list, text, index, sel, false);
                l.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
                l.setToolTipText(g.full());
                return l;
            }
        });
        groupList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !adjusting && groupList.getSelectedValue() != null) {
                selectGroup(groupList.getSelectedValue());
            }
        });

        pointList.setFont(main);
        pointList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pointList.setBackground(CandyTheme.FIELD);
        pointList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel,
                                                          boolean focus) {
                Row row = (Row) value;
                if (row.isHeader()) {
                    String html = "<html>" + row.header.replace("（", "<br>").replace("；", "<br>").replace("）", "") + "</html>";
                    JLabel l = (JLabel) super.getListCellRendererComponent(list, html, index, false, false);
                    l.setFont(UiFonts.chineseBold(12));
                    l.setForeground(CandyTheme.MUTED);
                    l.setBackground(CandyTheme.HEADER);
                    l.setOpaque(true);
                    l.setBorder(BorderFactory.createEmptyBorder(4, 4, 2, 4));
                    l.setToolTipText(row.header);
                    return l;
                }
                AcupointData.Point p = row.point;
                String text = "<html>" + p.name() + "&nbsp;&nbsp;<font color='" + (sel ? "#ffffff" : "#606060") + "'>"
                        + p.zhuyin() + "</font></html>";
                JLabel l = (JLabel) super.getListCellRendererComponent(list, text, index, sel, false);
                l.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
                l.setToolTipText(p.meridianShort() + " " + p.code());
                return l;
            }
        });
        pointList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || adjusting) {
                return;
            }
            Row row = pointList.getSelectedValue();
            if (row == null) {
                return;
            }
            if (row.isHeader()) {
                adjusting = true;
                try {
                    selectRowFor(selected);
                } finally {
                    adjusting = false;
                }
                return;
            }
            selectPoint(row.point, true);
        });

        for (AcupointData.View v : data.views()) {
            FigureView fv = new FigureView(v.id(), v.name(), v.file());
            fv.setOnPick(p -> selectPoint(p, true));
            views.put(v.id(), fv);
        }
        frontView = views.get("front");
        backView = views.get("back");

        groupCombo.setFont(main);
        groupCombo.setBackground(CandyTheme.FIELD);
        groupCombo.setForeground(CandyTheme.INK);
        groupCombo.setFocusable(false);
        groupCombo.setMaximumRowCount(15);
        CandyComboBox.install(groupCombo);
        groupCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel,
                                                          boolean focus) {
                AcupointData.Group g = (AcupointData.Group) value;
                String text = g == null ? "" : g.name() + "（" + g.allCodes().size() + "）";
                return super.getListCellRendererComponent(list, text, index, sel, false);
            }
        });
        groupCombo.addActionListener(e -> {
            Object v = groupCombo.getSelectedItem();
            if (!adjusting && v instanceof AcupointData.Group) {
                selectGroup((AcupointData.Group) v);
            }
        });

        tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        tabs.setOpaque(false);
        tabs.add(regionTab);
        tabs.add(meridianTab);
        groupScroll = scroll(groupList);
        pointScroll = scroll(pointList);
        listTitle.setFont(bold);
        listTitle.setForeground(CandyTheme.INK);
        listTitle.setBorder(BorderFactory.createEmptyBorder(6, 2, 2, 2));

        figures = new JPanel(new GridLayout(1, 2, 6, 0));
        figures.setOpaque(false);
        viewBar.setOpaque(false);
        figuresBox.setOpaque(false);
        figuresBox.add(viewBar, BorderLayout.NORTH);
        figuresBox.add(figures, BorderLayout.CENTER);
        showSet(data.set(AcupointData.BODY_SET));

        locCaption.setFont(UiFonts.chineseBold(12));
        locCaption.setForeground(CandyTheme.MUTED);
        locText.setForeground(CandyTheme.INK);
        locText.setLineWrap(true);
        locText.setWrapStyleWord(false);
        locText.setEditable(false);
        locText.setFocusable(false);
        locText.setOpaque(false);
        locText.putClientProperty(CandyTextField.MARK, Boolean.TRUE); // 只是顯示文字，不要套輸入框外框
        locText.setBorder(BorderFactory.createEmptyBorder(0, 0, 2, 0));
        nameLabel.setFont(UiFonts.chineseBold(14));
        nameLabel.setForeground(CandyTheme.INK);
        meridianLabel.setFont(main);
        meridianLabel.setForeground(CandyTheme.MUTED);
        fxLabel.setFont(main);
        fxLabel.setForeground(CandyTheme.INK);

        // 白底詳情卡：用 JComponent 自己畫底色，主程式套主題時不會被改成灰底
        detail = new javax.swing.JComponent() {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                g.setColor(CandyTheme.FIELD);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        detail.setLayout(new BorderLayout(0, 2));
        detail.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(CandyTheme.EDGE),
                BorderFactory.createEmptyBorder(5, 8, 6, 8)));
        // #1532 主治沒資料時整行拿掉（列數跟著元件數走，不留空行）
        facts.setLayout(new GridLayout(0, 1, 0, 1));
        facts.add(nameLabel);
        facts.add(meridianLabel);
        facts.add(fxLabel);
        detail.add(locCaption, BorderLayout.NORTH);
        detail.add(locText, BorderLayout.CENTER);
        detail.add(facts, BorderLayout.SOUTH);

        buildFlowPanel(main, bold);
        bottom.setOpaque(false);
        bottom.add(flowPanel, BorderLayout.NORTH);
        bottom.add(detail, BorderLayout.CENTER);

        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                arrange(getWidth() >= WIDE_MIN);
            }
        });
        arrange(true);

        restore();
    }

    /** 依寬度重新擺放元件（同一組元件，只換容器）。 */
    void arrange(boolean wide) {
        if (wideLayout != null && wideLayout == wide) {
            return;
        }
        wideLayout = wide;
        removeAll();
        if (wide) {
            JPanel leftTop = new JPanel(new BorderLayout(0, 6));
            leftTop.setOpaque(false);
            JPanel head = new JPanel(new BorderLayout(0, 6));
            head.setOpaque(false);
            head.add(tabs, BorderLayout.NORTH);
            head.add(search, BorderLayout.CENTER);
            leftTop.add(head, BorderLayout.NORTH);
            int rowH = groupList.getFixedCellHeight();
            groupScroll.setPreferredSize(new Dimension(190, groupList.getPreferredScrollableViewportSize().height + 4));
            groupScroll.setMinimumSize(new Dimension(60, rowH * SPLIT_MIN_ROWS + 4));
            leftTop.add(groupScroll, BorderLayout.CENTER);
            leftTop.setMinimumSize(new Dimension(60, head.getPreferredSize().height + 6 + rowH * SPLIT_MIN_ROWS + 4));
            JPanel leftBottom = new JPanel(new BorderLayout(0, 0));
            leftBottom.setOpaque(false);
            leftBottom.add(listTitle, BorderLayout.NORTH);
            leftBottom.add(pointScroll, BorderLayout.CENTER);
            pointScroll.setPreferredSize(null);
            pointScroll.setMinimumSize(new Dimension(60, 22 * SPLIT_MIN_ROWS + 4));
            leftBottom.setMinimumSize(new Dimension(60, listTitle.getPreferredSize().height + 22 * SPLIT_MIN_ROWS + 4));
            leftSplit = buildLeftSplit(leftTop, leftBottom);
            JPanel left = new JPanel(new BorderLayout(0, 0));
            left.setOpaque(false);
            left.setPreferredSize(new Dimension(200, 400));
            left.add(leftSplit, BorderLayout.CENTER);
            JPanel right = new JPanel(new BorderLayout(0, 6));
            right.setOpaque(false);
            right.add(figuresBox, BorderLayout.CENTER);
            right.add(bottom, BorderLayout.SOUTH);
            setLayout(new BorderLayout(8, 0));
            add(left, BorderLayout.WEST);
            add(right, BorderLayout.CENTER);
        } else {
            leftSplit = null;
            JPanel row1 = new JPanel(new BorderLayout(4, 0));
            row1.setOpaque(false);
            row1.add(tabs, BorderLayout.WEST);
            row1.add(groupCombo, BorderLayout.CENTER);
            JPanel top = new JPanel(new BorderLayout(0, 4));
            top.setOpaque(false);
            top.add(row1, BorderLayout.NORTH);
            top.add(search, BorderLayout.CENTER);
            pointScroll.setPreferredSize(new Dimension(112, 200));
            JPanel middle = new JPanel(new BorderLayout(4, 0));
            middle.setOpaque(false);
            middle.add(pointScroll, BorderLayout.WEST);
            middle.add(figuresBox, BorderLayout.CENTER);
            setLayout(new BorderLayout(0, 6));
            add(top, BorderLayout.NORTH);
            add(middle, BorderLayout.CENTER);
            add(bottom, BorderLayout.SOUTH);
        }
        revalidate();
        repaint();
    }

    boolean wideLayout() {
        return Boolean.TRUE.equals(wideLayout);
    }

    /**
     * #1532 左欄上下兩個清單中間可拖曳的分隔線：位置記在偏好設定，雙擊分隔線回到預設；
     * 視窗縮放時上半部（分類標籤＋搜尋框＋分類清單）維持高度，兩邊都至少留幾列，搜尋框不會被擠掉。
     */
    private javax.swing.JSplitPane buildLeftSplit(JPanel top, JPanel bottomPart) {
        javax.swing.JSplitPane split = new javax.swing.JSplitPane(javax.swing.JSplitPane.VERTICAL_SPLIT, true, top, bottomPart) {
            @Override
            public void doLayout() {
                clampLeftSplit(this);
                super.doLayout();
            }
        };
        split.setOpaque(false);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setDividerSize(7);
        split.setResizeWeight(0.0);
        if (split.getUI() instanceof javax.swing.plaf.basic.BasicSplitPaneUI) {
            javax.swing.plaf.basic.BasicSplitPaneDivider divider =
                    ((javax.swing.plaf.basic.BasicSplitPaneUI) split.getUI()).getDivider();
            divider.setBorder(BorderFactory.createEmptyBorder());
            divider.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.N_RESIZE_CURSOR));
            divider.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (e.getClickCount() == 2) {
                        resetLeftSplit();
                    }
                }
            });
        }
        int saved = prefs == null ? -1 : prefs.getInt(KEY_SPLIT, -1);
        splitAdjusting = true;
        split.setDividerLocation(saved > 0 ? saved : defaultSplit(top));
        splitAdjusting = false;
        split.addPropertyChangeListener(javax.swing.JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> {
            if (!splitAdjusting && split.getHeight() > 0) {
                save(KEY_SPLIT, String.valueOf(split.getDividerLocation()));
            }
        });
        return split;
    }

    private static int defaultSplit(JPanel top) {
        return top.getPreferredSize().height;
    }

    /** 雙擊分隔線：回到預設位置並忘掉記住的位置。 */
    void resetLeftSplit() {
        if (leftSplit == null) {
            return;
        }
        splitAdjusting = true;
        try {
            leftSplit.setDividerLocation(defaultSplit((JPanel) leftSplit.getTopComponent()));
            clampLeftSplit(leftSplit);
        } finally {
            splitAdjusting = false;
        }
        save(KEY_SPLIT, null);
    }

    /** 視窗變矮時把分隔線拉回兩邊最小高度之間（不寫回偏好設定）。 */
    private void clampLeftSplit(javax.swing.JSplitPane split) {
        int h = split.getHeight();
        if (h <= 0) {
            return;
        }
        int min = split.getTopComponent().getMinimumSize().height;
        int max = h - split.getDividerSize() - split.getBottomComponent().getMinimumSize().height;
        int loc = split.getDividerLocation();
        int want = Math.max(min, Math.min(Math.max(min, max), loc));
        if (want != loc) {
            boolean was = splitAdjusting;
            splitAdjusting = true;
            try {
                split.setDividerLocation(want);
            } finally {
                splitAdjusting = was;
            }
        }
    }

    javax.swing.JSplitPane leftSplit() {
        return leftSplit;
    }

    private static JScrollPane scroll(java.awt.Component view) {
        JScrollPane s = new JScrollPane(view);
        s.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        s.getViewport().setBackground(CandyTheme.FIELD);
        s.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        CandyScrollBar.install(s);
        return s;
    }

    // ---- 狀態 ----

    private void restore() {
        Mode m = Mode.REGION;
        String region = data.regions().get(0).id();
        String meridian = data.meridians().get(0).id();
        String point = null;
        if (prefs != null) {
            m = "meridian".equals(prefs.get(KEY_MODE, "region")) ? Mode.MERIDIAN : Mode.REGION;
            region = prefs.get(KEY_REGION, region);
            meridian = prefs.get(KEY_MERIDIAN, meridian);
            point = prefs.get(KEY_POINT, null);
        }
        if (data.region(region) == null) {
            region = data.regions().get(0).id();
        }
        if (data.meridian(meridian) == null) {
            meridian = data.meridians().get(0).id();
        }
        mode = m;
        if (prefs != null) {
            flowToggle.setSelected(!"0".equals(prefs.get(KEY_FLOW, "1")));
        }
        group = m == Mode.REGION ? data.region(region) : data.meridian(meridian);
        rememberedRegion = region;
        rememberedMeridian = meridian;
        restoring = true;
        try {
            applyMode();
        } finally {
            restoring = false;
        }
        AcupointData.Point p = data.find(point);
        if (p != null) {
            selectPoint(p, false);
        } else {
            showDetail(null);
        }
    }

    private String rememberedRegion;
    private String rememberedMeridian;

    void setMode(Mode next) {
        if (next == null || next == mode) {
            return;
        }
        mode = next;
        group = next == Mode.REGION ? data.region(rememberedRegion) : data.meridian(rememberedMeridian);
        save(KEY_MODE, next == Mode.REGION ? "region" : "meridian");
        applyMode();
        if (selected != null && !currentCodes().contains(selected.code())) {
            showSelection();
        }
    }

    Mode mode() {
        return mode;
    }

    private void applyMode() {
        boolean region = mode == Mode.REGION;
        regionTab.setText(region ? "● " + REGION_LABEL : REGION_LABEL);
        meridianTab.setText(region ? MERIDIAN_LABEL : "● " + MERIDIAN_LABEL);
        regionTab.setFont(UiFonts.chineseBold(region ? 14 : 13));
        meridianTab.setFont(UiFonts.chineseBold(region ? 13 : 14));
        adjusting = true;
        try {
            groupModel.clear();
            groupCombo.removeAllItems();
            for (AcupointData.Group g : region ? data.regions() : data.meridians()) {
                groupModel.addElement(g);
                groupCombo.addItem(g);
            }
            if (!search.getText().trim().isEmpty()) {
                search.setText("");
            }
        } finally {
            adjusting = false;
        }
        selectGroup(group);
        revalidate();
        repaint();
    }

    void selectGroup(AcupointData.Group g) {
        if (g == null) {
            return;
        }
        group = g;
        if (mode == Mode.REGION) {
            rememberedRegion = g.id();
            save(KEY_REGION, g.id());
        } else {
            rememberedMeridian = g.id();
            save(KEY_MERIDIAN, g.id());
        }
        adjusting = true;
        try {
            if (!search.getText().trim().isEmpty()) {
                search.setText("");
            }
            groupList.setSelectedValue(g, true);
            groupCombo.setSelectedItem(g);
            rowModel.clear();
            for (String code : g.codes()) {
                rowModel.addElement(new Row(data.find(code)));
            }
            if (!g.extraCodes().isEmpty()) {
                rowModel.addElement(new Row(g.extraTitle()));
                for (String code : g.extraCodes()) {
                    rowModel.addElement(new Row(data.find(code)));
                }
            }
            listTitle.setText(mode == Mode.REGION ? g.name() : g.full());
            selectRowFor(selected);
        } finally {
            adjusting = false;
        }
        List<AcupointData.Point> lit = new ArrayList<>();
        for (String code : g.allCodes()) {
            lit.add(data.find(code));
        }
        setLit(lit);
        showSet(mode == Mode.REGION ? data.setForRegion(g.id()) : data.setForMeridian(g));
        applyFlow();
        // #1532 換經絡／部位時，原本選的穴不在新清單裡就自動選第一個，右邊不會停在空白說明
        if (!restoring && (selected == null || !g.allCodes().contains(selected.code())) && !g.allCodes().isEmpty()) {
            AcupointData.Point first = data.find(g.allCodes().get(0));
            if (first != null) {
                autoPicking = true;
                try {
                    selectPoint(first, false);
                } finally {
                    autoPicking = false;
                }
            }
        }
        updateViewBar();
    }

    void selectGroup(String id) {
        selectGroup(mode == Mode.REGION ? data.region(id) : data.meridian(id));
    }

    private void applySearch() {
        if (adjusting) {
            return;
        }
        String q = search.getText().trim();
        if (q.isEmpty()) {
            selectGroup(group);
            return;
        }
        List<AcupointData.Point> hits = data.search(q);
        adjusting = true;
        try {
            groupList.clearSelection();
            groupCombo.setSelectedIndex(-1);
            rowModel.clear();
            for (AcupointData.Point p : hits) {
                rowModel.addElement(new Row(p));
            }
            listTitle.setText(hits.isEmpty() ? "找不到「" + q + "」" : "搜尋結果（" + hits.size() + "）");
            selectRowFor(selected);
        } finally {
            adjusting = false;
        }
        setLit(hits);
        showSet(data.set(AcupointData.BODY_SET));
        applyFlow();
        updateViewBar();
    }

    private void buildFlowPanel(Font main, Font bold) {
        flowPanel.setOpaque(false);
        JLabel title = new JLabel("走向");
        title.setFont(UiFonts.chineseBold(12));
        title.setForeground(CandyTheme.MUTED);
        flowToggle.setFont(UiFonts.chinesePlain(12));
        flowToggle.setOpaque(false);
        flowToggle.setFocusable(false);
        flowToggle.setToolTipText("在人形圖上畫出這條經的走向連線與箭頭");
        flowToggle.addActionListener(e -> {
            save(KEY_FLOW, flowToggle.isSelected() ? "1" : "0");
            applyFlow();
        });
        JPanel head = new JPanel(new BorderLayout(6, 0));
        head.setOpaque(false);
        head.add(title, BorderLayout.WEST);
        head.add(flowToggle, BorderLayout.EAST);
        for (JTextArea area : new JTextArea[]{flowSummary, flowLinks}) {
            area.setLineWrap(true);
            area.setWrapStyleWord(false);
            area.setEditable(false);
            area.setFocusable(false);
            area.setOpaque(false);
            area.putClientProperty(CandyTextField.MARK, Boolean.TRUE);
            area.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
            area.setFont(UiFonts.chinesePlain(12));
        }
        flowSummary.setForeground(CandyTheme.INK);
        flowLinks.setForeground(CandyTheme.MUTED);
        JPanel texts = new JPanel(new BorderLayout(0, 1));
        texts.setOpaque(false);
        texts.add(flowSummary, BorderLayout.NORTH);
        texts.add(flowLinks, BorderLayout.CENTER);
        flowPanel.add(head, BorderLayout.NORTH);
        flowPanel.add(texts, BorderLayout.CENTER);
        flowPanel.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        flowPanel.setVisible(false);
    }

    /**
     * #1506 依經絡瀏覽時：資訊區寫這條經的走向說明（含前後交接的經絡），人形圖畫走向連線與箭頭；
     * 依部位、搜尋時都不顯示。
     */
    private void applyFlow() {
        boolean browsingMeridian = mode == Mode.MERIDIAN && group != null && search.getText().trim().isEmpty();
        flowPanel.setVisible(browsingMeridian);
        java.util.List<java.util.List<AcupointData.Point>> paths = java.util.Collections.emptyList();
        if (browsingMeridian) {
            flowSummary.setText(MeridianFlow.summary(data, group));
            String links = MeridianFlow.links(data, group);
            flowLinks.setText(links);
            flowLinks.setVisible(!links.isEmpty());
            flowToggle.setVisible(MeridianFlow.info(group.id()) != null);
            if (flowToggle.isSelected()) {
                paths = MeridianFlow.paths(data, group);
            }
        }
        for (FigureView fv : views.values()) {
            fv.setFlow(paths, this::viewName);
        }
        flowPanel.revalidate();
        flowPanel.repaint();
    }

    private String viewName(String viewId) {
        AcupointData.View v = data.view(viewId);
        return v == null ? viewId : v.name();
    }

    void setSearchText(String text) {
        search.setText(text == null ? "" : text);
    }

    void selectPoint(AcupointData.Point p, boolean flash) {
        selected = p;
        save(KEY_POINT, p == null ? null : p.code());
        adjusting = true;
        try {
            selectRowFor(p);
        } finally {
            adjusting = false;
        }
        if (p != null) {
            showSet(setForSelection(p));
        }
        for (FigureView fv : views.values()) {
            fv.setSelected(p, flash);
        }
        showDetail(p);
        updateViewBar();
    }

    /**
     * #1532 圖上方的切換列：一律有「全身」，再加上這一區／這條經的預設圖與看得到目前穴位的特寫，
     * 目前顯示的那組前面加 ●。
     */
    List<AcupointData.ViewSet> viewChoices() {
        List<AcupointData.ViewSet> out = new ArrayList<>();
        AcupointData.ViewSet body = data.set(AcupointData.BODY_SET);
        if (body != null) {
            out.add(body);
        }
        for (AcupointData.ViewSet s : data.sets()) {
            if (out.contains(s)) {
                continue;
            }
            boolean useful = false;
            if (group != null && search.getText().trim().isEmpty()
                    && s == (mode == Mode.REGION ? data.setForRegion(group.id()) : data.setForMeridian(group))) {
                useful = true; // 這一區／這條經的預設圖，隨時切得回去
            }
            if (useful) {
                // 已決定要列
            } else if (selected != null) {
                for (String v : s.views()) {
                    if (!"front".equals(v) && !"back".equals(v) && selected.hasMark(v)) {
                        useful = true;
                        break;
                    }
                }
            }
            if (useful || s == viewSet) {
                out.add(s);
            }
        }
        return out;
    }

    private void updateViewBar() {
        List<AcupointData.ViewSet> choices = viewChoices();
        viewBar.removeAll();
        viewButtons.clear();
        for (AcupointData.ViewSet s : choices) {
            boolean current = s == viewSet;
            CandyButton b = new CandyButton(current ? "● " + s.name() : s.name(), CandyButton.Variant.SECONDARY,
                    CandyButton.Size.SMALL);
            b.setFont(UiFonts.chineseBold(current ? 13 : 12));
            b.setFocusable(false);
            b.setToolTipText(current ? "目前顯示：" + s.name() : "切換成" + s.name());
            b.addActionListener(e -> {
                showSet(s);
                updateViewBar();
            });
            viewBar.add(b);
            viewButtons.add(b);
        }
        viewBar.revalidate();
        viewBar.repaint();
    }

    /** 測試用：切換列上的按鈕文字。 */
    List<String> viewBarLabels() {
        List<String> out = new ArrayList<>();
        for (CandyButton b : viewButtons) {
            out.add(b.getText());
        }
        return out;
    }

    /** 測試用：按下切換列上名稱是 name 的按鈕。 */
    void clickViewChoice(String name) {
        for (CandyButton b : viewButtons) {
            if (b.getText().equals(name) || b.getText().equals("● " + name)) {
                b.doClick(0);
                return;
            }
        }
        throw new IllegalArgumentException("沒有這個切換：" + name);
    }

    /**
     * #1490 選穴時要顯示哪組圖：依部位瀏覽（沒在搜尋）且目前這組看得到這個點就不換；
     * 其他情況（依經絡、搜尋、或目前這組看不到）都換成這個穴位最清楚的那組特寫，沒有特寫就正面＋背面。
     */
    AcupointData.ViewSet setForSelection(AcupointData.Point p) {
        if ((autoPicking || mode == Mode.REGION) && search.getText().trim().isEmpty() && viewSet != null) {
            for (String v : viewSet.views()) {
                if (p.hasMark(v)) {
                    return viewSet;
                }
            }
        }
        return data.bestSetFor(p);
    }

    private void setLit(java.util.Collection<AcupointData.Point> lit) {
        for (FigureView fv : views.values()) {
            fv.setLit(lit);
        }
    }

    /** 右邊換成指定的那組圖（3 張以內排一列，4 張排成 2×2）。 */
    void showSet(AcupointData.ViewSet set) {
        if (set == null || set == viewSet) {
            return;
        }
        viewSet = set;
        figures.removeAll();
        List<FigureView> shown = new ArrayList<>();
        for (String id : set.views()) {
            FigureView fv = views.get(id);
            if (fv != null) {
                shown.add(fv);
            }
        }
        int n = Math.max(1, shown.size());
        figures.setLayout(n == 4 ? new GridLayout(2, 2, 6, 6) : new GridLayout(1, n, 6, 0));
        for (FigureView fv : shown) {
            figures.add(fv);
        }
        figures.revalidate();
        figures.repaint();
    }

    void selectPoint(String code) {
        selectPoint(data.find(code), true);
    }

    private void showSelection() {
        for (FigureView fv : views.values()) {
            fv.setSelected(selected, false);
        }
    }

    private void selectRowFor(AcupointData.Point p) {
        if (p == null) {
            pointList.clearSelection();
            return;
        }
        for (int i = 0; i < rowModel.size(); i++) {
            if (rowModel.get(i).point == p) {
                pointList.setSelectedIndex(i);
                pointList.ensureIndexIsVisible(i);
                return;
            }
        }
        pointList.clearSelection();
    }

    private List<String> currentCodes() {
        return group == null ? List.of() : group.allCodes();
    }

    private void showDetail(AcupointData.Point p) {
        if (p == null) {
            locCaption.setText("取穴");
            locText.setText(EMPTY_DETAIL);
            locText.setFont(UiFonts.chinesePlain(13));
            locText.setForeground(CandyTheme.MUTED);
            nameLabel.setText(" ");
            meridianLabel.setText(" ");
            fxLabel.setText(" ");
            fxLabel.setToolTipText(null);
            showFxLine(true);
            return;
        }
        locCaption.setText("取穴");
        locText.setFont(UiFonts.chineseBold(16));
        locText.setForeground(CandyTheme.INK);
        locText.setText(p.loc().isEmpty() ? "（講義未列）" : p.loc());
        nameLabel.setText(p.name() + "　" + p.zhuyin());
        String handout = p.handout();
        meridianLabel.setText(p.meridian() + " · " + p.code() + (handout.startsWith("講義 ") ? " · " + handout : ""));
        // #1532 講義沒寫主治就整行不顯示，不再放「主治：—」
        showFxLine(!p.fx().isEmpty());
        fxLabel.setText(p.fx().isEmpty() ? " " : "主治：" + p.fxLine());
        fxLabel.setToolTipText(p.fx().isEmpty() ? null : p.fx());
    }

    private void showFxLine(boolean show) {
        boolean has = fxLabel.getParent() == facts;
        if (show && !has) {
            facts.add(fxLabel);
        } else if (!show && has) {
            facts.remove(fxLabel);
        } else {
            return;
        }
        facts.revalidate();
        detail.revalidate();
        detail.repaint();
    }

        private void save(String key, String value) {
        if (prefs == null) {
            return;
        }
        if (value == null) {
            prefs.remove(key);
        } else {
            prefs.put(key, value);
        }
    }

    // ---- 測試用 ----

    AcupointData data() {
        return data;
    }

    AcupointData.Group group() {
        return group;
    }

    AcupointData.Point selected() {
        return selected;
    }

    FigureView frontView() {
        return frontView;
    }

    FigureView backView() {
        return backView;
    }

    FigureView view(String id) {
        return views.get(id);
    }

    AcupointData.ViewSet viewSet() {
        return viewSet;
    }

    /** 目前右邊顯示中的圖。 */
    List<FigureView> shownViews() {
        List<FigureView> out = new ArrayList<>();
        for (Component c : figures.getComponents()) {
            out.add((FigureView) c);
        }
        return out;
    }

    JList<Row> pointList() {
        return pointList;
    }

    JList<AcupointData.Group> groupList() {
        return groupList;
    }

    CandyCheckBox flowToggle() {
        return flowToggle;
    }

    /** 走向說明區是否顯示中。 */
    boolean flowPanelShowing() {
        return flowPanel.isVisible();
    }

    String flowSummaryText() {
        return flowPanel.isVisible() ? flowSummary.getText() : "";
    }

    String flowLinksText() {
        return flowPanel.isVisible() && flowLinks.isVisible() ? flowLinks.getText() : "";
    }

    String locText() {
        return locText.getText();
    }

    String nameText() {
        return nameLabel.getText();
    }

    String meridianText() {
        return meridianLabel.getText();
    }

    String fxText() {
        return fxLabel.getParent() == facts ? fxLabel.getText() : "";
    }
}
