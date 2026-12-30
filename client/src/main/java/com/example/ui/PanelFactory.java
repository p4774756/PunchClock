package com.example.ui;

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

/**
 * UI 面板工廠 — 負責建構各區塊的 Swing 面板
 * 將 UI 佈局邏輯從 App 主類別中抽離，減少構造函式臃腫度
 */
public class PanelFactory {

    /** 裝置互動分頁／面板標題 */
    public static final String PEER_TAB_LABEL = "好友與傳檔";

    /** 設定分頁的「外觀」子分頁。 */
    public static final int SETTINGS_APPEARANCE_TAB = 0;
    /** 設定分頁的「進階連線」子分頁；雲端欄位在這一頁（選用功能，排在後面，#1296）。 */
    public static final int SETTINGS_CONNECTION_TAB = 1;
    /** 設定分頁「連線」的顯示名稱。 */
    public static final String SETTINGS_CONNECTION_TITLE = "進階連線";
    /** 好友分頁未連線時的白話引導（#1298）。 */
    public static final String PEER_OFFLINE_GUIDE =
            "連線至雲端伺服器或同事的內網迷你伺服器後，即可聊天與互傳檔案；未連線不影響本機工具。";
    /** 好友分頁「前往連線設定」按鈕文字（#1298）。 */
    public static final String OPEN_CONNECTION_SETTINGS_LABEL = "前往連線設定";
    /** 雲端連線區塊最上方的選用說明（#1296）。 */
    public static final String CLOUD_OPTIONAL_NOTE =
            "選用功能：僅用於同步狀態與好友傳檔／聊天；不啟用不影響本機工具與程式更新。";
    /** 設定分頁的「版本」子分頁（以前叫「關於」）；版本、主程式大小與程式更新。 */
    public static final int SETTINGS_VERSION_TAB = 2;
    public static final String SETTINGS_VERSION_TITLE = "版本";
    /** 設定分頁的「關於」子分頁（#1494）：關於開發者（作者與連結）；屬於核心，不依賴外掛。 */
    public static final int SETTINGS_ABOUT_TAB = 3;
    public static final String SETTINGS_ABOUT_TITLE = "關於";

    /** 執行紀錄同時看得到的筆數。最近十筆裡先露出這幾列，其餘再捲。 */

    // ==================== 分組 1: 設定 ====================

    /**
     * 設定頁的子分頁：外觀、外掛、進階連線（雲端連線與中繼 Proxy）、版本（版本與程式更新）、關於（#1494）。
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

        refs.clientIdCombo = RecentValuesHelper.createCombo(
                fieldFont, "",
                "雲端辨識本機用的名稱。可下拉選曾用過的名稱或自行輸入；修改後按 Enter 或離開欄位即儲存並套用至連線");
        refs.clientIdCombo.setPrototypeDisplayValue("範例裝置名稱一二三四五");
        CandyComboBox.dress(refs.clientIdCombo);
        Component clientIdEditor = refs.clientIdCombo.getEditor().getEditorComponent();
        if (clientIdEditor != null) {
            clientIdEditor.setFont(fieldFont);
        }
        refs.clientIdApplyButton = ConfirmEditSupport.confirmButton(mainFont);
        refs.clientIdApplyButton.setEnabled(false);
        refs.clientIdCancelButton = ConfirmEditSupport.cancelButton(mainFont);
        refs.clientIdCancelButton.setEnabled(false);
        ConfirmEditSupport.bindEscape(refs.clientIdCombo, () -> refs.clientIdCancelButton.doClick());

        lockFieldHeight(refs.heartbeatTokenField);
        lockFieldHeight(refs.serverUrlCombo);
        lockFieldHeight(refs.clientIdCombo);

        JLabel tokenLabel = new JLabel("心跳 Token：");
        tokenLabel.setFont(mainFont);
        JLabel clientIdLabel = new JLabel("裝置 ID：");
        clientIdLabel.setFont(mainFont);
        JLabel serverUrlLabel = new JLabel("Server 雲端網址：");
        serverUrlLabel.setFont(mainFont);

        refs.enableServerCheckBox = new CandyCheckBox("啟用連線（選用）", false);
        refs.enableServerCheckBox.setFont(boldFont);
        refs.enableServerCheckBox.setToolTipText("選用：連上雲端伺服器後才能看好友、聊天與傳檔；不勾也不影響本機工具與程式更新");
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
        cloud.add(formRowStretch(clientIdLabel, refs.clientIdCombo));
        refs.clientIdEnableHintLabel = new CompactShellPanels.WrappingLabel(ClientIdFieldSupport.PLACEHOLDER)
                .trackWidth();
        refs.clientIdEnableHintLabel.setFont(UiFonts.chinesePlain(12));
        refs.clientIdEnableHintLabel.setForeground(NightTheme.MUTED);
        refs.clientIdEnableHintLabel.setVisible(false);
        refs.clientIdEnableHintLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        cloud.add(Box.createVerticalStrut(2));
        cloud.add(refs.clientIdEnableHintLabel);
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
                "下載並重新啟動。設定會保留。");
        refs.applyUpdateButton.setEnabled(false);
        refs.applyUpdateButton.setVisible(false);

        // 外掛更新已下載、要重開才套用時才出現；只有使用者按下才重啟（不自動跳窗、不搶焦點）。
        refs.restartForPluginButton = candyButton("立即重新啟動", CandyButton.Variant.SECONDARY, mainFont,
                "重新啟動 SysHelper，套用已下載的外掛更新。設定會保留。");
        refs.restartForPluginButton.setName("restartForPluginUpdate");
        refs.restartForPluginButton.setVisible(false);

        JPanel updateActions = wrappingButtonRow(refs.checkUpdateButton, refs.applyUpdateButton,
                refs.restartForPluginButton);

        // 「版本」卡片（#1368）：版本號一次、灰色的建置／大小一行、更新狀態＋上次檢查、更新說明（有內容才顯示）、按鈕。
        JLabel appVersionLabel = new JLabel("v" + AppVersion.VERSION);
        appVersionLabel.setFont(UiFonts.chineseBold(16));
        appVersionLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        java.nio.file.Path runningJar = com.example.service.ClientUpdateInstaller.runningJar();
        refs.coreBuildLabel = new JLabel(coreBuildLine(
                FileSizes.sizeOf(runningJar), AppVersion.SOURCE_DIGEST, AppVersion.timeLabel(),
                jarHasSeedPlugins(runningJar)));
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
                settingsSection("外觀主題", boldFont, uiThemeRow(refs, mainFont, boldFont)),
                settingsSection("首頁插圖", boldFont,
                        refs.homeIllustrationGallery = new HomeIllustrationGalleryPanel(mainFont, boldFont)),
                settingsSection("進階", boldFont, advancedRow(refs, mainFont, boldFont))));
        refs.pluginSettingsPanel = new PluginSettingsPanel(mainFont, boldFont);
        // 外掛管理搬到底部列獨立的「外掛」分頁，不再是設定的子分頁。
        refs.pluginSettingsPage = createPluginSettingsPage(refs.pluginSettingsPanel, boldFont);
        tabs.addTab(SETTINGS_CONNECTION_TITLE, settingsPage(
                settingsSection("雲端連線", boldFont, cloud)));
        // #1368 內網迷你伺服器不經雲端，設定搬到「好友與傳檔」分頁的「內網傳檔」區，跟雲端分開才不會搞混。
        refs.lanHubPanel = lanHubRow(refs, mainFont, boldFont);
        tabs.addTab(SETTINGS_VERSION_TITLE, settingsPage(
                settingsSection("版本與更新", boldFont, updates)));
        refs.aboutPanel = new AboutPanel(mainFont, boldFont, url -> refs.aboutLinkOpener.accept(url));
        tabs.addTab(SETTINGS_ABOUT_TITLE, settingsPage(
                settingsSection("關於開發者", boldFont, refs.aboutPanel)));
        tabs.setToolTipTextAt(SETTINGS_CONNECTION_TAB, "選用：雲端連線（含分享給同事的中繼 Proxy），不設定也能用本機工具與更新");
        tabs.setToolTipTextAt(SETTINGS_APPEARANCE_TAB, "首頁插圖與進階選項");
        tabs.setToolTipTextAt(SETTINGS_VERSION_TAB, "版本、主程式大小與程式更新");
        tabs.setToolTipTextAt(SETTINGS_ABOUT_TAB, "關於開發者：作者與連結");
        tabs.setSelectedIndex(SETTINGS_APPEARANCE_TAB);
        return tabs;
    }

    /** 底部列「外掛」分頁的內容：原本「設定 → 外掛」那一頁。 */
    static JPanel createPluginSettingsPage(PluginSettingsPanel panel, Font boldFont) {
        return settingsPage(settingsSection("已安裝的外掛", boldFont, panel));
    }

    /** 版本卡片的灰色小字：「主程式 2.8 MB · 建置 a1b2c3d」；讀不到的部分省略。 */
    static String coreBuildLine(long jarBytes, String digest) {
        return coreBuildLine(jarBytes, digest, "");
    }

    /** 同上，再接提交時間：「主程式 2.8 MB · 建置 a1b2c3d · 2026-12-05 12:27」。 */
    static String coreBuildLine(long jarBytes, String digest, String time) {
        return coreBuildLine(jarBytes, digest, time, null);
    }

    /**
     * #1457 標明目前執行的是哪一版：{@code fullJar} 為 true 顯示「完整版 6.2 MB」、false 顯示「瘦身版 1.6 MB」，
     * null（例如 IDE 啟動、讀不到 jar）照舊顯示「主程式」。
     */
    static String coreBuildLine(long jarBytes, String digest, String time, Boolean fullJar) {
        String base = coreBuildLineBase(jarBytes, digest, fullJar);
        String t = time == null ? "" : time.trim();
        if (t.isEmpty()) {
            return base;
        }
        return base.isEmpty() ? t : base + " · " + t;
    }

    private static String coreBuildLineBase(long jarBytes, String digest, Boolean fullJar) {
        StringBuilder sb = new StringBuilder();
        if (jarBytes >= 0) {
            String kind = fullJar == null ? "主程式" : (fullJar ? "完整版" : "瘦身版");
            sb.append(kind).append(' ').append(FileSizes.format(jarBytes));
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

    /**
     * #1457 jar 內有 {@code seed-plugins/}（外掛種子）就是完整版 {@code SysHelper.jar}，否則是瘦身版；
     * 不看檔名。讀不到 jar（IDE 啟動等）回 null。
     */
    static Boolean jarHasSeedPlugins(java.nio.file.Path jar) {
        if (jar == null || !java.nio.file.Files.isRegularFile(jar)) {
            return null;
        }
        String prefix = com.example.plugin.PluginFolder.SEED_PREFIX.substring(1);
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                if (entries.nextElement().getName().startsWith(prefix)) {
                    return true;
                }
            }
            return false;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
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
                    + "你的 App 會幫忙轉到雲端。經此中繼連入的同事與雲端帳號相同，好友列表是雲端上所有同事。"
                    + "可與下方的內網迷你伺服器同時啟用（埠號需不同）。";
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
    public static JPanel leftRow(JComponent c) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.add(c);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        pinRow(row);
        return row;
    }

    /** #1297 內網迷你伺服器：預設關閉；狀態只安靜顯示在這裡。 */
    private static JPanel lanHubRow(ServerConfigRefs refs, Font mainFont, Font boldFont) {
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setAlignmentX(Component.LEFT_ALIGNMENT);

        refs.lanHubEnabledCheckBox = new CandyCheckBox("啟用內網迷你伺服器", false);
        refs.lanHubEnabledCheckBox.setFont(boldFont);
        refs.lanHubEnabledCheckBox.setToolTipText("進階，一般不用動。同事把 Server 網址改成你的區網網址，"
                + "心跳與訊息只在公司內網，不經外網。可與進階連線的中繼 Proxy 同時啟用");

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
        refs.lanHubShowTokenButton = CandyButton.toggle("顯示");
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
        refs.lanHubRegenerateButton = candyButton("重新產生 Token", CandyButton.Variant.SECONDARY, mainFont,
                "產生新 Token 並存檔；執行中會立刻失效舊 Token 並斷開連線");
        refs.lanHubRegenerateButton.setEnabled(false);
        refs.lanHubRegenerateButton.setFocusable(false);
        refs.lanHubRegenerateConfirmLabel = new JLabel("確定重新產生？請通知同事改填新 Token；執行中會斷開舊連線。");
        refs.lanHubRegenerateConfirmLabel.setFont(UiFonts.chinesePlain(12));
        refs.lanHubRegenerateConfirmLabel.setForeground(NightTheme.MUTED);
        refs.lanHubRegenerateConfirmButton = candyButton("確認", CandyButton.Variant.PRIMARY, mainFont, null);
        refs.lanHubRegenerateConfirmButton.setFocusable(false);
        refs.lanHubRegenerateCancelButton = candyButton("取消", CandyButton.Variant.SECONDARY, mainFont, null);
        refs.lanHubRegenerateCancelButton.setFocusable(false);
        refs.lanHubRegenerateConfirmRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        refs.lanHubRegenerateConfirmRow.setOpaque(false);
        refs.lanHubRegenerateConfirmRow.add(refs.lanHubRegenerateConfirmLabel);
        refs.lanHubRegenerateConfirmRow.add(refs.lanHubRegenerateConfirmButton);
        refs.lanHubRegenerateConfirmRow.add(refs.lanHubRegenerateCancelButton);
        refs.lanHubRegenerateConfirmRow.setVisible(false);
        refs.lanHubTokenRotateHintLabel = new JLabel("");
        refs.lanHubTokenRotateHintLabel.setFont(UiFonts.chinesePlain(12));
        refs.lanHubTokenRotateHintLabel.setForeground(NightTheme.MUTED);
        refs.lanHubTokenRotateHintLabel.setVisible(false);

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
        copyRow.add(refs.lanHubRegenerateButton);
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
                + "「心跳 Token」填 Token。支援線上同事、文字／圖片訊息與直傳檔案；資料只放記憶體，關掉就清空。"
                + "經此連入的同事，好友列表只顯示同樣連到這台迷你伺服器的在線同事，看不到雲端或其他中繼使用者。"
                + "與進階連線的中繼 Proxy 可同時開（埠號不同）。");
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
        column.add(refs.lanHubRegenerateConfirmRow);
        column.add(Box.createVerticalStrut(4));
        column.add(refs.lanHubTokenRotateHintLabel);
        column.add(Box.createVerticalStrut(4));
        column.add(refs.lanHubHelpArea);
        return column;
    }

    static final String UI_THEME_HINT = "預設為 BBS 深黑。切換後重新啟動才會套用。";
    static final String UI_THEME_PENDING_HINT = "已儲存，重新啟動後套用新的外觀。";

    /** #1809 外觀 → 外觀主題：BBS 深黑（預設）／經典灰底。 */
    static JPanel uiThemeRow(ServerConfigRefs refs, Font mainFont, Font boldFont) {
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel title = new JLabel("主題");
        title.setFont(boldFont);
        refs.uiThemeCombo = new JComboBox<>(new String[] {UiTheme.Mode.BBS.label(), UiTheme.Mode.CLASSIC.label()});
        refs.uiThemeCombo.setFont(mainFont);
        refs.uiThemeCombo.setToolTipText("BBS 深黑：深色底＋ANSI 青／黃強調色；經典灰底：Win95 灰色立體外觀");
        refs.uiThemeCombo.setPrototypeDisplayValue("經典灰底　");
        refs.uiThemeCombo.setSelectedItem(UiTheme.current().label());
        CandyComboBox.install(refs.uiThemeCombo);
        lockComboSize(refs.uiThemeCombo, 150);
        refs.uiThemeRestartButton = new CandyButton("立即重啟");
        refs.uiThemeRestartButton.setFont(mainFont);
        refs.uiThemeRestartButton.setVisible(false);
        JPanel line = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        line.setOpaque(false);
        line.add(title);
        line.add(refs.uiThemeCombo);
        line.add(refs.uiThemeRestartButton);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        refs.uiThemeHint = new CompactShellPanels.WrappingLabel(UI_THEME_HINT);
        refs.uiThemeHint.setFont(mainFont);
        refs.uiThemeHint.setForeground(NightTheme.MUTED);
        refs.uiThemeHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        column.add(line);
        column.add(Box.createVerticalStrut(4));
        column.add(refs.uiThemeHint);
        return column;
    }

    /** 選的主題和目前畫面不同時，提示重新啟動並顯示「立即重啟」。 */
    public static void showUiThemeRestart(ServerConfigRefs refs, boolean pending) {
        if (refs == null) {
            return;
        }
        if (refs.uiThemeHint != null) {
            refs.uiThemeHint.setText(pending ? UI_THEME_PENDING_HINT : UI_THEME_HINT);
            refs.uiThemeHint.setForeground(pending ? UiTheme.accentWarn() : NightTheme.MUTED);
        }
        if (refs.uiThemeRestartButton != null) {
            refs.uiThemeRestartButton.setVisible(pending);
            java.awt.Container parent = refs.uiThemeRestartButton.getParent();
            if (parent != null) {
                parent.revalidate();
                parent.repaint();
            }
        }
    }

    /** 外觀 → 進階：按 ✕ 的行為。 */
    private static JPanel advancedRow(ServerConfigRefs refs, Font mainFont, Font boldFont) {
        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel closeTitle = new JLabel("關閉視窗時");
        closeTitle.setFont(boldFont);
        refs.closeActionCombo = new JComboBox<>(new String[] {
                CloseAction.ASK.label(), CloseAction.EXIT.label(), CloseAction.MINIMIZE.label()});
        refs.closeActionCombo.setFont(mainFont);
        refs.closeActionCombo.setToolTipText("選「每次詢問」會在按關閉鈕時問你要結束程式還是最小化");
        refs.closeActionCombo.setPrototypeDisplayValue("每次詢問");
        CandyComboBox.install(refs.closeActionCombo);
        lockComboSize(refs.closeActionCombo, 150);
        JPanel closeLine = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        closeLine.setOpaque(false);
        closeLine.add(closeTitle);
        closeLine.add(refs.closeActionCombo);
        JLabel closeHint = new CompactShellPanels.WrappingLabel(
                "預設每次詢問。「最小化」會把視窗縮到工作列繼續執行，工作與連線不中斷。");
        closeHint.setFont(mainFont);
        closeHint.setForeground(NightTheme.MUTED);
        closeLine.setAlignmentX(Component.LEFT_ALIGNMENT);
        closeHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        column.add(closeLine);
        column.add(Box.createVerticalStrut(4));
        column.add(closeHint);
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
        public JComboBox<String> clientIdCombo;
        public CompactShellPanels.WrappingLabel clientIdEnableHintLabel;
        public JButton clientIdApplyButton;
        public JButton clientIdCancelButton;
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
        /** 版本卡片：外掛更新已下載、待重啟套用時才顯示的「立即重新啟動」。 */
        public JButton restartForPluginButton;
        public JLabel heartbeatStatusLabel;
        public JLabel cloudOptionalNote;
        /** #1368 首頁插圖圖庫（伺服器清單，勾選下載）。 */
        public HomeIllustrationGalleryPanel homeIllustrationGallery;
        /** #1494 「關於」分頁；連結由 App 接上系統瀏覽器（沒接就不動作）。 */
        public AboutPanel aboutPanel;
        public java.util.function.Consumer<String> aboutLinkOpener = url -> { };
        public JToggleButton checkInUiVisibleSwitch;
        public JComboBox<String> closeActionCombo;
        /** #1809 外觀主題（BBS 深黑／經典灰底）。 */
        public JComboBox<String> uiThemeCombo;
        public JLabel uiThemeHint;
        public JButton uiThemeRestartButton;
        public PluginSettingsPanel pluginSettingsPanel;
        /** 底部列「外掛」分頁的內容（原本設定裡的「外掛」子分頁）。 */
        public JPanel pluginSettingsPage;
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
        public JButton lanHubRegenerateButton;
        public JPanel lanHubRegenerateConfirmRow;
        public JLabel lanHubRegenerateConfirmLabel;
        public JButton lanHubRegenerateConfirmButton;
        public JButton lanHubRegenerateCancelButton;
        /** 重新產生 Token 後提醒同事改填。 */
        public JLabel lanHubTokenRotateHintLabel;
        public JTextArea lanHubHelpArea;
        /** Token 預設遮起來，按「顯示」才看得到。 */
        public JToggleButton lanHubShowTokenButton;
        /** 整個內網迷你伺服器設定區；放在「好友與傳檔」分頁的「內網傳檔」裡（#1368）。 */
        public JPanel lanHubPanel;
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

        JPanel shared = createCollapsibleGroupPanel("共用設定", sharedContent, boldFont, false);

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
        refs.historyList.setToolTipText("本機最近執行成功／失敗紀錄（不含取消）");

        // 十筆直接攤開，不放進自己會捲動的框；整頁由外層一起捲（#1421）。
        panel.add(CandyHistoryColumns.wrapWithDetail(refs.historyList, boldFont), BorderLayout.CENTER);

        refs.emptyLabel = new CompactShellPanels.WrappingLabel(
                "尚無執行紀錄；定時工作或「立即執行」完成後會顯示在此");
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
        refs.clearButton.setToolTipText("清空本機執行歷史（不影響目前工作）");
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
        refs.nameField.setToolTipText("這個工作的名稱。改完後，本機和後台的任務卡都會顯示這個名字。最多 24 個字。確認後儲存，取消會還原。");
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
        refs.enabledCheckBox.setToolTipText("勾選後開始自動執行，並鎖定時分與目標網址／ID；取消勾選後才能修改時間");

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
    public static JPanel wrapFlowRow(int hgap, int vgap, Component... components) {
        return PanelFactoryFormLayout.wrapFlowRow(hgap, vgap, components);
    }

    public static JPanel inlinePair(Component left, Component right) {
        return PanelFactoryFormLayout.inlinePair(left, right);
    }

    private static void installSkipDatesPlacement(JPanel scheduleRow, JPanel nameRow, JButton skip) {
        PanelFactoryFormLayout.installSkipDatesPlacement(scheduleRow, nameRow, skip);
    }

    public static JPanel fittingColumn() {
        return PanelFactoryFormLayout.fittingColumn();
    }

    public static JPanel formRow(Component... components) {
        return PanelFactoryFormLayout.formRow(components);
    }

    public static void pinRow(JComponent row) {
        PanelFactoryFormLayout.pinRow(row);
    }

    /** 按鈕列可依寬度折行，高度跟著長，避免第二顆按鈕被下一塊說明蓋住。 */
    public static JPanel wrappingButtonRow(JComponent... buttons) {
        return PanelFactoryFormLayout.wrappingButtonRow(buttons);
    }

    private static JPanel selectorBrowserActionRow(
            Font labelFont, Font fieldFont,
            JComponent selectorField, JComboBox<?> browserCombo, JButton executeButton) {
        return PanelFactoryFormLayout.selectorBrowserActionRow(labelFont, fieldFont, selectorField, browserCombo, executeButton);
    }

    public static JPanel formRowStretch(JComponent label, JComponent field) {
        return PanelFactoryFormLayout.formRowStretch(label, field);
    }

    public static void lockComboSize(JComboBox<?> combo, int minWidth) {
        PanelFactoryFormLayout.lockComboSize(combo, minWidth);
    }

    public static void lockFieldHeight(JComponent field) {
        PanelFactoryFormLayout.lockFieldHeight(field);
    }

    public static JLabel labeled(Font font, String text) {
        return PanelFactoryFormLayout.labeled(font, text);
    }

    /**
     * 可折疊分組標題右側「點擊折疊收起／點擊展開設定」的文字色：BBS 深黑主題下原本的 {@code NightTheme.PINK}
     * 是深藍 #0038A8，配近黑標題列只有約 1.9:1 看不清，改用主題的高對比亮青；經典灰底維持原本深藍。
     */
    static Color collapseHintColor() {
        return collapseHintColor(UiTheme.bbs());
    }

    static Color collapseHintColor(boolean bbs) {
        return bbs ? UiTheme.BBS_CYAN : new Color(0, 0, 128);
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

        JLabel toggleLabel = new JLabel(startCollapsed ? "點擊展開設定" : "點擊折疊收起");
        toggleLabel.setFont(UiFonts.chineseBold(12));
        toggleLabel.setForeground(collapseHintColor());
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
                toggleLabel.setText(visible ? "點擊折疊收起" : "點擊展開設定");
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
        // 點在標題或「點擊折疊收起」文字上也要觸發；Swing 不會把子元件事件冒泡到標題列。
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

    public static CandyButton candyButton(String text, CandyButton.Variant variant, Font font, String tip) {
        CandyButton button = new CandyButton(text, variant, CandyButton.Size.SMALL);
        button.setFont(font);
        button.setToolTipText(tip);
        return button;
    }

    /** 緊湊的 Win95 凸起「?」，滑鼠移上去才顯示說明，不佔垂直空間。 */
    public static JLabel infoHint(String tooltip, Font font) {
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

    public static void markCandyScroll(JScrollPane scroll) {
        scroll.putClientProperty(CandyScrollBar.MARK, Boolean.TRUE);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        UiScrollSpeed.tune(scroll);
    }
}
