package com.example.ui;

import com.example.AppVersion;
import com.example.model.WorkSlot;
import com.example.service.CheckInHistoryService;
import com.example.service.PeerAvatar;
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

/**
 * UI 面板工廠 — 負責建構各區塊的 Swing 面板
 * 將 UI 佈局邏輯從 App 主類別中抽離，減少構造函式臃腫度
 */
public class PanelFactory {

    /** 裝置互動分頁／面板標題 */
    public static final String PEER_TAB_LABEL = "好友與傳檔";

    /** 設定分頁的「外觀」子分頁。 */
    public static final int SETTINGS_APPEARANCE_TAB = 0;
    /** 設定分頁的「外掛」子分頁；啟用或隱藏各個外掛分頁。打開設定時預設停在這裡（#1296）。 */
    public static final int SETTINGS_PLUGINS_TAB = 1;
    /** 設定分頁的「進階連線」子分頁；雲端欄位在這一頁（選用功能，排在後面，#1296）。 */
    public static final int SETTINGS_CONNECTION_TAB = 2;
    /** 設定分頁「連線」的顯示名稱。 */
    public static final String SETTINGS_CONNECTION_TITLE = "進階連線";
    /** 好友分頁未連線時的白話引導（#1298）。 */
    public static final String PEER_OFFLINE_GUIDE =
            "連線至雲端伺服器或同事的內網迷你伺服器後，即可聊天與互傳檔案；未連線不影響本機工具與離線魚缸。";
    /** 好友分頁「前往連線設定」按鈕文字（#1298）。 */
    public static final String OPEN_CONNECTION_SETTINGS_LABEL = "前往連線設定";
    /** 雲端連線區塊最上方的選用說明（#1296）。 */
    public static final String CLOUD_OPTIONAL_NOTE =
            "選用功能：僅用於同步狀態、好友傳檔／聊天與共養魚缸；不啟用不影響本機工具、離線魚缸與程式更新。";
    /** 設定分頁的「版本」子分頁（以前叫「關於」）；版本、主程式大小與程式更新。 */
    public static final int SETTINGS_VERSION_TAB = 3;
    public static final String SETTINGS_VERSION_TITLE = "版本";

    /** 執行紀錄同時看得到的筆數。最近十筆裡先露出這幾列，其餘再捲。 */
    static final int HISTORY_VISIBLE_ROWS = 5;

    // ==================== 分組 1: 設定 ====================

    /**
     * 設定頁的子分頁：外觀、外掛、進階連線（雲端連線與中繼 Proxy）、版本（版本與程式更新）。
     * 呼叫端需透過 refs 取得元件引用。
     */
    public static JTabbedPane createServerConfigBody(ServerConfigRefs refs, Font mainFont, Font boldFont, Font fieldFont) {
        refs.heartbeatTokenField = new JPasswordField("punchclock-dev-secret");
        refs.heartbeatTokenField.setFont(fieldFont);
        refs.heartbeatTokenField.setColumns(18);
        refs.heartbeatTokenField.setToolTipText("與伺服器約定的認證 Token，需與後端設定一致；雲端連線中會鎖定，請先取消「啟用連線」再修改");
        CandyTextField.install(refs.heartbeatTokenField, true);

        refs.serverUrlCombo = RecentValuesHelper.createCombo(
                fieldFont, "http://localhost:3000",
                "心跳伺服器網址，例如 https://xxx.onrender.com；雲端連線中會鎖定，請先取消「啟用連線」再修改");
        refs.serverUrlCombo.setPrototypeDisplayValue("http://localhost:3000");
        CandyComboBox.dress(refs.serverUrlCombo);

        lockFieldHeight(refs.heartbeatTokenField);
        lockFieldHeight(refs.serverUrlCombo);

        JLabel tokenLabel = new JLabel("心跳 Token：");
        tokenLabel.setFont(mainFont);
        JLabel serverUrlLabel = new JLabel("Server 雲端網址：");
        serverUrlLabel.setFont(mainFont);

        refs.enableServerCheckBox = new CandyCheckBox("啟用連線（選用）", false);
        refs.enableServerCheckBox.setFont(boldFont);
        refs.enableServerCheckBox.setToolTipText("選用：連上雲端伺服器後才能看好友、聊天、傳檔與共養魚缸；不勾也不影響本機工具與程式更新");
        refs.trustAllSslCheckBox = new CandyCheckBox("信任所有 SSL（僅本機除錯用）", false);
        refs.trustAllSslCheckBox.setFont(mainFont);
        refs.trustAllSslCheckBox.setToolTipText("預設關閉，一般不用動。啟用雲端時會鎖定；需先取消雲端才能修改。僅本機自簽憑證除錯用。");
        refs.heartbeatStatusLabel = new CompactShellPanels.WrappingLabel("[離線] 未連線 (已停用)");
        refs.heartbeatStatusLabel.setFont(boldFont);
        refs.heartbeatStatusLabel.setForeground(NightTheme.MUTED);
        refs.heartbeatStatusLabel.setBorder(null);

        JPanel cloud = new JPanel();
        cloud.setOpaque(false);
        cloud.setLayout(new BoxLayout(cloud, BoxLayout.Y_AXIS));
        refs.cloudOptionalNote = new CompactShellPanels.WrappingLabel(CLOUD_OPTIONAL_NOTE).trackWidth();
        refs.cloudOptionalNote.setFont(UiFonts.chinesePlain(12));
        refs.cloudOptionalNote.setForeground(NightTheme.MUTED);
        refs.cloudOptionalNote.setAlignmentX(Component.LEFT_ALIGNMENT);
        cloud.add(refs.cloudOptionalNote);
        cloud.add(Box.createVerticalStrut(8));
        cloud.add(formRow(tokenLabel, refs.heartbeatTokenField));
        cloud.add(Box.createVerticalStrut(10));
        cloud.add(formRowStretch(serverUrlLabel, refs.serverUrlCombo));
        cloud.add(Box.createVerticalStrut(10));
        // #1368 啟用、信任 SSL、連線狀態各自一行，不再擠成三欄折行。
        cloud.add(leftRow(refs.enableServerCheckBox));
        cloud.add(Box.createVerticalStrut(2));
        cloud.add(leftRow(refs.trustAllSslCheckBox));
        cloud.add(Box.createVerticalStrut(4));
        ((CompactShellPanels.WrappingLabel) refs.heartbeatStatusLabel).trackWidth();
        refs.heartbeatStatusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        cloud.add(refs.heartbeatStatusLabel);
        // 中繼 Proxy 是「把這台的雲端連線分給同事」：放在雲端卡片裡當子選項。
        cloud.add(Box.createVerticalStrut(10));
        JSeparator relaySeparator = new JSeparator();
        relaySeparator.setAlignmentX(Component.LEFT_ALIGNMENT);
        relaySeparator.setMaximumSize(new Dimension(Integer.MAX_VALUE, 2));
        cloud.add(relaySeparator);
        cloud.add(Box.createVerticalStrut(6));
        cloud.add(relayProxyRow(refs, mainFont, boldFont));

        refs.updateStatusTitle = new JLabel("尚未檢查更新");
        refs.updateStatusTitle.setFont(boldFont);
        refs.updateStatusTitle.setForeground(NightTheme.MUTED);
        refs.updateStatusTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.updateStatusTitle.setMaximumSize(new Dimension(Integer.MAX_VALUE,
                refs.updateStatusTitle.getPreferredSize().height));

        refs.updateCheckedAtLabel = new JLabel("尚未檢查過");
        refs.updateCheckedAtLabel.setFont(UiFonts.chinesePlain(12));
        refs.updateCheckedAtLabel.setForeground(NightTheme.MUTED);
        refs.updateCheckedAtLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.updateCheckedAtLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE,
                refs.updateCheckedAtLabel.getPreferredSize().height));

        refs.updateStatusDetail = new JTextArea();
        refs.updateStatusDetail.setEditable(false);
        refs.updateStatusDetail.setFocusable(true);
        refs.updateStatusDetail.setOpaque(false);
        refs.updateStatusDetail.setLineWrap(true);
        refs.updateStatusDetail.setWrapStyleWord(true);
        refs.updateStatusDetail.setFont(UiFonts.chinesePlain(12));
        refs.updateStatusDetail.setForeground(NightTheme.MUTED);
        refs.updateStatusDetail.setBorder(new EmptyBorder(6, 8, 6, 8));
        refs.updateStatusDetail.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.updateStatusDetail.setText("有新版時會顯示在這裡。");
        refs.updateStatusDetail.setCaretPosition(0);

        refs.updateStatusDetailScroll = new JScrollPane(refs.updateStatusDetail);
        refs.updateStatusDetailScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.updateStatusDetailScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        refs.updateStatusDetailScroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        int notesHeight = 148;
        refs.updateStatusDetailScroll.setPreferredSize(new Dimension(10, notesHeight));
        refs.updateStatusDetailScroll.setMinimumSize(new Dimension(0, 96));
        refs.updateStatusDetailScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, notesHeight));
        markCandyScroll(refs.updateStatusDetailScroll);

        refs.checkUpdateButton = candyButton("檢查更新", CandyButton.Variant.SECONDARY, mainFont,
                "檢查有沒有新版本；沒連雲端時直接查 GitHub Releases");
        refs.applyUpdateButton = candyButton("現在更新", CandyButton.Variant.PRIMARY, boldFont,
                "下載並重新啟動。設定與排程會保留。");
        refs.applyUpdateButton.setEnabled(false);
        refs.applyUpdateButton.setVisible(false);

        JPanel updateActions = wrappingButtonRow(refs.checkUpdateButton, refs.applyUpdateButton);

        // 「版本」卡片（#1368）：版本號一次、灰色的建置／大小一行、更新狀態＋上次檢查、更新說明（有內容才顯示）、按鈕。
        JLabel appVersionLabel = new JLabel("v" + AppVersion.VERSION);
        appVersionLabel.setFont(UiFonts.chineseBold(16));
        appVersionLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.coreBuildLabel = new JLabel(coreBuildLine(
                FileSizes.sizeOf(com.example.service.ClientUpdateInstaller.runningJar()),
                AppVersion.SOURCE_DIGEST, AppVersion.timeLabel()));
        refs.coreBuildLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.coreBuildLabel.setFont(UiFonts.chinesePlain(12));
        refs.coreBuildLabel.setForeground(NightTheme.MUTED);
        if (!AppVersion.SOURCE_DIGEST.isEmpty()) {
            refs.coreBuildLabel.setToolTipText("原始碼摘要 " + AppVersion.SOURCE_DIGEST + "（點一下複製）");
            refs.coreBuildLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            refs.coreBuildLabel.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    try {
                        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                                new java.awt.datatransfer.StringSelection(AppVersion.SOURCE_DIGEST), null);
                        refs.coreBuildLabel.setToolTipText("已複製原始碼摘要 " + AppVersion.SOURCE_DIGEST);
                    } catch (RuntimeException ignored) {
                        // 沒有剪貼簿（headless）就算了
                    }
                }
            });
        }

        JPanel statusLine = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        statusLine.setOpaque(false);
        statusLine.add(refs.updateStatusTitle);
        statusLine.add(Box.createHorizontalStrut(8));
        statusLine.add(refs.updateCheckedAtLabel);
        pinRow(statusLine);
        refs.updateStatusTitle.setMaximumSize(null);
        refs.updateCheckedAtLabel.setMaximumSize(null);
        // 一開始沒有說明可看：整塊白框收起來，有新版或外掛提示時才出現。
        refs.updateStatusDetail.setText("");
        refs.updateStatusDetailScroll.setVisible(false);

        JPanel updates = fittingColumn();
        updates.add(appVersionLabel);
        updates.add(Box.createVerticalStrut(2));
        updates.add(refs.coreBuildLabel);
        updates.add(Box.createVerticalStrut(8));
        updates.add(statusLine);
        updates.add(Box.createVerticalStrut(6));
        updates.add(refs.updateStatusDetailScroll);
        updates.add(Box.createVerticalStrut(8));
        updates.add(updateActions);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(UiFonts.chineseBold(13));
        tabs.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);
        tabs.setUI(new BasicTabbedPaneUI());
        tabs.setOpaque(false);
        tabs.setBackground(new Color(0, 0, 0, 0));
        tabs.addTab("外觀", settingsPage(
                settingsSection("首頁插圖", boldFont,
                        refs.homeIllustrationGallery = new HomeIllustrationGalleryPanel(mainFont, boldFont)),
                settingsSection("進階", boldFont, advancedRow(refs, mainFont, boldFont))));
        refs.pluginSettingsPanel = new PluginSettingsPanel(mainFont, boldFont);
        tabs.addTab("外掛", settingsPage(
                settingsSection("已安裝的外掛", boldFont, refs.pluginSettingsPanel)));
        tabs.addTab(SETTINGS_CONNECTION_TITLE, settingsPage(
                settingsSection("雲端連線", boldFont, cloud)));
        // #1368 內網迷你伺服器不經雲端，設定搬到「好友與傳檔」分頁的「內網傳檔」區，跟雲端分開才不會搞混。
        refs.lanHubPanel = lanHubRow(refs, mainFont, boldFont);
        tabs.addTab(SETTINGS_VERSION_TITLE, settingsPage(
                settingsSection("版本與更新", boldFont, updates)));
        tabs.setToolTipTextAt(SETTINGS_CONNECTION_TAB, "選用：雲端連線（含分享給同事的中繼 Proxy），不設定也能用本機工具與更新");
        tabs.setToolTipTextAt(SETTINGS_APPEARANCE_TAB, "首頁插圖與進階選項");
        tabs.setToolTipTextAt(SETTINGS_PLUGINS_TAB, "開啟或隱藏各個外掛分頁");
        tabs.setToolTipTextAt(SETTINGS_VERSION_TAB, "版本、主程式大小與程式更新");
        tabs.setSelectedIndex(SETTINGS_PLUGINS_TAB);
        return tabs;
    }

    /** 版本卡片的灰色小字：「主程式 2.8 MB · 建置 a1b2c3d」；讀不到的部分省略。 */
    static String coreBuildLine(long jarBytes, String digest) {
        return coreBuildLine(jarBytes, digest, "");
    }

    /** 同上，再接提交時間：「主程式 2.8 MB · 建置 a1b2c3d · 2026-12-05 12:27」。 */
    static String coreBuildLine(long jarBytes, String digest, String time) {
        String base = coreBuildLineBase(jarBytes, digest);
        String t = time == null ? "" : time.trim();
        if (t.isEmpty()) {
            return base;
        }
        return base.isEmpty() ? t : base + " · " + t;
    }

    private static String coreBuildLineBase(long jarBytes, String digest) {
        StringBuilder sb = new StringBuilder();
        if (jarBytes >= 0) {
            sb.append("主程式 ").append(FileSizes.format(jarBytes));
        }
        String d = digest == null ? "" : digest.trim();
        if (!d.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append("建置 ").append(d, 0, Math.min(7, d.length()));
        }
        return sb.toString();
    }

    /** 子分頁內容貼在上方，下方留白，背景圖才透得出來。 */
    private static JPanel settingsPage(JComponent... sections) {
        JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setBorder(new EmptyBorder(4, 4, 12, 8));
        boolean first = true;
        for (JComponent section : sections) {
            if (!first) {
                stack.add(Box.createVerticalStrut(12));
            }
            first = false;
            stack.add(section);
        }
        JPanel page = new JPanel(new BorderLayout());
        page.setOpaque(false);
        page.add(stack, BorderLayout.NORTH);
        return page;
    }

    /** 設定區的圓角卡片。標題畫在框上，內容貼在標題下面。 */
    private static JPanel settingsSection(String title, Font titleFont, JComponent body) {
        CandyPanel section = new CandyPanel(title, titleFont);
        section.setLayout(new BorderLayout());
        section.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.setAlignmentX(Component.LEFT_ALIGNMENT);
        section.add(body, BorderLayout.CENTER);
        return section;
    }

    /** 中繼 Proxy 沒在跑時的說明。 */
    public static final String RELAY_IDLE_HELP =
            "同事連不到雲端、但連得到你這台時使用：勾選後，同事把「Server 雲端網址」改成 http://你的IP:埠號，"
                    + "你的 App 會幫忙轉到雲端。";
    /** 雲端連線沒啟用時，中繼 Proxy 的灰色提示。 */
    public static final String RELAY_NEEDS_CLOUD = "要先勾選「啟用連線」才能分享給同事。";

    /** 雲端卡片裡的子選項：中繼 Proxy（#1368 從獨立卡片搬進來）。 */
    private static JPanel relayProxyRow(ServerConfigRefs refs, Font mainFont, Font boldFont) {
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setAlignmentX(Component.LEFT_ALIGNMENT);

        refs.relayEnabledCheckBox = new CandyCheckBox("分享這台的雲端連線給同事（中繼 Proxy）", false);
        refs.relayEnabledCheckBox.setFont(mainFont);
        refs.relayEnabledCheckBox.setToolTipText("進階，一般不用動。讓區網內連不到雲端的同事，把 Server 網址設成你的 IP，透過你連到雲端");

        JLabel portLabel = new JLabel("埠號：");
        portLabel.setFont(mainFont);
        refs.relayPortSpinner = new JSpinner(new SpinnerNumberModel(8888, 1024, 65535, 1));
        refs.relayPortSpinner.setFont(mainFont);
        refs.relayPortSpinner.setToolTipText("中繼服務監聽的埠號（預設 8888）");
        // 埠號不要千分位（以前顯示成「8,888」）。
        refs.relayPortSpinner.setEditor(new JSpinner.NumberEditor(refs.relayPortSpinner, "#"));
        JComponent editor = refs.relayPortSpinner.getEditor();
        if (editor instanceof JSpinner.DefaultEditor) {
            JTextField portField = ((JSpinner.DefaultEditor) editor).getTextField();
            portField.setColumns(5);
            CandyTextField.install(portField, true);
        }

        refs.relayStatusLabel = new JLabel("未啟動");
        refs.relayStatusLabel.setFont(mainFont);
        refs.relayStatusLabel.setForeground(NightTheme.MUTED);

        JPanel portRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        portRow.setOpaque(false);
        portRow.add(portLabel);
        portRow.add(refs.relayPortSpinner);
        portRow.add(refs.relayStatusLabel);
        pinRow(portRow);
        portRow.setBorder(new EmptyBorder(0, 18, 0, 0));
        portRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        refs.relayHelpLabel = new CompactShellPanels.WrappingLabel(RELAY_IDLE_HELP).trackWidth();
        refs.relayHelpLabel.setFont(UiFonts.chinesePlain(12));
        refs.relayHelpLabel.setForeground(NightTheme.MUTED);
        refs.relayHelpLabel.setBorder(new EmptyBorder(0, 26, 0, 0));
        refs.relayHelpLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        column.add(leftRow(refs.relayEnabledCheckBox));
        column.add(Box.createVerticalStrut(4));
        column.add(portRow);
        column.add(Box.createVerticalStrut(4));
        column.add(refs.relayHelpLabel);
        return column;
    }

    /** 單一元件靠左的一列（高度固定）。 */
    private static JPanel leftRow(JComponent c) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.add(c);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        pinRow(row);
        return row;
    }

    /** #1297 內網迷你伺服器：預設關閉，與中繼 Proxy 互斥；狀態只安靜顯示在這裡。 */
    private static JPanel lanHubRow(ServerConfigRefs refs, Font mainFont, Font boldFont) {
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setAlignmentX(Component.LEFT_ALIGNMENT);

        refs.lanHubEnabledCheckBox = new CandyCheckBox("啟用內網迷你伺服器", false);
        refs.lanHubEnabledCheckBox.setFont(boldFont);
        refs.lanHubEnabledCheckBox.setToolTipText("進階，一般不用動。同事把 Server 網址改成你的區網網址，"
                + "心跳與訊息只在公司內網，不經外網。與「進階連線」裡的中繼 Proxy 二選一");

        JLabel portLabel = new JLabel("埠號：");
        portLabel.setFont(mainFont);
        refs.lanHubPortSpinner = new JSpinner(new SpinnerNumberModel(17380, 1024, 65535, 1));
        refs.lanHubPortSpinner.setFont(mainFont);
        refs.lanHubPortSpinner.setToolTipText("內網迷你伺服器監聽的埠號（預設 17380）");
        refs.lanHubPortSpinner.setEditor(new JSpinner.NumberEditor(refs.lanHubPortSpinner, "#"));
        JComponent editor = refs.lanHubPortSpinner.getEditor();
        if (editor instanceof JSpinner.DefaultEditor) {
            JTextField portField = ((JSpinner.DefaultEditor) editor).getTextField();
            portField.setColumns(5);
            CandyTextField.install(portField, true);
        }
        refs.lanHubStatusLabel = new JLabel("未啟動");
        refs.lanHubStatusLabel.setFont(mainFont);
        refs.lanHubStatusLabel.setForeground(NightTheme.MUTED);

        JLabel urlLabel = new JLabel("網址：");
        urlLabel.setFont(mainFont);
        refs.lanHubUrlField = new JTextField(16);
        refs.lanHubUrlField.setEditable(false);
        refs.lanHubUrlField.setFont(mainFont);
        CandyTextField.install(refs.lanHubUrlField, false);
        JLabel tokenLabel = new JLabel("Token：");
        tokenLabel.setFont(mainFont);
        // #1368 Token 預設遮起來；按「顯示」才看得到，「複製網址與 Token」照樣複製完整內容。
        JPasswordField tokenField = new JPasswordField(12);
        refs.lanHubTokenField = tokenField;
        refs.lanHubTokenField.setEditable(false);
        refs.lanHubTokenField.setFont(mainFont);
        refs.lanHubTokenField.setToolTipText("同事的「心跳 Token」要填這組；第一次啟用時自動產生");
        CandyTextField.install(refs.lanHubTokenField, false);
        char echo = tokenField.getEchoChar() == 0 ? '•' : tokenField.getEchoChar();
        tokenField.setEchoChar(echo);
        refs.lanHubShowTokenButton = new JToggleButton("顯示");
        refs.lanHubShowTokenButton.setFont(UiFonts.chinesePlain(12));
        refs.lanHubShowTokenButton.setFocusable(false);
        refs.lanHubShowTokenButton.setToolTipText("顯示／遮住 Token");
        refs.lanHubShowTokenButton.addActionListener(e -> {
            boolean show = refs.lanHubShowTokenButton.isSelected();
            tokenField.setEchoChar(show ? (char) 0 : echo);
            refs.lanHubShowTokenButton.setText(show ? "遮住" : "顯示");
        });
        refs.lanHubCopyButton = candyButton("複製網址與 Token", CandyButton.Variant.SECONDARY, mainFont,
                "複製後貼給同事：Server 網址填網址，心跳 Token 填 Token");
        refs.lanHubCopyButton.setEnabled(false);

        JPanel enableRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        enableRow.setOpaque(false);
        enableRow.add(refs.lanHubEnabledCheckBox);
        JPanel portRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        portRow.setOpaque(false);
        portRow.add(portLabel);
        portRow.add(refs.lanHubPortSpinner);
        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        statusRow.setOpaque(false);
        statusRow.add(refs.lanHubStatusLabel);
        // 標籤在上、欄位吃滿寬度，避免窄視窗時欄位折到下一列並蓋住 Token 標籤。
        JPanel urlRow = formRowStretch(urlLabel, refs.lanHubUrlField);
        JPanel tokenField2 = new JPanel(new BorderLayout(6, 0));
        tokenField2.setOpaque(false);
        tokenField2.add(refs.lanHubTokenField, BorderLayout.CENTER);
        tokenField2.add(refs.lanHubShowTokenButton, BorderLayout.EAST);
        JPanel tokenRow = formRowStretch(tokenLabel, tokenField2);
        // 按鈕獨立一列，避免窄視窗時被下方說明框蓋住。
        JPanel copyRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        copyRow.setOpaque(false);
        copyRow.add(refs.lanHubCopyButton);
        pinRow(enableRow);
        pinRow(portRow);
        pinRow(statusRow);
        pinRow(copyRow);

        refs.lanHubHelpArea = new FittingTextArea();
        refs.lanHubHelpArea.setEditable(false);
        refs.lanHubHelpArea.setLineWrap(true);
        refs.lanHubHelpArea.setWrapStyleWord(true);
        refs.lanHubHelpArea.setFont(UiFonts.chinesePlain(12));
        CandyTextField.dressArea(refs.lanHubHelpArea);
        refs.lanHubHelpArea.setForeground(NightTheme.MUTED);
        refs.lanHubHelpArea.setText("完全不經雲端，只在公司內網：同事把「Server 雲端網址」填上面的網址、"
                + "「心跳 Token」填 Token。支援線上同事、文字／圖片訊息與直傳檔案；資料只放記憶體，關掉就清空。");
        fitRelayHelp(refs.lanHubHelpArea);
        refs.lanHubHelpArea.setColumns(18);
        refs.lanHubHelpArea.setAlignmentX(Component.LEFT_ALIGNMENT);

        column.add(enableRow);
        column.add(Box.createVerticalStrut(4));
        column.add(portRow);
        column.add(Box.createVerticalStrut(4));
        column.add(statusRow);
        column.add(Box.createVerticalStrut(4));
        column.add(urlRow);
        column.add(Box.createVerticalStrut(4));
        column.add(tokenRow);
        column.add(Box.createVerticalStrut(4));
        column.add(copyRow);
        column.add(Box.createVerticalStrut(4));
        column.add(refs.lanHubHelpArea);
        return column;
    }

    /** 外觀 → 進階：按 ✕ 的行為、Dock 圖示。 */
    private static JPanel advancedRow(ServerConfigRefs refs, Font mainFont, Font boldFont) {
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel closeTitle = new JLabel("按視窗 ✕ 時");
        closeTitle.setFont(boldFont);
        refs.closeActionCombo = new JComboBox<>(new String[] {
                CloseAction.ASK.label(), CloseAction.EXIT.label(), CloseAction.MINI.label()});
        refs.closeActionCombo.setFont(mainFont);
        refs.closeActionCombo.setToolTipText("選「每次詢問」會在按 ✕ 時問你要結束程式還是收成桌鐘");
        refs.closeActionCombo.setPrototypeDisplayValue("每次詢問");
        CandyComboBox.install(refs.closeActionCombo);
        lockComboSize(refs.closeActionCombo, 150);
        JPanel closeLine = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        closeLine.setOpaque(false);
        closeLine.add(closeTitle);
        closeLine.add(refs.closeActionCombo);
        JLabel closeHint = new CompactShellPanels.WrappingLabel(
                "預設每次詢問。「收成桌鐘」會讓程式縮成桌面小鐘繼續執行，排程與連線不中斷。");
        closeHint.setFont(mainFont);
        closeHint.setForeground(NightTheme.MUTED);
        closeLine.setAlignmentX(Component.LEFT_ALIGNMENT);
        closeHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        column.add(closeLine);
        column.add(Box.createVerticalStrut(4));
        column.add(closeHint);
        column.add(Box.createVerticalStrut(12));
        column.add(dockIconSwimsuitRow(refs, mainFont, boldFont));
        return column;
    }

    private static JPanel dockIconSwimsuitRow(ServerConfigRefs refs, Font mainFont, Font boldFont) {
        refs.dockIconSwimsuitSwitch = new CandySwitch();
        refs.dockIconSwimsuitSwitch.setSelected(false);
        refs.dockIconSwimsuitSwitch.setFont(boldFont);
        refs.dockIconSwimsuitSwitch.getAccessibleContext().setAccessibleName("Dock 圖示泳裝角色");
        String tip = "開啟後 Dock／工作列圖示改為泳裝角色（B 款：月光薄荷綠半身泳裝）。";
        refs.dockIconSwimsuitSwitch.setToolTipText(tip);

        JLabel title = new JLabel("泳裝角色 Dock 圖示");
        title.setFont(boldFont);
        title.setLabelFor(refs.dockIconSwimsuitSwitch);
        title.setToolTipText(tip);
        title.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        title.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (refs.dockIconSwimsuitSwitch.isEnabled()) {
                    refs.dockIconSwimsuitSwitch.doClick();
                }
            }
        });

        JLabel hint = new CompactShellPanels.WrappingLabel(
                "把 Dock／工作列的程式圖示換成泳裝角色，切換後立刻更新；有好友未讀時角標仍會疊在圖示上。");
        hint.setFont(mainFont);
        hint.setForeground(NightTheme.MUTED);

        JPanel line = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        line.setOpaque(false);
        line.add(refs.dockIconSwimsuitSwitch);
        line.add(title);

        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setAlignmentX(Component.LEFT_ALIGNMENT);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);
        column.add(line);
        column.add(Box.createVerticalStrut(4));
        column.add(hint);
        return column;
    }

    /** 說明只有幾行，依折行後的實際高度撐開，不另開捲動。文字或寬度變了要重算。 */
    public static void fitRelayHelp(JTextArea area) {
        if (area == null) {
            return;
        }
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        if (area.getColumns() <= 0) {
            area.setColumns(18);
        }
        if (area instanceof FittingTextArea) {
            ((FittingTextArea) area).watchResize();
            Container parent = area.getParent();
            if (parent != null) {
                parent.revalidate();
            }
            return;
        }
        ensureRelayHelpRefit(area);
        applyRelayHelpHeight(area);
    }

    /**
     * 高度跟父層目前的寬度走，不把上次量到的像素鎖死。
     * 父層在排版前就先被設好寬度，這時算出的行數才跟畫出來的一樣。
     */
    static final class FittingTextArea extends JTextArea {
        private boolean watching;

        @Override
        public void setBounds(int x, int y, int width, int height) {
            // 只使用排版給的範圍，不可自行長高蓋住上方的按鈕列。
            super.setBounds(x, y, width, height);
        }

        @Override
        public Dimension getPreferredSize() {
            int width = measureWidth();
            return new Dimension(10, measureHeight(width));
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, measureHeight(measureWidth()));
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, measureHeight(measureWidth()));
        }

        void watchResize() {
            if (watching) {
                return;
            }
            watching = true;
            addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    int width = measureWidth();
                    Object seen = getClientProperty("fit.width");
                    if (seen instanceof Integer && (Integer) seen == width) {
                        return;
                    }
                    putClientProperty("fit.width", width);
                    Container parent = getParent();
                    if (parent != null) {
                        parent.revalidate();
                    }
                }
            });
        }

        private int measureWidth() {
            Container parent = getParent();
            if (parent != null && parent.getWidth() > 1 && parent.getWidth() < 10000) {
                Insets insets = parent.getInsets();
                int inner = parent.getWidth() - insets.left - insets.right;
                if (inner > 1) {
                    return inner;
                }
            }
            if (getWidth() > 1 && getWidth() < 10000) {
                return getWidth();
            }
            int columns = Math.max(1, getColumns());
            return Math.min(240, Math.max(160, columns * 8));
        }

        private int measureHeight(int width) {
            if (getUI() == null) {
                return 48;
            }
            Insets insets = getInsets();
            int inner = Math.max(8, width - insets.left - insets.right);
            View root = getUI().getRootView(this);
            root.setSize(inner, Integer.MAX_VALUE);
            int textH = (int) Math.ceil(root.getPreferredSpan(View.Y_AXIS));
            return Math.max(36, textH + insets.top + insets.bottom + 8);
        }
    }

    private static void ensureRelayHelpRefit(JTextArea area) {
        if (Boolean.TRUE.equals(area.getClientProperty("relayHelpListener"))) {
            return;
        }
        area.putClientProperty("relayHelpListener", Boolean.TRUE);
        area.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                applyRelayHelpHeight(area);
            }
        });
    }

    /**
     * 清掉上次鎖死的 preferred size，再用目前寬度量折行高度。
     * 否則第二次呼叫會一直拿到舊高度，長文被裁掉。
     */
    private static void applyRelayHelpHeight(JTextArea area) {
        if (area == null || Boolean.TRUE.equals(area.getClientProperty("relayHelpBusy"))) {
            return;
        }
        int width = area.getWidth();
        if (width <= 1 && area.getParent() != null && area.getParent().getWidth() > 1) {
            Insets parentInsets = area.getParent().getInsets();
            width = area.getParent().getWidth() - parentInsets.left - parentInsets.right;
        }
        if (width <= 1) {
            int columns = Math.max(1, area.getColumns());
            width = Math.min(300, Math.max(160, columns * 9));
        }
        String token = width + "\n" + area.getText();
        if (token.equals(area.getClientProperty("relayHelpToken"))) {
            return;
        }
        area.putClientProperty("relayHelpBusy", Boolean.TRUE);
        try {
            area.setPreferredSize(null);
            area.setMinimumSize(null);
            area.setMaximumSize(null);
            Insets insets = area.getInsets();
            int inner = Math.max(8, width - insets.left - insets.right);
            View root = area.getUI().getRootView(area);
            root.setSize(inner, Integer.MAX_VALUE);
            int textH = (int) Math.ceil(root.getPreferredSpan(View.Y_AXIS));
            int height = Math.max(36, textH + insets.top + insets.bottom + 8);
            area.setMinimumSize(new Dimension(0, height));
            area.setPreferredSize(new Dimension(width, height));
            area.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
            area.putClientProperty("relayHelpToken", token);
            Container parent = area.getParent();
            if (parent != null) {
                parent.revalidate();
            }
        } finally {
            area.putClientProperty("relayHelpBusy", Boolean.FALSE);
        }
    }

    /** 設定分頁的元件引用容器 */
    public static class ServerConfigRefs {
        public JComboBox<String> serverUrlCombo;
        public JPasswordField heartbeatTokenField;
        public JCheckBox enableServerCheckBox;
        public JCheckBox trustAllSslCheckBox;
        public JLabel updateStatusTitle;
        public JLabel updateCheckedAtLabel;
        /** 版本卡片的「主程式 2.8 MB · 建置 a1b2c3d」。 */
        public JLabel coreBuildLabel;
        public JTextArea updateStatusDetail;
        public JScrollPane updateStatusDetailScroll;
        public JButton checkUpdateButton;
        public JButton applyUpdateButton;
        public JLabel heartbeatStatusLabel;
        public JLabel cloudOptionalNote;
        /** #1368 首頁插圖圖庫（伺服器清單，勾選下載）。 */
        public HomeIllustrationGalleryPanel homeIllustrationGallery;
        public JToggleButton checkInUiVisibleSwitch;
        public JToggleButton dockIconSwimsuitSwitch;
        public JComboBox<String> closeActionCombo;
        public PluginSettingsPanel pluginSettingsPanel;
        // 中繼 Proxy
        public JCheckBox relayEnabledCheckBox;
        public JSpinner relayPortSpinner;
        public JLabel relayStatusLabel;
        /** 中繼 Proxy 說明（灰字、依寬度折行）。 */
        public CompactShellPanels.WrappingLabel relayHelpLabel;
        /** #1297 內網迷你伺服器 */
        public JCheckBox lanHubEnabledCheckBox;
        public JSpinner lanHubPortSpinner;
        public JLabel lanHubStatusLabel;
        public JTextField lanHubUrlField;
        public JTextField lanHubTokenField;
        public JButton lanHubCopyButton;
        public JTextArea lanHubHelpArea;
        /** Token 預設遮起來，按「顯示」才看得到。 */
        public JToggleButton lanHubShowTokenButton;
        /** 整個內網迷你伺服器設定區；放在「好友與傳檔」分頁的「內網傳檔」裡（#1368）。 */
        public JPanel lanHubPanel;
    }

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

        String[] workerOptions = {"company-worker", "company-worker2", "company-worker3", "company-worker4"};
        refs.clientIdCombo = new JComboBox<>(workerOptions);
        refs.clientIdCombo.setEditable(true);
        refs.clientIdCombo.setFont(mainFont);
        refs.clientIdCombo.setPrototypeDisplayValue("company-worker4");
        refs.clientIdCombo.setToolTipText(
                "好友看到的本機名稱。可下拉選擇或自行輸入；雲端連線中也可直接修改。"
                        + " 按 Enter 或確認後立即生效並儲存，Esc 或取消會還原");
        CandyComboBox.install(refs.clientIdCombo);
        Component idEditor = refs.clientIdCombo.getEditor().getEditorComponent();
        if (idEditor != null) {
            idEditor.setFont(mainFont);
        }
        int idHeight = Math.max(refs.clientIdCombo.getPreferredSize().height, 30);
        refs.clientIdCombo.putClientProperty("flex", Boolean.TRUE);
        refs.clientIdCombo.setMinimumSize(new Dimension(0, idHeight));
        refs.clientIdCombo.setPreferredSize(new Dimension(148, idHeight));
        refs.clientIdCombo.setMaximumSize(new Dimension(168, idHeight));

        refs.clientIdApplyButton = ConfirmEditSupport.confirmButton(mainFont);
        refs.clientIdApplyButton.setEnabled(false);
        refs.clientIdCancelButton = ConfirmEditSupport.cancelButton(mainFont);
        refs.clientIdCancelButton.setEnabled(false);
        ConfirmEditSupport.bindEscape(refs.clientIdCombo, () -> refs.clientIdCancelButton.doClick());
        JLabel idLabel = new JLabel("裝置 ID：");
        idLabel.setFont(mainFont);
        JPanel idRow = PanelFactoryFormLayout.shrinkRow(4);
        idRow.add(idLabel);
        idRow.add(refs.clientIdCombo);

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

        // 我的身分：裝置 ID、大頭照、狀態收成可收合卡片，預設收合。
        refs.identityBody = new JPanel();
        refs.identityBody.setLayout(new BoxLayout(refs.identityBody, BoxLayout.Y_AXIS));
        refs.identityBody.setOpaque(false);
        refs.identityBody.setBorder(new EmptyBorder(4, 0, 4, 0));
        idRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        avatarRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.identityBody.add(idRow);
        refs.identityBody.add(Box.createVerticalStrut(6));
        refs.identityBody.add(avatarRow);
        refs.identityBody.add(Box.createVerticalStrut(6));
        refs.identityBody.add(statusRow);
        refs.identityBody.setVisible(false);

        refs.identityToggle = new CandyButton(
                IDENTITY_COLLAPSED_TEXT, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        refs.identityToggle.setFont(boldFont);
        refs.identityToggle.setName("identityToggle");
        refs.identityToggle.setToolTipText("自己的裝置 ID、大頭照與狀態（點一下展開／收合）");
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
        public JComboBox<String> clientIdCombo;
        public JButton clientIdApplyButton;
        public JButton clientIdCancelButton;
        public JLabel avatarPreview;
        public JButton chooseAvatarButton;
        public JButton clearAvatarButton;
        public JPanel avatarRow;
        public javax.swing.JTextField statusTextField;
        public JButton statusApplyButton;
        public JButton statusCancelButton;
        public JPanel statusRow;
    }

    // ==================== 分組 2: 上班排程 ====================

    public static JPanel createSlotPanel(SlotPanelRefs refs, Font mainFont, Font boldFont, Font fieldFont) {
        JPanel root = new JPanel(new GridBagLayout());
        root.setOpaque(false);
        root.setBorder(new EmptyBorder(2, 2, 4, 2));

        JPanel sharedContent = new JPanel();
        sharedContent.setOpaque(false);
        sharedContent.setLayout(new BoxLayout(sharedContent, BoxLayout.Y_AXIS));

        refs.urlCombo = RecentValuesHelper.createCombo(
                fieldFont, "https://www.msn.com/zh-tw",
                "目標頁面的完整網址；已啟用槽位會使用啟用當下鎖定的值，此欄位供下次啟用或「立即執行」");
        CandyComboBox.dress(refs.urlCombo);
        refs.urlCombo.setPrototypeDisplayValue("https://www.msn.com/zh-tw");
        refs.buttonIdCombo = RecentValuesHelper.createCombo(
                fieldFont, "finance",
                "要點擊的按鈕 ID 或 CSS 選擇器；已啟用槽位使用啟用當下鎖定的值");
        CandyComboBox.dress(refs.buttonIdCombo);
        refs.buttonIdCombo.setPrototypeDisplayValue("#finance");
        refs.browserCombo = new JComboBox<>(BrowserChoices.BROWSER_OPTIONS);
        refs.browserCombo.setFont(fieldFont);
        refs.browserCombo.setPrototypeDisplayValue("Chromium（內建）");
        CandyComboBox.install(refs.browserCombo);
        BrowserChoices.attachBrowserTooltips(refs.browserCombo);
        refs.executeNowButton = new CandyButton("立即執行", CandyButton.Variant.PRIMARY, CandyButton.Size.MEDIUM);
        refs.executeNowButton.setFont(boldFont);
        refs.executeNowButton.setToolTipText("使用上方共用設定立即測試，不會變更已啟用槽位的鎖定設定");

        lockFieldHeight(refs.urlCombo);
        sharedContent.add(formRowStretch(labeled(mainFont, "目標網址："), refs.urlCombo));
        sharedContent.add(Box.createVerticalStrut(14));
        sharedContent.add(selectorBrowserActionRow(mainFont, fieldFont,
                refs.buttonIdCombo, refs.browserCombo, refs.executeNowButton));

        JPanel shared = createCollapsibleGroupPanel("共用排程設定", sharedContent, boldFont, false);

        refs.skipDatesButton = new CandyButton("跳過日期", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        refs.skipDatesButton.setFont(mainFont);
        refs.skipDatesButton.setToolTipText("指定日期不執行；時分維持原設定");

        refs.workIn = createSlotCard(WorkSlot.WORK_IN_NAME, mainFont, boldFont, refs.skipDatesButton);

        GridBagConstraints rootGbc = new GridBagConstraints();
        rootGbc.gridx = 0;
        rootGbc.weightx = 1.0;
        rootGbc.fill = GridBagConstraints.HORIZONTAL;
        rootGbc.insets = new Insets(0, 0, 12, 0);

        rootGbc.gridy = 0;
        root.add(shared, rootGbc);
        rootGbc.gridy = 1;
        rootGbc.insets = new Insets(4, 0, 12, 0);
        root.add(refs.workIn.panel, rootGbc);

        return root;
    }

    /**
     * 打卡歷史簡易列表（最近 5～10 筆），放在排程卡片下方。
     */
    public static JPanel createCheckInHistoryPanel(
            CheckInHistoryRefs refs, Font mainFont, Font boldFont) {
        JPanel panel = new CandyPanel(
                "執行記錄（最近 " + CheckInHistoryService.MAX_ENTRIES + " 筆）", boldFont);
        panel.setLayout(new BorderLayout(0, 10));

        refs.listModel = new DefaultListModel<>();
        refs.historyList = new CandyHistoryColumns.View(refs.listModel);
        refs.historyList.setFont(mainFont);
        refs.historyList.setVisibleRowCount(HISTORY_VISIBLE_ROWS);
        refs.historyList.setToolTipText("本機最近排程成功／失敗紀錄（不含取消）");

        JPanel historyBody = CandyHistoryColumns.wrapWithDetail(refs.historyList);
        JScrollPane scroll = new JScrollPane(historyBody);
        CandyHistoryColumns.attach(scroll, boldFont);
        // 欄位在格子裡省略，完整內容在提示。不要為了長字把整頁撐寬。
        // 高度含欄位標題，整頁仍一起捲；標題若算進列高，畫面上就只剩一筆。
        int rowHeight = refs.historyList.getFixedCellHeight();
        int header = scroll.getColumnHeader() == null
                ? 0
                : scroll.getColumnHeader().getPreferredSize().height;
        scroll.setPreferredSize(new Dimension(120, header + rowHeight * HISTORY_VISIBLE_ROWS));
        scroll.setMinimumSize(new Dimension(80, header + rowHeight * 4));
        panel.add(scroll, BorderLayout.CENTER);

        refs.emptyLabel = new CompactShellPanels.WrappingLabel(
                "尚無執行紀錄；排程或「立即執行」完成後會顯示在此");
        refs.emptyLabel.setHorizontalAlignment(SwingConstants.LEFT);
        refs.emptyLabel.setFont(mainFont);
        refs.emptyLabel.setForeground(NightTheme.MUTED);

        JPanel south = new JPanel();
        south.setOpaque(false);
        south.setLayout(new BoxLayout(south, BoxLayout.Y_AXIS));
        south.setBorder(new EmptyBorder(6, 0, 4, 0));
        refs.emptyLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        south.add(refs.emptyLabel);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actions.setOpaque(false);
        refs.clearButton = new CandyButton("清除紀錄", CandyButton.Variant.DANGER, CandyButton.Size.MEDIUM);
        refs.clearButton.setFont(boldFont);
        refs.clearButton.setToolTipText("清空本機執行歷史（不影響目前排程）");
        actions.add(refs.clearButton);
        pinRow(actions);
        south.add(actions);
        panel.add(south, BorderLayout.SOUTH);

        return panel;
    }

    public static class CheckInHistoryRefs {
        public DefaultListModel<String> listModel;
        public CandyHistoryColumns.View historyList;
        public JLabel emptyLabel;
        public JButton clearButton;
    }

    private static SlotCardRefs createSlotCard(String title, Font mainFont, Font boldFont, JButton skipDatesButton) {
        SlotCardRefs refs = new SlotCardRefs();
        refs.panel = new CandyPanel();
        refs.panel.setLayout(new BorderLayout(0, 4));

        refs.nameField = new CandyTextField(title, 10);
        refs.nameField.setFont(mainFont);
        refs.nameField.setToolTipText("這個排程的名稱。改完後，本機和後台的任務卡都會顯示這個名字。最多 24 個字。確認後儲存，取消會還原。");
        int nameHeight = Math.max(30, refs.nameField.getPreferredSize().height);
        refs.nameField.putClientProperty("flex", Boolean.TRUE);
        refs.nameField.setMinimumSize(new Dimension(0, nameHeight));
        refs.nameField.setPreferredSize(new Dimension(96, nameHeight));
        refs.nameField.setMaximumSize(new Dimension(Integer.MAX_VALUE, nameHeight));
        ConfirmEditSupport.attachCounter(refs.nameField, com.example.model.WorkSlot.MAX_NAME_CHARS);
        refs.nameApplyButton = ConfirmEditSupport.confirmButton(mainFont);
        refs.nameApplyButton.setEnabled(false);
        refs.nameCancelButton = ConfirmEditSupport.cancelButton(mainFont);
        refs.nameCancelButton.setEnabled(false);
        ConfirmEditSupport.bindEscape(refs.nameField, () -> refs.nameCancelButton.doClick());
        refs.nameSavedLabel = new JLabel("已儲存");
        refs.nameSavedLabel.setFont(mainFont);
        refs.nameSavedLabel.setForeground(new Color(144, 230, 176));
        refs.nameSavedLabel.setVisible(false);
        JPanel nameRow = PanelFactoryFormLayout.shrinkRow(4);
        nameRow.add(labeled(mainFont, "名稱"));
        nameRow.add(refs.nameField);
        nameRow.add(ConfirmEditSupport.buttonCluster(refs.nameApplyButton, refs.nameCancelButton));
        nameRow.add(refs.nameSavedLabel);
        nameRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        refs.enabledCheckBox = new CandyCheckBox("啟用", true);
        refs.enabledCheckBox.setFont(boldFont);
        refs.enabledCheckBox.setToolTipText("勾選後開始自動排程，並鎖定時分與目標網址／ID；取消勾選後才能修改時間");

        String[] hours = new String[24];
        for (int i = 0; i < 24; i++) hours[i] = String.format("%02d", i);
        refs.hourCombo = new JComboBox<>(hours);
        refs.hourCombo.setFont(mainFont);
        refs.hourCombo.setPrototypeDisplayValue("00");
        refs.hourCombo.setToolTipText("預定執行的小時（00–23）");
        CandyComboBox.install(refs.hourCombo);
        lockComboSize(refs.hourCombo, 56);

        String[] minutes = new String[60];
        for (int i = 0; i < 60; i++) minutes[i] = String.format("%02d", i);
        refs.minuteCombo = new JComboBox<>(minutes);
        refs.minuteCombo.setFont(mainFont);
        refs.minuteCombo.setPrototypeDisplayValue("00");
        refs.minuteCombo.setToolTipText("預定執行的分鐘（00–59）");
        CandyComboBox.install(refs.minuteCombo);
        lockComboSize(refs.minuteCombo, 56);

        refs.randomOffsetCheckBox = new CandyCheckBox("±5 分隨機", true);
        refs.randomOffsetCheckBox.setFont(mainFont);
        refs.randomOffsetCheckBox.setToolTipText("在設定時間前後隨機 ±5 分鐘，避免每天固定同一秒執行");

        JLabel hourUnit = new JLabel("時");
        hourUnit.setFont(mainFont);
        JLabel minUnit = new JLabel("分");
        minUnit.setFont(mainFont);
        JPanel hourGroup = inlinePair(refs.hourCombo, hourUnit);
        JPanel minuteGroup = inlinePair(refs.minuteCombo, minUnit);
        JPanel scheduleRow = wrapFlowRow(0, 2,
                refs.enabledCheckBox,
                hourGroup,
                minuteGroup,
                refs.randomOffsetCheckBox);
        if (skipDatesButton != null) {
            nameRow.add(skipDatesButton);
            installSkipDatesPlacement(scheduleRow, nameRow, skipDatesButton);
        }

        JPanel settings = new JPanel();
        settings.setOpaque(false);
        settings.setLayout(new BoxLayout(settings, BoxLayout.Y_AXIS));
        settings.setAlignmentX(Component.LEFT_ALIGNMENT);
        settings.add(scheduleRow);

        refs.statusLabel = createSlotMetricLabel(mainFont, "—");
        refs.countdownLabel = createSlotMetricLabel(mainFont, "—");
        refs.triggerLabel = createSlotMetricLabel(mainFont, "—");
        refs.resultLabel = createSlotMetricLabel(mainFont, "—");
        refs.lockedSettingsLabel = createSlotMetricLabel(mainFont, "—");

        JPanel statusGrid = new JPanel(new GridBagLayout());
        statusGrid.setOpaque(false);
        GridBagConstraints mgbc = new GridBagConstraints();
        mgbc.anchor = GridBagConstraints.WEST;
        mgbc.fill = GridBagConstraints.HORIZONTAL;
        mgbc.insets = new Insets(6, 0, 6, 12);
        mgbc.weightx = 0.25;
        mgbc.gridy = 0;
        mgbc.gridwidth = 1;
        mgbc.weightx = 0.5;
        mgbc.gridx = 0;
        statusGrid.add(createMetricCell("狀態", refs.statusLabel, mainFont), mgbc);
        mgbc.gridx = 1;
        statusGrid.add(createMetricCell("倒數", refs.countdownLabel, mainFont), mgbc);
        mgbc.gridy = 1;
        mgbc.gridx = 0;
        statusGrid.add(createMetricCell("預計觸發", refs.triggerLabel, mainFont), mgbc);
        mgbc.gridx = 1;
        mgbc.insets = new Insets(2, 0, 2, 0);
        statusGrid.add(createMetricCell("結果", refs.resultLabel, mainFont), mgbc);
        mgbc.gridy = 2;
        mgbc.gridx = 0;
        mgbc.gridwidth = 2;
        mgbc.weightx = 1.0;
        mgbc.insets = new Insets(2, 0, 2, 0);
        statusGrid.add(createMetricCell("鎖定設定", refs.lockedSettingsLabel, mainFont), mgbc);
        int statusH = statusGrid.getPreferredSize().height;
        statusGrid.setMinimumSize(new Dimension(0, statusH));
        statusGrid.setMaximumSize(new Dimension(Integer.MAX_VALUE, statusH));

        settings.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel mainCol = new JPanel(new BorderLayout(0, 12));
        mainCol.setOpaque(false);
        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.add(nameRow);
        head.add(Box.createVerticalStrut(8));
        head.add(settings);
        mainCol.add(head, BorderLayout.NORTH);
        mainCol.add(statusGrid, BorderLayout.CENTER);

        refs.panel.add(mainCol, BorderLayout.CENTER);
        return refs;
    }

    private static JLabel createSlotMetricLabel(Font font, String text) {
        JLabel label = new JLabel(text);
        label.setFont(font);
        label.setHorizontalAlignment(SwingConstants.LEFT);
        return label;
    }

    private static JPanel createMetricCell(String title, JLabel value, Font font) {
        JPanel cell = new JPanel(new BorderLayout(0, 0));
        cell.setOpaque(false);
        cell.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel titleLabel = new JLabel(title);
        titleLabel.setHorizontalAlignment(SwingConstants.LEFT);
        titleLabel.setFont(new Font(font.getName(), Font.BOLD, 12));
        titleLabel.setForeground(NightTheme.MUTED);
        value.setFont(new Font(font.getName(), Font.PLAIN, 13));
        value.setHorizontalAlignment(SwingConstants.LEFT);
        cell.add(titleLabel, BorderLayout.NORTH);
        cell.add(value, BorderLayout.CENTER);
        return cell;
    }

    public static class SlotPanelRefs {
        public SlotCardRefs workIn;
        public JComboBox<String> urlCombo;
        public JComboBox<String> buttonIdCombo;
        public JComboBox<String> browserCombo;
        public JButton executeNowButton;
        public JButton skipDatesButton;
    }

    public static class SlotCardRefs {
        public JPanel panel;
        public JTextField nameField;
        public JCheckBox enabledCheckBox;
        public JComboBox<String> hourCombo;
        public JComboBox<String> minuteCombo;
        public JCheckBox randomOffsetCheckBox;
        public JLabel statusLabel;
        public JLabel countdownLabel;
        public JLabel triggerLabel;
        public JLabel resultLabel;
        public JLabel lockedSettingsLabel;
        public JButton nameApplyButton;
        public JButton nameCancelButton;
        public JLabel nameSavedLabel;
    }

    // ==================== 分組 3: 系統日誌 ====================

    /**
     * 建立系統日誌面板
     */
    public static JPanel createLogPanel(LogPanelRefs refs, Font mainFont, Font boldFont) {
        JPanel logPanel = createGroupPanel("系統日誌 (Console Log)", boldFont);
        logPanel.setLayout(new BorderLayout(0, 4));

        refs.logTextArea = new JTextArea();
        refs.logTextArea.setEditable(false);
        refs.logTextArea.setLineWrap(true);
        refs.logTextArea.setWrapStyleWord(true);
        refs.logTextArea.setFont(UiFonts.latinPlain(12));
        CandyTextField.dressArea(refs.logTextArea);

        JScrollPane scrollPane = new JScrollPane(refs.logTextArea);
        markCandyScroll(scrollPane);
        logPanel.add(scrollPane, BorderLayout.CENTER);

        JPanel logActionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        logActionPanel.setOpaque(false);
        refs.clearLogButton = candyButton("清除日誌", CandyButton.Variant.DANGER, boldFont, "清空日誌內容");
        refs.clearLogButton.addActionListener(e -> refs.logTextArea.setText(""));
        logActionPanel.add(refs.clearLogButton);
        logPanel.add(logActionPanel, BorderLayout.SOUTH);

        return logPanel;
    }

    /** 日誌面板的元件引用容器 */
    public static class LogPanelRefs {
        public JTextArea logTextArea;
        public JButton clearLogButton;
    }

    /**
     * 單行橫列。標了 {@code flex} 的那一格吃掉剩下的寬度，其他格維持偏好寬，不會換行。
     */
    private static JPanel wrapFlowRow(int hgap, int vgap, Component... components) {
        return PanelFactoryFormLayout.wrapFlowRow(hgap, vgap, components);
    }

    private static JPanel inlinePair(Component left, Component right) {
        return PanelFactoryFormLayout.inlinePair(left, right);
    }

    private static void installSkipDatesPlacement(JPanel scheduleRow, JPanel nameRow, JButton skip) {
        PanelFactoryFormLayout.installSkipDatesPlacement(scheduleRow, nameRow, skip);
    }

    private static JPanel fittingColumn() {
        return PanelFactoryFormLayout.fittingColumn();
    }

    private static JPanel formRow(Component... components) {
        return PanelFactoryFormLayout.formRow(components);
    }

    private static void pinRow(JComponent row) {
        PanelFactoryFormLayout.pinRow(row);
    }

    /** 按鈕列可依寬度折行，高度跟著長，避免第二顆按鈕被下一塊說明蓋住。 */
    private static JPanel wrappingButtonRow(JComponent... buttons) {
        return PanelFactoryFormLayout.wrappingButtonRow(buttons);
    }

    private static JPanel selectorBrowserActionRow(
            Font labelFont, Font fieldFont,
            JComponent selectorField, JComboBox<?> browserCombo, JButton executeButton) {
        return PanelFactoryFormLayout.selectorBrowserActionRow(labelFont, fieldFont, selectorField, browserCombo, executeButton);
    }

    private static JPanel formRowStretch(JComponent label, JComponent field) {
        return PanelFactoryFormLayout.formRowStretch(label, field);
    }

    private static void lockComboSize(JComboBox<?> combo, int minWidth) {
        PanelFactoryFormLayout.lockComboSize(combo, minWidth);
    }

    private static void lockFieldHeight(JComponent field) {
        PanelFactoryFormLayout.lockFieldHeight(field);
    }

    private static JLabel labeled(Font font, String text) {
        return PanelFactoryFormLayout.labeled(font, text);
    }

    public static JPanel createCollapsibleGroupPanel(String title, JPanel contentPanel, Font titleFont, boolean startCollapsed) {
        JPanel outerPanel = new CandyPanel(12, 12, 12, 12);
        outerPanel.setLayout(new BorderLayout(0, 2));

        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        headerPanel.setOpaque(true);
        headerPanel.setBackground(CandyTheme.HEADER);
        headerPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CandyTheme.EDGE),
                new EmptyBorder(8, 12, 8, 12)
        ));

        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(titleFont);
        titleLabel.setForeground(NightTheme.INK);
        headerPanel.add(titleLabel, BorderLayout.WEST);

        JLabel toggleLabel = new JLabel(startCollapsed ? "► 點擊展開設定" : "▼ 點擊折疊收起");
        toggleLabel.setFont(UiFonts.chineseBold(12));
        toggleLabel.setForeground(NightTheme.PINK);
        headerPanel.add(toggleLabel, BorderLayout.EAST);

        contentPanel.setOpaque(false);
        contentPanel.setBorder(new EmptyBorder(10, 12, 10, 12));

        if (startCollapsed) {
            contentPanel.setVisible(false);
        }

        java.awt.event.MouseAdapter toggle = new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                boolean visible = !contentPanel.isVisible();
                contentPanel.setVisible(visible);
                toggleLabel.setText(visible ? "▼ 點擊折疊收起" : "► 點擊展開設定");
                SwingUtilities.invokeLater(() -> {
                    outerPanel.revalidate();
                    outerPanel.repaint();
                    Container parent = outerPanel.getParent();
                    if (parent != null) {
                        parent.revalidate();
                        parent.repaint();
                    }
                    Window win = SwingUtilities.getWindowAncestor(outerPanel);
                    if (win != null) {
                        win.revalidate();
                        win.repaint();
                    }
                });
            }

            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                headerPanel.setBackground(CandyTheme.HEADER_HOT);
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), headerPanel);
                if (!headerPanel.contains(p)) {
                    headerPanel.setBackground(CandyTheme.HEADER);
                }
            }
        };
        // 點在標題或「▼ 點擊折疊收起」文字上也要觸發；Swing 不會把子元件事件冒泡到標題列。
        titleLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggleLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        headerPanel.addMouseListener(toggle);
        titleLabel.addMouseListener(toggle);
        toggleLabel.addMouseListener(toggle);

        outerPanel.add(headerPanel, BorderLayout.NORTH);
        outerPanel.add(contentPanel, BorderLayout.CENTER);
        return outerPanel;
    }

    /**
     * 建立帶標題的圓角分組面板。
     */
    public static JPanel createGroupPanel(String title, Font titleFont) {
        CandyPanel panel = new CandyPanel(title, titleFont);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }

    private static CandyButton candyButton(String text, CandyButton.Variant variant, Font font, String tip) {
        CandyButton button = new CandyButton(text, variant, CandyButton.Size.SMALL);
        button.setFont(font);
        button.setToolTipText(tip);
        return button;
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

    /** 緊湊的 Win95 凸起「?」，滑鼠移上去才顯示說明，不佔垂直空間。 */
    static JLabel infoHint(String tooltip, Font font) {
        JLabel hint = new JLabel("?") {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    ClassicBevel.fillRaised(g2, 0, 0,
                            Math.max(1, getWidth() - 1), Math.max(1, getHeight() - 1), ClassicBevel.FACE);
                } finally {
                    g2.dispose();
                }
                super.paintComponent(g);
            }
        };
        hint.setHorizontalAlignment(SwingConstants.CENTER);
        hint.setVerticalAlignment(SwingConstants.CENTER);
        float size = font != null ? Math.max(10f, font.getSize2D() - 2f) : 11f;
        hint.setFont((font != null ? font : UiFonts.chineseBold(11)).deriveFont(Font.BOLD, size));
        hint.setForeground(Color.BLACK);
        hint.setOpaque(false);
        hint.setToolTipText(tooltip);
        hint.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        hint.setFocusable(false);
        hint.setBorder(new EmptyBorder(0, 1, 1, 1));
        Dimension box = new Dimension(18, 18);
        hint.setPreferredSize(box);
        hint.setMinimumSize(box);
        hint.setMaximumSize(box);
        hint.setAlignmentY(Component.CENTER_ALIGNMENT);
        return hint;
    }

    private static void markCandyScroll(JScrollPane scroll) {
        scroll.putClientProperty(CandyScrollBar.MARK, Boolean.TRUE);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        UiScrollSpeed.tune(scroll);
    }
}
