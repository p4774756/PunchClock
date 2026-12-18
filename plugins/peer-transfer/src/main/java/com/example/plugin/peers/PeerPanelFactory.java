package com.example.plugin.peers;

import com.example.AppVersion;
import com.example.model.WorkSlot;
import com.example.service.CheckInHistoryService;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import javax.swing.text.View;

import com.example.ui.*;
import static com.example.ui.PanelFactory.*;
/** 好友與傳檔分頁的面板工廠（#1368 起從核心的 PanelFactory 搬進外掛）。 */
public final class PeerPanelFactory {

    // ==================== 裝置互動 ====================

    /** 好友表在線／離線；key 為裝置 ID（不含「（本機）」），value 為是否在線。 */
    public static final String PEER_ONLINE_CLIENT_KEY = "peer.online";

    /** 有未讀訊息的好友 ID 集合（不含本機）。 */
    public static final String PEER_UNREAD_CLIENT_KEY = "peer.unread";

    /** 好友自訂狀態；key 為裝置 ID，value 為狀態文字（改在 tooltip 顯示）。 */
    public static final String PEER_STATUS_TEXTS_KEY = "peer.statusTexts";

    private static void installPeerStatusTextLimit(javax.swing.JTextField field) {
        if (field == null) {
            return;
        }
        javax.swing.text.Document doc = field.getDocument();
        if (!(doc instanceof javax.swing.text.AbstractDocument)) {
            return;
        }
        ((javax.swing.text.AbstractDocument) doc).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int offset, String string,
                                     javax.swing.text.AttributeSet attr) throws javax.swing.text.BadLocationException {
                replace(fb, offset, 0, string, attr);
            }

            @Override
            public void replace(FilterBypass fb, int offset, int length, String text,
                                javax.swing.text.AttributeSet attrs) throws javax.swing.text.BadLocationException {
                String current = fb.getDocument().getText(0, fb.getDocument().getLength());
                String head = current.substring(0, offset);
                String tail = current.substring(offset + length);
                String merged = head + (text == null ? "" : text) + tail;
                String limited = com.example.PeerFileRules.sanitizeStatusText(merged);
                fb.remove(0, fb.getDocument().getLength());
                fb.insertString(0, limited, attrs);
                field.setCaretPosition(Math.min(offset + (text == null ? 0 : text.length()), limited.length()));
            }
        });
    }

    /** 好友列表「最愛」欄的 model 索引（最後一欄，不影響第 0 欄的好友名稱）。 */
    public static final int PEER_FAVORITE_COLUMN = 1;
    /** 窄欄只放一顆星；說明放表頭 tooltip。 */
    public static final String PEER_FAVORITE_HEADER = "★";
    public static final String PEER_FAVORITE_ON = "★";
    public static final String PEER_FAVORITE_OFF = "☆";
    private static final Color PEER_FAVORITE_GOLD = new Color(255, 208, 96);
    /** 離線好友的灰字（同傳檔對話框離線列）。 */
    static final Color PEER_OFFLINE_INK = new Color(128, 128, 128);

    private static String rowDisplayId(JTable table, int row) {
        if (table == null || row < 0 || row >= table.getRowCount()) {
            return "";
        }
        Object id = table.getValueAt(row, 0);
        return id == null ? "" : String.valueOf(id);
    }

    /** 好友列表同步方式說明（狀態列與旁邊的「?」共用 hover）。 */
    public static final String PEER_LIST_SYNC_HINT =
            "顯示同一群組的好友，會自動更新";
    /** 好友欄表頭 tooltip：同步機制的技術細節放這裡，不佔主要說明。 */
    public static final String PEER_LIST_TECH_HINT =
            "只含同一伺服器上的好友（不含本機）；變動會即時推送，並隨心跳同步";
    /** 開啟聊天與排序說明（按鈕與旁邊的「?」共用 hover）。 */
    public static final String PEER_CHAT_OPEN_HINT =
            "雙擊好友或按「開啟聊天」；在線的排前面，點星號可置頂";
    /** 雲端未啟用時，狀態列與旁邊的「?」改顯示這段說明。 */
    public static final String PEER_CLOUD_DISABLED_HINT =
            "尚未連線；到「設定」開啟雲端狀態回報後，就能看到好友";

    public static JPanel createPeerInteractionPanel(PeerInteractionRefs refs, Font mainFont, Font boldFont) {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(4, 0, 0, 0));

        refs.peerTableModel = new javax.swing.table.DefaultTableModel(
                new Object[]{"好友", PEER_FAVORITE_HEADER}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        refs.peerTable = new JTable(refs.peerTableModel) {
            private boolean layingOutPeerColumns;
            private boolean peerMouseSelecting;
            private int peerLastNavKey = -1;

            @Override
            protected void processMouseEvent(java.awt.event.MouseEvent e) {
                boolean previous = peerMouseSelecting;
                peerMouseSelecting = true;
                try {
                    super.processMouseEvent(e);
                } finally {
                    peerMouseSelecting = previous;
                }
            }

            @Override
            protected void processMouseMotionEvent(java.awt.event.MouseEvent e) {
                boolean previous = peerMouseSelecting;
                peerMouseSelecting = true;
                try {
                    super.processMouseMotionEvent(e);
                } finally {
                    peerMouseSelecting = previous;
                }
            }

            @Override
            protected boolean processKeyBinding(javax.swing.KeyStroke ks, java.awt.event.KeyEvent e,
                                                int condition, boolean pressed) {
                int previous = peerLastNavKey;
                peerLastNavKey = e == null ? -1 : e.getKeyCode();
                try {
                    return super.processKeyBinding(ks, e, condition, pressed);
                } finally {
                    peerLastNavKey = previous;
                }
            }

            /** 分組標題列不能選取：滑鼠點到就不動原本的選取，鍵盤移動則跳到下一位好友。 */
            @Override
            public void changeSelection(int rowIndex, int columnIndex, boolean toggle, boolean extend) {
                if (PeerSections.isHeaderRow(this, rowIndex)) {
                    if (peerMouseSelecting) {
                        return;
                    }
                    int current = getSelectedRow();
                    int next = PeerSections.keyboardTarget(this, current, rowIndex, peerLastNavKey);
                    if (next < 0 || next == current || PeerSections.isHeaderRow(this, next)) {
                        return;
                    }
                    super.changeSelection(next, columnIndex, false, false);
                    java.awt.Rectangle rect = getCellRect(next, 0, true);
                    if (rect != null) {
                        scrollRectToVisible(rect);
                    }
                    return;
                }
                super.changeSelection(rowIndex, columnIndex, toggle, extend);
            }

            @Override
            public String getToolTipText(MouseEvent event) {
                if (event == null) {
                    return super.getToolTipText(event);
                }
                int row = rowAtPoint(event.getPoint());
                int col = columnAtPoint(event.getPoint());
                if (row >= 0 && col == 0) {
                    Component cell = prepareRenderer(getCellRenderer(row, col), row, col);
                    if (cell instanceof PeerFriendNameCell) {
                        java.awt.Rectangle rect = getCellRect(row, col, false);
                        return ((PeerFriendNameCell) cell).tooltipForX(event.getX() - rect.x);
                    }
                }
                return super.getToolTipText(event);
            }

            @Override
            public void doLayout() {
                if (layingOutPeerColumns) {
                    return;
                }
                if (getWidth() <= 0 || getColumnCount() != 2) {
                    super.doLayout();
                    return;
                }
                layingOutPeerColumns = true;
                try {
                    layoutPeerColumns(this);
                    PeerStatusMarquee.sync(this);
                } finally {
                    layingOutPeerColumns = false;
                }
            }
        };
        refs.peerTable.setFont(mainFont);
        refs.peerTable.setRowHeight(30);
        refs.peerTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        refs.peerTable.getTableHeader().setFont(boldFont);
        refs.peerTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        // 真正的欄寬在 doLayout 用表頭 renderer 的 preferred 寬重算。這裡先給一個放得下欄名的初值。
        int[] peerColW = {120, 48};
        for (int i = 0; i < peerColW.length; i++) {
            javax.swing.table.TableColumn column = refs.peerTable.getColumnModel().getColumn(i);
            column.setMinWidth(28);
            column.setMaxWidth(Integer.MAX_VALUE);
            column.setPreferredWidth(peerColW[i]);
        }
        installSelfPeerRowRenderer(refs.peerTable, mainFont, boldFont);
        installPeerTableHeaderRenderers(refs.peerTable, boldFont);

        JScrollPane tableScroll = new JScrollPane(refs.peerTable);
        // 表格吃掉剩餘高度；偏好高度刻意偏小，才不會把外層撐出第二條捲軸（#1302）。
        tableScroll.setPreferredSize(new Dimension(200, 84));
        tableScroll.setMinimumSize(new Dimension(80, 48));
        tableScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        markCandyScroll(tableScroll);
        refs.peerTableScroll = tableScroll;
        PeerStatusMarquee.install(refs.peerTable, tableScroll);

        refs.peerStatusLabel = new CompactShellPanels.WrappingLabel("尚未取得好友列表（請先啟用雲端狀態回報）");
        refs.peerStatusLabel.setFont(mainFont);
        refs.peerStatusLabel.setForeground(NightTheme.MUTED);
        refs.peerStatusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (refs.peerStatusLabel instanceof CompactShellPanels.WrappingLabel) {
            ((CompactShellPanels.WrappingLabel) refs.peerStatusLabel).setWrapWidth(280);
        }
        refs.peerHintLabel = infoHint(PEER_LIST_SYNC_HINT, boldFont);
        refs.peerHintLabel.setName("peerListHint");
        applyPeerListHintTooltip(refs, true);
        JPanel statusCountRow = wrapFlowRow(4, 0, refs.peerStatusLabel, refs.peerHintLabel);
        statusCountRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        pinRow(statusCountRow);

        refs.peerOfflineGuideLabel = new CompactShellPanels.WrappingLabel(PEER_OFFLINE_GUIDE);
        refs.peerOfflineGuideLabel.setName("peerOfflineGuide");
        refs.peerOfflineGuideLabel.setFont(UiFonts.chinesePlain(12));
        refs.peerOfflineGuideLabel.setForeground(NightTheme.MUTED);
        refs.peerOfflineGuideLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.peerOfflineGuideLabel.setBorder(new EmptyBorder(4, 0, 4, 0));
        ((CompactShellPanels.WrappingLabel) refs.peerOfflineGuideLabel).setWrapWidth(280);
        refs.peerOfflineGuideLabel.setVisible(false);
        refs.openCloudSettingsButton = candyButton(
                OPEN_CONNECTION_SETTINGS_LABEL, CandyButton.Variant.PRIMARY, boldFont,
                "切換至「設定 → " + SETTINGS_CONNECTION_TITLE + "」；連線是選用功能");
        refs.openCloudSettingsButton.setVisible(false);
        refs.openCloudSettingsButton.setAlignmentX(Component.LEFT_ALIGNMENT);

        refs.avatarPreview = new JLabel();
        refs.avatarPreview.setPreferredSize(new Dimension(44, 44));
        refs.avatarPreview.setMinimumSize(new Dimension(44, 44));
        refs.avatarPreview.setToolTipText("傳送訊息或圖片時，對方對話框會顯示這張大頭照");

        refs.chooseAvatarButton = new CandyButton(
                "選擇大頭照", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        refs.chooseAvatarButton.setFont(boldFont);
        refs.chooseAvatarButton.setToolTipText("從本機選一張照片，對方收到訊息或圖片時會看到");

        refs.clearAvatarButton = new CandyButton(
                "還原預設", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        refs.clearAvatarButton.setFont(mainFont);
        refs.clearAvatarButton.setToolTipText("改回使用預設大頭照");

        JLabel avatarLabel = new JLabel("大頭照：");
        avatarLabel.setFont(mainFont);
        JPanel avatarRow = wrapFlowRow(1, 2,
                avatarLabel, refs.avatarPreview, refs.chooseAvatarButton, refs.clearAvatarButton);
        refs.avatarRow = avatarRow;

        refs.statusTextField = new javax.swing.JTextField();
        refs.statusTextField.setFont(mainFont);
        refs.statusTextField.setToolTipText(
                "好友列表上顯示的一句話，最多 20 個字；可留空。按 Enter 或確認後立即生效並儲存，Esc 或取消會還原");
        CandyTextField.install(refs.statusTextField, true);
        installPeerStatusTextLimit(refs.statusTextField);
        ConfirmEditSupport.attachCounter(refs.statusTextField,
                com.example.PeerFileRules.PEER_STATUS_TEXT_MAX_CODE_POINTS);
        int statusFieldHeight = Math.max(refs.statusTextField.getPreferredSize().height, 30);
        refs.statusTextField.putClientProperty("flex", Boolean.TRUE);
        refs.statusTextField.setMinimumSize(new Dimension(0, statusFieldHeight));
        refs.statusTextField.setPreferredSize(new Dimension(148, statusFieldHeight));
        refs.statusTextField.setMaximumSize(new Dimension(Integer.MAX_VALUE, statusFieldHeight));
        refs.statusApplyButton = ConfirmEditSupport.confirmButton(mainFont);
        refs.statusApplyButton.setEnabled(false);
        refs.statusCancelButton = ConfirmEditSupport.cancelButton(mainFont);
        refs.statusCancelButton.setEnabled(false);
        ConfirmEditSupport.bindEscape(refs.statusTextField, () -> refs.statusCancelButton.doClick());
        JLabel statusLabel = new JLabel("狀態：");
        statusLabel.setFont(mainFont);
        JPanel statusRow = PanelFactoryFormLayout.shrinkRow(4);
        statusRow.add(statusLabel);
        statusRow.add(refs.statusTextField);
        refs.statusRow = statusRow;

        JLabel idLabel = new JLabel("裝置 ID：");
        idLabel.setFont(mainFont);
        refs.clientIdValueLabel = new JLabel("—");
        refs.clientIdValueLabel.setFont(mainFont);
        refs.clientIdValueLabel.setToolTipText("目前連線用的名稱；若要修改請到「設定 → 進階連線」");
        refs.clientIdHintLabel = new CompactShellPanels.WrappingLabel(
                "若要修改請到「設定 → 進階連線」。").trackWidth();
        refs.clientIdHintLabel.setFont(UiFonts.chinesePlain(12));
        refs.clientIdHintLabel.setForeground(CandyTheme.MUTED);
        JPanel idRow = PanelFactoryFormLayout.shrinkRow(4);
        idRow.add(idLabel);
        idRow.add(refs.clientIdValueLabel);
        JPanel idBlock = new JPanel();
        idBlock.setLayout(new BoxLayout(idBlock, BoxLayout.Y_AXIS));
        idBlock.setOpaque(false);
        idBlock.add(idRow);
        idBlock.add(Box.createVerticalStrut(2));
        refs.clientIdHintLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        idBlock.add(refs.clientIdHintLabel);
        idBlock.setAlignmentX(Component.LEFT_ALIGNMENT);

        refs.openChatButton = candyButton(
                "開啟聊天", CandyButton.Variant.PRIMARY, boldFont,
                PEER_CHAT_OPEN_HINT);
        refs.openChatButton.setEnabled(false);
        refs.transferButton = candyButton(
                "傳檔", CandyButton.Variant.SECONDARY, boldFont,
                PEER_TRANSFER_HINT);
        refs.transferButton.setEnabled(false);
        refs.openChatHintLabel = infoHint(PEER_CHAT_OPEN_HINT, boldFont);
        refs.openChatHintLabel.setName("openChatHint");
        // 底部固定一排動作按鈕（#1302）：不在可捲動區內，預設視窗大小也完整可見。
        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actionRow.setOpaque(false);
        actionRow.add(refs.openChatButton);
        actionRow.add(refs.transferButton);
        actionRow.add(refs.openChatHintLabel);
        pinRow(actionRow);

        // 我的身分：唯讀裝置 ID、大頭照、狀態收成可收合卡片，預設收合。
        refs.identityBody = new JPanel();
        refs.identityBody.setLayout(new BoxLayout(refs.identityBody, BoxLayout.Y_AXIS));
        refs.identityBody.setOpaque(false);
        refs.identityBody.setBorder(new EmptyBorder(4, 0, 4, 0));
        avatarRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.identityBody.add(idBlock);
        refs.identityBody.add(Box.createVerticalStrut(6));
        refs.identityBody.add(avatarRow);
        refs.identityBody.add(Box.createVerticalStrut(6));
        refs.identityBody.add(statusRow);
        refs.identityBody.setVisible(false);

        refs.identityToggle = new CandyButton(
                IDENTITY_COLLAPSED_TEXT, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        refs.identityToggle.setFont(boldFont);
        refs.identityToggle.setName("identityToggle");
        refs.identityToggle.setToolTipText("自己的大頭照與狀態（點一下展開／收合）");
        refs.identityToggle.setHorizontalAlignment(SwingConstants.LEFT);
        refs.identityToggle.addActionListener(e -> setIdentityExpanded(refs, !refs.identityBody.isVisible()));
        JPanel toggleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        toggleRow.setOpaque(false);
        toggleRow.add(refs.identityToggle);
        toggleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        pinRow(toggleRow);

        JPanel north = new JPanel();
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        north.setOpaque(false);
        refs.openCloudSettingsButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        north.add(statusCountRow);
        north.add(refs.peerOfflineGuideLabel);
        north.add(refs.openCloudSettingsButton);
        north.add(Box.createVerticalStrut(4));
        north.add(toggleRow);
        north.add(refs.identityBody);
        if (refs.lanHubPanel != null) {
            // #1368 內網迷你伺服器（不經雲端）放在傳檔這裡，跟「進階連線」的雲端設定分開。
            refs.lanHubBody = new JPanel(new BorderLayout());
            refs.lanHubBody.setOpaque(false);
            refs.lanHubBody.setBorder(new EmptyBorder(4, 8, 4, 0));
            refs.lanHubBody.setAlignmentX(Component.LEFT_ALIGNMENT);
            refs.lanHubPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
            refs.lanHubBody.add(refs.lanHubPanel, BorderLayout.CENTER);
            refs.lanHubBody.setVisible(false);
            refs.lanHubToggle = new CandyButton(
                    LAN_COLLAPSED_TEXT, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
            refs.lanHubToggle.setFont(boldFont);
            refs.lanHubToggle.setName("lanHubToggle");
            refs.lanHubToggle.setToolTipText("沒有雲端也能在公司內網聊天、傳檔：讓這台當內網迷你伺服器（點一下展開／收合）");
            refs.lanHubToggle.setHorizontalAlignment(SwingConstants.LEFT);
            refs.lanHubToggle.addActionListener(e -> setLanHubExpanded(refs, !refs.lanHubBody.isVisible()));
            JPanel lanToggleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            lanToggleRow.setOpaque(false);
            lanToggleRow.add(refs.lanHubToggle);
            lanToggleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            pinRow(lanToggleRow);
            north.add(Box.createVerticalStrut(4));
            north.add(lanToggleRow);
            north.add(refs.lanHubBody);
        }

        panel.add(north, BorderLayout.NORTH);
        panel.add(tableScroll, BorderLayout.CENTER);
        panel.add(actionRow, BorderLayout.SOUTH);
        return panel;
    }

    static final String LAN_COLLAPSED_TEXT = "▸ 內網傳檔（不經雲端）";
    static final String LAN_EXPANDED_TEXT = "▾ 內網傳檔（不經雲端）";

    /** 展開／收合「內網傳檔」區。 */
    public static void setLanHubExpanded(PeerInteractionRefs refs, boolean expanded) {
        if (refs == null || refs.lanHubBody == null) {
            return;
        }
        refs.lanHubBody.setVisible(expanded);
        if (refs.lanHubToggle != null) {
            refs.lanHubToggle.setText(expanded ? LAN_EXPANDED_TEXT : LAN_COLLAPSED_TEXT);
        }
        java.awt.Container parent = refs.lanHubBody.getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
    }

    private static final String IDENTITY_COLLAPSED_TEXT = "▸ 我的身分";
    private static final String IDENTITY_EXPANDED_TEXT = "▾ 我的身分";

    /** 「傳檔」按鈕說明。 */
    public static final String PEER_TRANSFER_HINT = "挑選好友並傳送檔案或資料夾";

    /** 展開／收合「我的身分」卡片。 */
    public static void setIdentityExpanded(PeerInteractionRefs refs, boolean expanded) {
        if (refs == null || refs.identityBody == null) {
            return;
        }
        refs.identityBody.setVisible(expanded);
        if (refs.identityToggle != null) {
            refs.identityToggle.setText(expanded ? IDENTITY_EXPANDED_TEXT : IDENTITY_COLLAPSED_TEXT);
        }
        java.awt.Container parent = refs.identityBody.getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
    }

    /** 好友列：圓形頭像／首字圓圈與在線點，旁邊顯示好友名稱與狀態（#1278）。 */
    private static void installSelfPeerRowRenderer(JTable table, Font mainFont, Font boldFont) {
        Color selfBg = CandyTheme.ROW_LATEST;
        Color hoverBg = CandyTheme.ROW_HOT;
        java.util.Map<String, Icon> faces = new java.util.HashMap<>();
        final PeerFriendNameCell nameCell = new PeerFriendNameCell();
        javax.swing.table.DefaultTableCellRenderer renderer = new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    JTable tbl, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                PeerSectionHeader section = PeerSections.headerAt(tbl, row);
                if (section != null) {
                    return sectionHeaderCell(tbl, section, column, boldFont);
                }
                boolean self = isSelfPeerRow(tbl, row);
                boolean hover = !isSelected && row == hoverRow(tbl);
                boolean favoriteColumn = column == PEER_FAVORITE_COLUMN;
                boolean centerColumn = column > 0;
                boolean highContrast = isSelected || hover;
                // 離線好友整列變灰（比照傳檔對話框 FriendListItem）；本機列不灰。
                boolean offline = !self && !peerRowOnline(tbl, peerIdOf(rowDisplayId(tbl, row)));
                Component c;
                if (column == 0) {
                    String displayId = value == null ? "" : String.valueOf(value);
                    String status = peerRowStatusText(tbl, peerIdOf(displayId));
                    int colW = tbl.getColumnModel().getColumn(0).getWidth();
                    nameCell.configure(
                            colW,
                            displayId,
                            status,
                            self,
                            mainFont,
                            boldFont,
                            friendFace(tbl, row, faces),
                            highContrast,
                            PeerStatusMarquee.offset(tbl));
                    nameCell.setOffline(offline);
                    c = nameCell;
                } else {
                    JLabel label = (JLabel) super.getTableCellRendererComponent(
                            tbl, value, isSelected, hasFocus, row, column);
                    label.setFont(favoriteColumn ? UiFonts.chineseBold(16) : mainFont);
                    label.setBorder(new EmptyBorder(4, 4, 4, 4));
                    label.setIcon(null);
                    label.setIconTextGap(8);
                    label.setHorizontalAlignment(centerColumn ? SwingConstants.CENTER : SwingConstants.LEADING);
                    label.setVerticalAlignment(SwingConstants.CENTER);
                    c = label;
                }
                if (isSelected) {
                    c.setBackground(CandyTheme.ROW_SELECT);
                    c.setForeground(CandyTheme.PINK_INK);
                } else if (hover) {
                    c.setBackground(hoverBg);
                    c.setForeground(CandyTheme.PINK_INK);
                } else if (self) {
                    c.setBackground(selfBg);
                    c.setForeground(CandyTheme.INK);
                } else {
                    c.setBackground(row % 2 == 0 ? CandyTheme.ROW : CandyTheme.ROW_ALT);
                    c.setForeground(offline ? PEER_OFFLINE_INK : CandyTheme.INK);
                }
                if (c instanceof JComponent) {
                    JComponent widget = (JComponent) c;
                    widget.setOpaque(true);
                    String tip = value == null ? null : String.valueOf(value);
                    if (favoriteColumn) {
                        boolean on = PEER_FAVORITE_ON.equals(tip);
                        widget.setToolTipText(on ? "最愛（點一下取消）" : "點一下加入最愛");
                        if (on) {
                            c.setForeground(PEER_FAVORITE_GOLD);
                        } else if (!highContrast) {
                            c.setForeground(offline ? PEER_OFFLINE_INK : NightTheme.MUTED);
                        } else if (!isSelected) {
                            c.setForeground(CandyTheme.PINK_INK);
                        }
                    } else if (column == 0) {
                        // 頭貼／狀態區的 tooltip 由 JTable.getToolTipText(MouseEvent) 依 x 座標分開處理。
                        widget.setToolTipText(null);
                    }
                }
                return c;
            }
        };
        for (int col = 0; col < table.getColumnModel().getColumnCount(); col++) {
            table.getColumnModel().getColumn(col).setCellRenderer(renderer);
        }
        if (table.getClientProperty("peer.hoverInstalled") == null) {
            table.putClientProperty("peer.hoverInstalled", Boolean.TRUE);
            table.putClientProperty("peer.hover", Integer.valueOf(-1));
            java.awt.event.MouseAdapter hover = new java.awt.event.MouseAdapter() {
                @Override
                public void mouseMoved(java.awt.event.MouseEvent e) {
                    setHover(table, table.rowAtPoint(e.getPoint()));
                }

                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    setHover(table, -1);
                }
            };
            table.addMouseMotionListener(hover);
            table.addMouseListener(hover);
        }
    }

    /** 分組標題列的底色元件；「其他好友」上方畫一條清楚的分隔線。 */
    private static final class PeerSectionHeaderCell extends JComponent {
        private String text = "";
        private Color ink = Color.WHITE;
        private boolean divider;
        private Font font;

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setColor(PeerSections.headerBackground());
                g2.fillRect(0, 0, getWidth(), getHeight());
                if (divider) {
                    g2.setColor(PeerSections.dividerColor());
                    g2.fillRect(0, 0, getWidth(), 2);
                }
                if (!text.isEmpty() && font != null) {
                    g2.setFont(font);
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                            RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    FontMetrics fm = g2.getFontMetrics();
                    int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent() + (divider ? 1 : 0);
                    g2.setColor(ink);
                    g2.drawString(text, 8, y);
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private static final PeerSectionHeaderCell SECTION_CELL = new PeerSectionHeaderCell();

    private static Component sectionHeaderCell(JTable table, PeerSectionHeader section, int column, Font boldFont) {
        PeerSectionHeaderCell cell = SECTION_CELL;
        cell.text = column == 0 ? section.label() : "";
        cell.ink = section.starred ? PeerSections.starredHeaderInk() : PeerSections.otherHeaderInk();
        cell.divider = !section.starred;
        cell.font = boldFont != null ? boldFont : table.getFont();
        cell.setToolTipText(section.starred ? "加了星號的好友" : "其他好友");
        return cell;
    }

    private static void setHover(JTable table, int row) {
        Object previous = table.getClientProperty("peer.hover");
        if (previous instanceof Integer && ((Integer) previous).intValue() == row) {
            return;
        }
        table.putClientProperty("peer.hover", Integer.valueOf(row));
        table.repaint();
    }

    private static int hoverRow(JTable table) {
        Object value = table.getClientProperty("peer.hover");
        return value instanceof Integer ? ((Integer) value).intValue() : -1;
    }

    @SuppressWarnings("unchecked")
    private static Icon friendFace(JTable table, int row, java.util.Map<String, Icon> faces) {
        Object idValue = table.getValueAt(row, 0);
        String id = idValue == null ? "" : String.valueOf(idValue);
        boolean online = peerRowOnline(table, peerIdOf(id));
        boolean unread = peerRowUnread(table, peerIdOf(id));
        String encoded = "";
        Object stored = table.getClientProperty("peer.avatars");
        if (stored instanceof java.util.Map) {
            Object found = ((java.util.Map<String, String>) stored).get(peerIdOf(id));
            if (found != null) {
                encoded = String.valueOf(found);
            }
        }
        String key = peerIdOf(id) + "|" + online + "|" + unread + "|" + encoded.hashCode();
        Icon cached = faces.get(key);
        if (cached != null) {
            return cached;
        }
        Icon created = friendFaceIcon(id, encoded, online, unread);
        faces.put(key, created);
        return created;
    }

    private static String peerIdOf(String displayId) {
        String suffix = "（本機）";
        if (displayId.endsWith(suffix)) {
            return displayId.substring(0, displayId.length() - suffix.length());
        }
        return displayId;
    }

    @SuppressWarnings("unchecked")
    static boolean peerRowOnline(JTable table, String peerId) {
        Object stored = table.getClientProperty(PEER_ONLINE_CLIENT_KEY);
        if (!(stored instanceof java.util.Map)) {
            return false;
        }
        Object flag = ((java.util.Map<String, Boolean>) stored).get(peerId);
        return flag instanceof Boolean && (Boolean) flag;
    }

    @SuppressWarnings("unchecked")
    static boolean peerRowUnread(JTable table, String peerId) {
        Object stored = table.getClientProperty(PEER_UNREAD_CLIENT_KEY);
        if (!(stored instanceof java.util.Set)) {
            return false;
        }
        return ((java.util.Set<String>) stored).contains(peerId);
    }

    private static void installPeerTableHeaderRenderers(JTable table, Font boldFont) {
        javax.swing.table.TableColumnModel model = table.getColumnModel();
        for (int columnIndex = 0; columnIndex < model.getColumnCount(); columnIndex++) {
            final boolean center = columnIndex > 0;
            model.getColumn(columnIndex).setHeaderRenderer(new javax.swing.table.DefaultTableCellRenderer() {
                @Override
                public Component getTableCellRendererComponent(
                        JTable source, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                    JLabel label = (JLabel) super.getTableCellRendererComponent(
                            source, value, isSelected, hasFocus, row, column);
                    label.setOpaque(true);
                    label.setBackground(CandyTheme.HEADER);
                    label.setForeground(CandyTheme.INK);
                    label.setBorder(new EmptyBorder(6, 8, 6, 8));
                    label.setFont(boldFont);
                    label.setHorizontalAlignment(center ? SwingConstants.CENTER : SwingConstants.LEADING);
                    label.setToolTipText(center ? "最愛：點一下星號，好友會置頂" : PEER_LIST_TECH_HINT);
                    return label;
                }
            });
        }
    }

    /**
     * 後兩欄至少放下表頭（套用 NightTheme 之後的 header renderer，含左右 padding）。
     * 多出來的寬度給裝置 ID；表太窄時先縮裝置 ID（允許省略），最後才壓縮後兩欄。
     */
    private static void layoutPeerColumns(JTable table) {
        int width = table.getWidth();
        if (table.getColumnCount() != 2) {
            return;
        }
        int[] tail = new int[1];
        int tailSum = 0;
        for (int i = 0; i < tail.length; i++) {
            tail[i] = peerColumnPreferredWidth(table, i + 1);
            tailSum += tail[i];
        }
        if (width >= tailSum + 28) {
            applyPeerColumnWidths(table, width - tailSum, tail);
            return;
        }
        int[] sized = new int[tail.length];
        int budget = Math.max(0, width - 28);
        int overflow = Math.max(0, tailSum - budget);
        for (int i = 0; i < sized.length; i++) {
            sized[i] = tail[i];
        }
        for (int i = sized.length - 1; i >= 0 && overflow > 0; i--) {
            int reducible = Math.max(0, sized[i] - 28);
            int cut = Math.min(reducible, overflow);
            sized[i] -= cut;
            overflow -= cut;
        }
        int used = 0;
        for (int value : sized) {
            used += value;
        }
        applyPeerColumnWidths(table, Math.max(28, width - used), sized);
    }

    /** 表頭 renderer 的 preferred 寬。資料欄再取目前列裡最寬的一格。裝置 ID 只看表頭，剩下的寬度給它。 */
    private static int peerColumnPreferredWidth(JTable table, int columnIndex) {
        int width = peerHeaderPreferredWidth(table, columnIndex);
        if (columnIndex == 0) {
            return width;
        }
        for (int row = 0; row < table.getRowCount(); row++) {
            Component cell = table.prepareRenderer(table.getCellRenderer(row, columnIndex), row, columnIndex);
            if (cell != null) {
                width = Math.max(width, cell.getPreferredSize().width);
            }
        }
        return Math.max(28, width);
    }

    private static int peerHeaderPreferredWidth(JTable table, int columnIndex) {
        javax.swing.table.JTableHeader header = table.getTableHeader();
        if (header == null || header.getDefaultRenderer() == null) {
            return 28;
        }
        javax.swing.table.TableColumn column = table.getColumnModel().getColumn(columnIndex);
        Component painted = header.getDefaultRenderer().getTableCellRendererComponent(
                table, column.getHeaderValue(), false, false, -1, columnIndex);
        if (painted == null) {
            return 28;
        }
        return Math.max(28, painted.getPreferredSize().width);
    }

    private static void applyPeerColumnWidths(JTable table, int idWidth, int[] tail) {
        javax.swing.table.TableColumnModel model = table.getColumnModel();
        setPeerColumnWidth(model.getColumn(0), Math.max(28, idWidth));
        for (int i = 0; i < tail.length; i++) {
            setPeerColumnWidth(model.getColumn(i + 1), Math.max(28, tail[i]));
        }
    }

    private static void setPeerColumnWidth(javax.swing.table.TableColumn column, int width) {
        if (column.getWidth() != width) {
            column.setWidth(width);
        }
        if (column.getPreferredWidth() != width) {
            column.setPreferredWidth(width);
        }
    }

    @SuppressWarnings("unchecked")
    static String peerRowStatusText(JTable table, String peerId) {
        Object stored = table.getClientProperty(PEER_STATUS_TEXTS_KEY);
        if (!(stored instanceof java.util.Map)) {
            return "";
        }
        Object found = ((java.util.Map<String, String>) stored).get(peerId);
        return found == null ? "" : String.valueOf(found);
    }

    private static Icon friendFaceIcon(String id, String encoded, boolean online, boolean unread) {
        int size = 22;
        BufferedImage face = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = face.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Icon photo = null;
            if (encoded != null && !encoded.isBlank() && PeerAvatar.decode(encoded) != null) {
                photo = PeerAvatar.previewIcon(encoded, null, size);
            } else if (id != null && id.contains("（本機）")) {
                photo = PeerAvatar.previewIcon("", PeerAvatar.defaultSource(), size);
            }
            if (photo != null) {
                photo.paintIcon(null, g, 0, 0);
            } else {
                g.setColor(faceColor(id));
                g.fillOval(1, 1, size - 2, size - 2);
                g.setColor(NightTheme.INK);
                g.setFont(UiFonts.chineseBold(11));
                String letter = faceLetter(id);
                FontMetrics metrics = g.getFontMetrics();
                int x = (size - metrics.stringWidth(letter)) / 2;
                int y = (size - metrics.getHeight()) / 2 + metrics.getAscent();
                g.drawString(letter, x, y);
            }
            if (!online) {
                // 離線：頭像洗成灰白，一眼分得出來
                g.setColor(new Color(192, 192, 192, 150));
                g.fillOval(1, 1, size - 2, size - 2);
            }
            // 在線點放大（#1302）：外圈白、內圈綠（在線）或灰（離線），小尺寸下也看得清楚
            int dot = 10;
            g.setColor(Color.WHITE);
            g.fillOval(size - dot, size - dot, dot, dot);
            g.setColor(online ? new Color(0, 176, 64) : new Color(150, 150, 150));
            g.fillOval(size - dot + 1, size - dot + 1, dot - 2, dot - 2);
            g.setColor(new Color(64, 64, 64));
            g.drawOval(size - dot, size - dot, dot - 1, dot - 1);
            if (unread) {
                int badge = Math.max(7, size / 4);
                g.setColor(new Color(28, 20, 48));
                g.fillOval(0, size - badge - 1, badge + 4, badge + 4);
                g.setColor(new Color(255, 122, 168));
                g.fillOval(2, size - badge + 1, badge, badge);
            }
        } finally {
            g.dispose();
        }
        return new ImageIcon(face);
    }

    private static Color faceColor(String id) {
        int n = Math.floorMod(id.hashCode(), 4);
        if (n == 0) {
            return new Color(186, 112, 164);
        }
        if (n == 1) {
            return new Color(132, 104, 196);
        }
        if (n == 2) {
            return new Color(206, 132, 168);
        }
        return new Color(112, 92, 176);
    }

    private static String faceLetter(String id) {
        String clean = peerIdOf(id).trim();
        if (clean.isEmpty()) {
            return "?";
        }
        int point = clean.codePointAt(0);
        return new String(Character.toChars(Character.toUpperCase(point)));
    }

    private static boolean isSelfPeerRow(JTable table, int row) {
        if (table == null || row < 0 || row >= table.getRowCount()) {
            return false;
        }
        Object id = table.getValueAt(row, 0);
        return id != null && String.valueOf(id).contains("（本機）");
    }

    /** 裝置互動面板元件引用容器 */
    public static class PeerInteractionRefs {
        /** #1368 內網迷你伺服器設定（由設定頁建立，放進這裡的「內網傳檔」區）；null 時不顯示。 */
        public JPanel lanHubPanel;
        public JPanel lanHubBody;
        public JButton lanHubToggle;
        public JTable peerTable;
        public javax.swing.table.DefaultTableModel peerTableModel;
        public JScrollPane peerTableScroll;
        public JButton openChatButton;
        public JButton transferButton;
        public JButton identityToggle;
        public JPanel identityBody;
        public JLabel openChatHintLabel;
        public JButton openCloudSettingsButton;
        /** 未連線時顯示的白話說明，和「前往連線設定」一起出現（#1298）。 */
        public JLabel peerOfflineGuideLabel;
        public JLabel peerHintLabel;
        public JLabel peerStatusLabel;
        public JLabel clientIdValueLabel;
        public CompactShellPanels.WrappingLabel clientIdHintLabel;
        public JLabel avatarPreview;
        public JButton chooseAvatarButton;
        public JButton clearAvatarButton;
        public JPanel avatarRow;
        public javax.swing.JTextField statusTextField;
        public JButton statusApplyButton;
        public JButton statusCancelButton;
        public JPanel statusRow;
    }


    /**
     * 把好友列表同步說明放到狀態列與旁邊的「?」，雲端關閉時改成未啟用提示。
     */
    public static void applyPeerListHintTooltip(PeerInteractionRefs refs, boolean cloudEnabled) {
        if (refs == null) {
            return;
        }
        String tip = cloudEnabled ? PEER_LIST_SYNC_HINT : PEER_CLOUD_DISABLED_HINT;
        if (refs.peerStatusLabel != null) {
            refs.peerStatusLabel.setToolTipText(tip);
        }
        if (refs.peerHintLabel != null) {
            refs.peerHintLabel.setToolTipText(tip);
        }
    }
}
