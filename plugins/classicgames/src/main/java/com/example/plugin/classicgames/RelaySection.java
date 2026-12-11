package com.example.plugin.classicgames;

import com.example.plugin.PluginSettings;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 「好友連線」區（#1713）：免裝其他軟體、透過雲端伺服器中繼跟好友開房。只在支援連線的遊戲（{@link
 * NativeGameDescriptor#networkPort()} &gt; 0）顯示。
 *
 * <p>辦公室低調：結果只寫在這一區與狀態列，不跳窗、不搶焦點、不發音效；好友加入或斷線都只更新文字。
 */
final class RelaySection extends JPanel {

    static final String TITLE = "好友連線";
    static final String INFO = "免裝其他軟體、免設定路由器就能跨網連線";
    static final String INFO_NO_SERVER = "開啟「設定 → 連線」的雲端連線後才能開房";
    static final String IDLE_TEXT = "房主按「建立房間」把房號給好友；好友輸入房號按「加入房間」";

    final JLabel infoLabel = new JLabel(INFO);
    final CandyButton createButton = new CandyButton("建立房間", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton copyButton = new CandyButton("複製房號", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton closeButton = new CandyButton("關閉房間", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel codeLabel = new JLabel(" ");
    final JLabel joinLabel = new JLabel("房號");
    final JTextField codeField = new JTextField(9);
    final CandyButton joinButton = new CandyButton("加入房間", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final CandyButton leaveButton = new CandyButton("離開房間", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    final JLabel portLabel = new JLabel("連線埠");
    final JTextField portField = new JTextField(6);
    final JLabel portHint = new JLabel(" ");
    final ClassicGamesPanel.WrapLabel statusText = new ClassicGamesPanel.WrapLabel();

    private final PluginSettings settings;
    private final ClassicGamesPanel.Background background;
    private final Consumer<String> panelStatus;
    private final Consumer<String> log;
    Supplier<String> server = () -> null;
    RelayLink.Connector connector = RelayLink.WEBSOCKET;
    /** 用來複製房號的剪貼簿（測試可換）。 */
    Consumer<String> clipboard = RelaySection::copyToSystemClipboard;

    private NativeGameDescriptor game;
    private GameRelay relay;
    private GameRelay.Status last;
    private boolean connecting;

    RelaySection(PluginSettings settings, ClassicGamesPanel.Background background, Consumer<String> panelStatus,
                 Consumer<String> log) {
        super(new BorderLayout(0, 2));
        this.settings = settings;
        this.background = background;
        this.panelStatus = panelStatus == null ? s -> { } : panelStatus;
        this.log = log == null ? s -> { } : log;
        setOpaque(false);
        setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(CandyTheme.EDGE),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));

        for (JLabel l : new JLabel[] {infoLabel, joinLabel, portLabel, portHint}) {
            l.setFont(UiFonts.chinesePlain(12));
            l.setForeground(CandyTheme.INK);
        }
        infoLabel.setForeground(CandyTheme.MUTED);
        portHint.setForeground(CandyTheme.MUTED);
        codeLabel.setFont(UiFonts.chineseBold(13));
        codeLabel.setForeground(CandyTheme.INK);
        for (JTextField f : new JTextField[] {codeField, portField}) {
            f.setFont(UiFonts.chinesePlain(12));
            f.setBackground(CandyTheme.FIELD);
            f.setForeground(CandyTheme.INK);
            f.setCaretColor(CandyTheme.INK);
        }
        codeField.setToolTipText("好友給你的房號，例如 LF2-7KQ2（只打後四碼也可以）");
        portField.setToolTipText("房主：本機遊戲等待連線的埠；加入者：本機要讓遊戲連進來的埠（兩邊預設都一樣）");
        joinLabel.setLabelFor(codeField);
        portLabel.setLabelFor(portField);
        createButton.setToolTipText("在雲端伺服器開一個房間，把房號給好友");
        copyButton.setToolTipText("把房號複製到剪貼簿");
        joinButton.setToolTipText("用好友給的房號加入");
        statusText.setFont(UiFonts.chinesePlain(12));
        statusText.setForeground(CandyTheme.INK);

        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setOpaque(false);
        JLabel t = ClassicGamesPanel.sectionTitle(TITLE);
        t.setPreferredSize(new Dimension(Math.max(64, t.getPreferredSize().width), t.getPreferredSize().height));
        top.add(t, BorderLayout.WEST);
        top.add(infoLabel, BorderLayout.CENTER);

        JPanel rows = new JPanel();
        rows.setOpaque(false);
        rows.setLayout(new javax.swing.BoxLayout(rows, javax.swing.BoxLayout.Y_AXIS));
        for (JPanel r : new JPanel[] {
                ClassicGamesPanel.buttonRow(createButton, copyButton, closeButton, codeLabel),
                ClassicGamesPanel.buttonRow(joinLabel, codeField, joinButton, leaveButton),
                ClassicGamesPanel.buttonRow(portLabel, portField, portHint)}) {
            r.setAlignmentX(LEFT_ALIGNMENT);
            rows.add(r);
        }
        statusText.setAlignmentX(LEFT_ALIGNMENT);
        rows.add(statusText);
        add(top, BorderLayout.NORTH);
        add(rows, BorderLayout.CENTER);
        setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));

        createButton.addActionListener(e -> createRoom());
        copyButton.addActionListener(e -> copyCode());
        closeButton.addActionListener(e -> stop(null));
        joinButton.addActionListener(e -> joinRoom());
        codeField.addActionListener(e -> joinRoom());
        leaveButton.addActionListener(e -> stop(null));
        portField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                savePort();
            }
        });
        portField.addActionListener(e -> savePort());
        update();
    }

    // ---- 遊戲切換 ----

    /** 換選遊戲：不支援連線的遊戲隱藏這一區；房間開著時換到別的遊戲就關閉房間。 */
    void setGame(NativeGameDescriptor g) {
        if (relay != null && g != game) {
            stop("已切換遊戲，房間已關閉");
        }
        game = g;
        boolean supported = g != null && g.networkPort() > 0;
        setVisible(supported);
        if (supported) {
            portField.setText(String.valueOf(savedPort(g)));
            portHint.setText("預設 " + g.networkPort());
        }
        update();
    }

    int savedPort(NativeGameDescriptor g) {
        int def = g.networkPort();
        if (settings == null) {
            return def;
        }
        int p = parsePort(settings.getString(g.id() + ".relay.port", ""));
        return p > 0 ? p : def;
    }

    /** 目前設定的連線埠；欄位內容不合法時回傳遊戲預設；不支援連線的遊戲回傳 0。 */
    int port() {
        if (game == null || game.networkPort() <= 0) {
            return 0;
        }
        int p = parsePort(portField.getText());
        return p > 0 ? p : game.networkPort();
    }

    static int parsePort(String s) {
        try {
            int p = Integer.parseInt(s == null ? "" : s.trim());
            return p >= 1024 && p <= 65535 ? p : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    void savePort() {
        if (game == null || game.networkPort() <= 0) {
            return;
        }
        int p = parsePort(portField.getText());
        if (p < 0) {
            panelStatus.accept("連線埠要是 1024～65535 的數字，已改回 " + savedPort(game));
            portField.setText(String.valueOf(savedPort(game)));
            return;
        }
        if (settings != null) {
            try {
                settings.putString(game.id() + ".relay.port", String.valueOf(p));
            } catch (IOException e) {
                log.accept("經典遊戲：記不住連線埠：" + e.getMessage());
            }
        }
        update();
    }

    // ---- 開房／加入 ----

    void createRoom() {
        if (relay != null || connecting || game == null) {
            return;
        }
        String url = server.get();
        if (url == null || url.trim().isEmpty()) {
            panelStatus.accept(INFO_NO_SERVER);
            return;
        }
        savePort();
        int p = port();
        connecting = true;
        statusText.setPlain("正在建立房間…");
        update();
        RelayLink.Connector c = connector;
        background.run(() -> GameRelay.host(c, url, GameRelay.GAME_LF2, p, this::statusLater), r -> {
            connecting = false;
            relay = r;
            last = r.status();
            log.accept("經典遊戲：已建立好友連線房間 " + r.code());
            panelStatus.accept("房間已建立：" + r.code() + "，把房號給好友");
            update();
        }, err -> {
            connecting = false;
            panelStatus.accept("建立房間失敗：" + ClassicGamesPanel.message(err));
            statusText.setPlain("建立房間失敗：" + ClassicGamesPanel.message(err));
            update();
        });
    }

    void joinRoom() {
        if (relay != null || connecting || game == null) {
            return;
        }
        String url = server.get();
        if (url == null || url.trim().isEmpty()) {
            panelStatus.accept(INFO_NO_SERVER);
            return;
        }
        String code = codeField.getText() == null ? "" : codeField.getText().trim().toUpperCase(Locale.ROOT);
        if (code.isEmpty()) {
            panelStatus.accept("請先輸入好友給的房號");
            return;
        }
        savePort();
        int p = port();
        connecting = true;
        statusText.setPlain("正在加入房間 " + code + "…");
        update();
        RelayLink.Connector c = connector;
        background.run(() -> GameRelay.guest(c, url, code, p, this::statusLater), r -> {
            connecting = false;
            relay = r;
            last = r.status();
            log.accept("經典遊戲：已加入好友連線房間 " + r.code());
            panelStatus.accept("已加入房間 " + r.code() + "：在 OpenLF2 選「Network Game」→「Join」，位址填 127.0.0.1");
            update();
        }, err -> {
            connecting = false;
            panelStatus.accept("加入房間失敗：" + ClassicGamesPanel.message(err));
            statusText.setPlain("加入房間失敗：" + ClassicGamesPanel.message(err));
            update();
        });
    }

    /** 關閉房間／離開房間；{@code why} 為 null 時用預設說明。 */
    void stop(String why) {
        GameRelay r = relay;
        if (r == null) {
            return;
        }
        relay = null;
        r.close();
        String text = why != null ? why : r.role() == GameRelay.Role.HOST ? "已關閉房間" : "已離開房間";
        last = null;
        statusText.setPlain(text);
        panelStatus.accept(text);
        update();
    }

    /** 外掛停止：關掉所有連線，不再更新畫面。 */
    void shutdown() {
        GameRelay r = relay;
        relay = null;
        if (r != null) {
            r.close();
        }
    }

    void copyCode() {
        GameRelay r = relay;
        if (r == null || r.role() != GameRelay.Role.HOST || r.code().isEmpty()) {
            return;
        }
        try {
            clipboard.accept(r.code());
            panelStatus.accept("已複製房號 " + r.code());
        } catch (RuntimeException e) {
            panelStatus.accept("無法使用剪貼簿，請手動抄下房號 " + r.code());
        }
    }

    private static void copyToSystemClipboard(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    GameRelay relay() {
        return relay;
    }

    /** 背景執行緒來的狀態：切回事件緒再更新。 */
    private void statusLater(GameRelay.Status s) {
        SwingUtilities.invokeLater(() -> onStatus(s));
    }

    void onStatus(GameRelay.Status s) {
        GameRelay r = relay;
        if (r == null) {
            return; // 還在連線中（成功後會讀一次最新狀態）或已經關閉
        }
        last = s;
        if (s.ended) {
            relay = null;
            String text = s.message.isEmpty() ? "房間已結束" : s.message;
            statusText.setPlain(text);
            panelStatus.accept(text);
            last = null;
        }
        update();
    }

    // ---- 畫面 ----

    /** 狀態文字（純函式，方便測試）。 */
    static String describe(GameRelay.Status s, int defaultPort) {
        StringBuilder b = new StringBuilder();
        String ping = s.pingMs >= 0 ? " · 延遲 " + s.pingMs + " ms" : " · 量測延遲中";
        if (s.role == GameRelay.Role.HOST) {
            b.append("好友 ").append(s.guests).append(" 人").append(ping);
            if (s.connections > 0) {
                b.append(" · 連線 ").append(s.connections).append(" 條");
            }
            b.append("\n在 OpenLF2 選「Network Game」→「Host」等好友連進來");
            if (s.port != defaultPort) {
                b.append("（連線埠 ").append(s.port).append("，用上面的「啟動」開遊戲會自動帶入）");
            }
        } else {
            b.append("已加入 ").append(s.code).append(ping);
            if (s.connections > 0) {
                b.append(" · 轉發中");
            }
            b.append("\n在 OpenLF2 選「Network Game」→「Join」，位址填 127.0.0.1");
            if (s.port != defaultPort) {
                b.append("（連線埠 ").append(s.port).append("，用上面的「啟動」開遊戲會自動帶入）");
            }
        }
        if (!s.message.isEmpty() && !s.message.startsWith("房間已建立") && !s.message.equals("已加入房間")) {
            b.append("\n").append(s.message);
        }
        return b.toString();
    }

    void update() {
        String url = server.get();
        boolean hasServer = url != null && !url.trim().isEmpty();
        GameRelay r = relay;
        boolean hosting = r != null && r.role() == GameRelay.Role.HOST;
        boolean joined = r != null && r.role() == GameRelay.Role.GUEST;
        infoLabel.setText(hasServer ? INFO : INFO_NO_SERVER);
        infoLabel.setToolTipText(infoLabel.getText());
        createButton.setEnabled(hasServer && r == null && !connecting);
        joinButton.setEnabled(hasServer && r == null && !connecting);
        codeField.setEnabled(r == null && !connecting);
        portField.setEnabled(r == null && !connecting);
        copyButton.setEnabled(hosting);
        closeButton.setEnabled(hosting);
        leaveButton.setEnabled(joined);
        codeLabel.setText(hosting && !r.code().isEmpty() ? "房號 " + r.code() : " ");
        codeLabel.setVisible(hosting);
        if (r != null && last != null) {
            statusText.setPlain(describe(last, game == null ? 0 : game.networkPort()));
        } else if (r == null && !connecting && statusText.plain().trim().isEmpty()) {
            statusText.setPlain(IDLE_TEXT);
        }
        revalidate();
        repaint();
    }

    /** 測試用：目前狀態文字。 */
    String statusPlain() {
        return statusText.plain();
    }
}
