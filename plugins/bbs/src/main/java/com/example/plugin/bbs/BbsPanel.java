package com.example.plugin.bbs;

import com.example.plugin.PluginSettings;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.CardLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * BBS 終端機分頁（#1656）：上方選站台、編碼與連線，中間 80×24 終端機，另有「站台管理」可新增／編輯／刪除自訂站台。
 *
 * <p>辦公室低調：完全靜音（不響 BEL）、不跳窗、不搶焦點（只有點畫面或按連線才拿鍵盤）；
 * 不會自己連線。分頁看不到超過 {@link #HIDDEN_DISCONNECT_MS} 就自動斷線，外掛停止時立刻斷線並結束背景執行緒。
 */
final class BbsPanel extends JPanel {

    static final String HINT = "點畫面開始操作　滾輪翻頁　Ctrl+Shift+V 貼上　點網址用瀏覽器開啟";
    static final String IDLE_TEXT = "選擇站台後按「連線」\n預設是自家 BBS 站，也可以切換到 PTT 或自訂站台";
    static final String CLOSED_TEXT = "已中斷連線\n按「連線」重新連線";
    static final long HIDDEN_DISCONNECT_MS = 5L * 60L * 1000L;
    static final long KEEPALIVE_CHECK_MS = 30_000L;
    static final long KEEPALIVE_IDLE_MS = 60_000L;
    /** 上方工具列「站台管理」鈕的兩種字樣：在站台管理畫面時原地變成返回鈕。 */
    static final String MANAGE_TEXT = "站台管理";
    static final String BACK_TEXT = "← 回到終端機";

    /** 背景工作（外掛裡用核心的 runInBackground，測試裡可換掉）。 */
    interface Background {
        <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError);
    }

    /** 開連線（測試可換成假的）。 */
    interface Connector {
        Transport open(Site site, Transport.Listener listener) throws IOException;
    }

    static final Connector DEFAULT_CONNECTOR = (site, listener) -> site.isTelnet()
            ? TelnetTransport.open(site.url, listener)
            : WebSocketTransport.open(site.url, listener);

    private final SiteStore sites;
    private final Consumer<String> log;
    private final Background background;
    private final Connector connector;
    private final TerminalBuffer buffer = new TerminalBuffer();
    private final AnsiParser parser;
    private final TerminalCanvas canvas;
    private final ScheduledExecutorService io;

    private final DefaultComboBoxModel<Site> siteModel = new DefaultComboBoxModel<>();
    private final JComboBox<Site> siteBox = new JComboBox<>(siteModel);
    private final JComboBox<String> encodingBox = new JComboBox<>(new String[] {"UTF-8", "Big5"});
    private final CandyButton connectButton = new CandyButton("連線", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
    private final CandyButton manageButton = new CandyButton("站台管理", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
    private final JLabel statusLabel = new JLabel("尚未連線");
    private final CardLayout cards = new CardLayout();
    private final JPanel center = new JPanel(cards);
    private final SiteManager manager;
    private final Timer hiddenTimer;

    private volatile Transport transport;
    private volatile long lastSend;
    /** 這次連線的自動登入狀態（#1780）；沒設定、斷線或換站就是 null。 */
    private volatile AutoLogin autoLogin;
    private Site connectedSite;
    private int generation;
    private boolean connecting;
    private boolean hidden = true;
    private boolean disposed;
    private Consumer<String> urlOpener = BbsPanel::openInBrowser;
    private boolean managerShown;

    BbsPanel(PluginSettings settings, String cloudServerUrl, Consumer<String> log, Background background) {
        this(new SiteStore(settings, cloudServerUrl), log, background, DEFAULT_CONNECTOR);
    }

    BbsPanel(SiteStore sites, Consumer<String> log, Background background, Connector connector) {
        super(new BorderLayout(6, 6));
        this.sites = sites;
        this.log = log == null ? s -> { } : log;
        this.background = background;
        this.connector = connector;
        this.io = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "bbs-io");
            t.setDaemon(true);
            return t;
        });
        this.parser = new AnsiParser(buffer, this::sendRaw);
        this.canvas = new TerminalCanvas(buffer, this::userRaw, this::userText);
        canvas.setUrlOpener(url -> urlOpener.accept(url));
        canvas.setPlaceholder(IDLE_TEXT);
        setOpaque(true);
        setBackground(CandyTheme.PANEL);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        Font font = UiFonts.chinesePlain(13);
        JLabel siteLabel = new JLabel("站台");
        siteLabel.setFont(font);
        siteBox.setFont(font);
        siteBox.setFocusable(false);
        siteBox.setPrototypeDisplayValue(new Site("p", "自家 BBS 站（範例長度）", "wss://x", null, false));
        JLabel encLabel = new JLabel("編碼");
        encLabel.setFont(font);
        encodingBox.setFont(UiFonts.latinPlain(13));
        encodingBox.setFocusable(false);
        encodingBox.setToolTipText("自家站用 UTF-8；PTT 等傳統 BBS 用 Big5");
        connectButton.setFocusable(false);
        manageButton.setFocusable(false);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        top.setOpaque(false);
        top.add(siteLabel);
        top.add(siteBox);
        top.add(encLabel);
        top.add(encodingBox);
        top.add(connectButton);
        top.add(manageButton);
        add(top, BorderLayout.NORTH);

        JPanel termWrap = new JPanel(new BorderLayout());
        termWrap.setBackground(TerminalCanvas.DEFAULT_BG);
        termWrap.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        termWrap.add(canvas, BorderLayout.CENTER);
        manager = new SiteManager();
        center.setOpaque(false);
        center.add(termWrap, "term");
        center.add(manager, "sites");
        add(center, BorderLayout.CENTER);

        statusLabel.setFont(font);
        statusLabel.setForeground(CandyTheme.INK);
        JLabel hint = new JLabel(HINT);
        hint.setFont(UiFonts.chinesePlain(12));
        hint.setForeground(CandyTheme.MUTED);
        JPanel bottom = new JPanel(new BorderLayout(6, 0));
        bottom.setOpaque(false);
        bottom.add(statusLabel, BorderLayout.CENTER);
        bottom.add(hint, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);

        reloadSites(sites.lastSiteId());
        siteBox.addActionListener(e -> siteChanged());
        encodingBox.addActionListener(e -> parser.setEncoding(AnsiParser.Encoding.parse((String) encodingBox.getSelectedItem())));
        connectButton.addActionListener(e -> {
            if (transport != null || connecting) {
                disconnect("已中斷連線");
                showManager(false);
            } else if (managerShown) {
                // 在站台管理畫面按「連線」：先回終端機，再連線
                showManager(false);
                connect();
            } else {
                connect();
            }
        });
        manageButton.setToolTipText("新增、編輯或刪除自訂站台");
        manageButton.addActionListener(e -> showManager(!managerShown));

        hiddenTimer = new Timer((int) HIDDEN_DISCONNECT_MS, e -> {
            if (hidden && transport != null) {
                disconnect("分頁隱藏太久，已自動斷線");
            }
        });
        hiddenTimer.setRepeats(false);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                setHidden(!isShowing());
            }
        });
        io.scheduleWithFixedDelay(this::keepAliveTick, KEEPALIVE_CHECK_MS, KEEPALIVE_CHECK_MS, TimeUnit.MILLISECONDS);
        siteChanged();
    }

    // ---- 給測試 ----

    TerminalBuffer buffer() {
        return buffer;
    }

    TerminalCanvas canvas() {
        return canvas;
    }

    AnsiParser parser() {
        return parser;
    }

    JLabel statusLabel() {
        return statusLabel;
    }

    boolean isConnected() {
        return transport != null;
    }

    boolean ioTerminated(long millis) throws InterruptedException {
        return io.awaitTermination(millis, TimeUnit.MILLISECONDS);
    }

    boolean hiddenTimerRunning() {
        return hiddenTimer.isRunning();
    }

    void setUrlOpener(Consumer<String> opener) {
        this.urlOpener = opener == null ? BbsPanel::openInBrowser : opener;
    }

    SiteManager manager() {
        return manager;
    }

    JComboBox<Site> siteBox() {
        return siteBox;
    }

    JComboBox<String> encodingBox() {
        return encodingBox;
    }

    CandyButton manageButton() {
        return manageButton;
    }

    CandyButton connectButton() {
        return connectButton;
    }

    boolean isManagerShown() {
        return managerShown;
    }

    // ---- 站台 ----

    private void reloadSites(String selectId) {
        siteModel.removeAllElements();
        Site select = null;
        for (Site s : sites.all()) {
            siteModel.addElement(s);
            if (s.id.equals(selectId)) {
                select = s;
            }
        }
        if (select == null && siteModel.getSize() > 0) {
            select = siteModel.getElementAt(0);
        }
        siteModel.setSelectedItem(select);
    }

    Site selectedSite() {
        return (Site) siteModel.getSelectedItem();
    }

    void selectSite(String id) {
        for (int i = 0; i < siteModel.getSize(); i++) {
            if (siteModel.getElementAt(i).id.equals(id)) {
                siteBox.setSelectedIndex(i);
                return;
            }
        }
    }

    private void siteChanged() {
        Site s = selectedSite();
        if (s == null) {
            return;
        }
        encodingBox.setSelectedItem(s.encoding.label);
        parser.setEncoding(s.encoding);
        siteBox.setToolTipText(s.url);
        sites.rememberLast(s.id);
    }

    void showManager(boolean show) {
        if (show) {
            manager.refresh(selectedSite() == null ? null : selectedSite().id);
        }
        cards.show(center, show ? "sites" : "term");
        managerShown = show;
        manageButton.setText(show ? BACK_TEXT : MANAGE_TEXT);
        manageButton.setToolTipText(show ? "回到 BBS 終端機畫面" : "新增、編輯或刪除自訂站台");
        // 字樣變長／變短時重新量寬度，避免文字被截掉
        manageButton.revalidate();
        manageButton.repaint();
        if (manageButton.getParent() != null) {
            manageButton.getParent().revalidate();
            manageButton.getParent().repaint();
        }
    }

    // ---- 連線 ----

    void connect() {
        if (disposed) {
            return;
        }
        Site site = selectedSite();
        if (site == null) {
            return;
        }
        disconnect(null);
        showManager(false);
        int gen = ++generation;
        AutoLogin al = AutoLogin.forSite(site);
        autoLogin = al;
        connecting = true;
        connectButton.setText("中斷");
        status("連線中：" + site.name + "…");
        canvas.setPlaceholder("連線中…");
        synchronized (buffer) {
            buffer.reset();
        }
        parser.setEncoding(AnsiParser.Encoding.parse((String) encodingBox.getSelectedItem()));
        Transport.Listener listener = new Transport.Listener() {
            @Override
            public void onBytes(byte[] data) {
                if (gen == generation) {
                    parser.feed(data);
                    canvas.repaint();
                    autoLoginCheck(gen, al);
                }
            }

            @Override
            public void onText(String text) {
                if (gen == generation) {
                    parser.feedText(text);
                    canvas.repaint();
                    autoLoginCheck(gen, al);
                }
            }

            @Override
            public void onClosed(String reason) {
                SwingUtilities.invokeLater(() -> closedByPeer(gen, reason));
            }
        };
        background.run(() -> connector.open(site, listener), t -> {
            if (disposed || gen != generation) {
                t.close();
                return;
            }
            connecting = false;
            transport = t;
            connectedSite = site;
            lastSend = System.currentTimeMillis();
            canvas.setConnected(true);
            status("已連線：" + site.name + "（" + encodingBox.getSelectedItem() + "）");
            log.accept("BBS：已連線到 " + site.name);
            Window w = SwingUtilities.getWindowAncestor(this);
            if (isShowing() && w != null && w.isFocused()) {
                canvas.requestFocusInWindow();
            }
            if (hidden) {
                hiddenTimer.restart();
            }
            // 提示可能在連線物件交回來之前就到了，補檢查一次
            autoLoginCheck(gen, al);
        }, err -> {
            if (gen != generation) {
                return;
            }
            connecting = false;
            connectButton.setText("連線");
            String msg = err == null || err.getMessage() == null ? "無法連線" : err.getMessage();
            status("連線失敗：" + msg);
            canvas.setPlaceholder("連線失敗：" + msg + "\n請確認網路或換一個站台");
            log.accept("BBS：連線 " + site.name + " 失敗（" + msg + "）");
        });
    }

    private void closedByPeer(int gen, String reason) {
        if (gen != generation) {
            return;
        }
        Transport t = transport;
        transport = null;
        autoLogin = null;
        connecting = false;
        connectButton.setText("連線");
        canvas.setConnected(false);
        canvas.setPlaceholder(CLOSED_TEXT);
        status(reason == null ? "已中斷連線" : reason);
        if (t != null && connectedSite != null) {
            log.accept("BBS：與 " + connectedSite.name + " 的連線已結束");
        }
    }

    /** 主動斷線；{@code reason} 為 {@code null} 時不改狀態列。 */
    void disconnect(String reason) {
        generation++;
        autoLogin = null;
        connecting = false;
        Transport t = transport;
        transport = null;
        hiddenTimer.stop();
        if (t != null) {
            io.execute(t::close);
        }
        connectButton.setText("連線");
        canvas.setConnected(false);
        if (reason != null) {
            canvas.setPlaceholder(CLOSED_TEXT);
            status(reason);
        }
    }

    private void sendRaw(byte[] data) {
        Transport t = transport;
        if (t == null || data == null || data.length == 0) {
            return;
        }
        lastSend = System.currentTimeMillis();
        try {
            io.execute(() -> {
                try {
                    t.send(data);
                } catch (IOException e) {
                    SwingUtilities.invokeLater(() -> status("送出失敗：" + e.getMessage()));
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 已停止
        }
    }

    void sendText(String text) {
        sendRaw(KeyEncoder.encode(text, parser.encoding()));
    }

    /** 使用者在終端機畫面上的按鍵／貼上：這次連線起不再自動輸入，免得搶輸入（#1780）。 */
    private void userRaw(byte[] data) {
        markUserInput();
        sendRaw(data);
    }

    private void userText(String text) {
        markUserInput();
        sendText(text);
    }

    /** 給測試：模擬使用者在畫面上打字。 */
    void userInput(String text) {
        userText(text);
    }

    private void markUserInput() {
        AutoLogin al = autoLogin;
        if (al != null) {
            al.userInput();
        }
    }

    /** 看游標所在那一列是不是帳號／密碼提示，是就自動送出（每次連線各一次）。密碼不寫入日誌。 */
    private void autoLoginCheck(int gen, AutoLogin al) {
        if (al == null || gen != generation || transport == null) {
            return;
        }
        String row;
        synchronized (buffer) {
            row = buffer.rowText(buffer.cursorY());
        }
        AutoLogin.Prompt kind = AutoLogin.detect(row);
        String payload = al.next(row);
        if (payload == null) {
            return;
        }
        sendRaw(KeyEncoder.encode(payload, parser.encoding()));
        String what = kind == AutoLogin.Prompt.PASSWORD ? "密碼" : "帳號";
        SwingUtilities.invokeLater(() -> log.accept("BBS：已自動輸入登入" + what));
    }

    private void keepAliveTick() {
        Transport t = transport;
        if (t != null && System.currentTimeMillis() - lastSend >= KEEPALIVE_IDLE_MS) {
            lastSend = System.currentTimeMillis();
            t.keepAlive();
        }
    }

    void setHidden(boolean h) {
        hidden = h;
        if (h && transport != null) {
            hiddenTimer.restart();
        } else {
            hiddenTimer.stop();
        }
    }

    /** 外掛停止：斷線、停計時器、結束背景執行緒。 */
    void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        generation++;
        hiddenTimer.stop();
        Transport t = transport;
        transport = null;
        if (t != null) {
            t.close();
        }
        io.shutdownNow();
        canvas.setConnected(false);
    }

    private void status(String s) {
        statusLabel.setText(s);
    }

    static void openInBrowser(String url) {
        Thread t = new Thread(() -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(new URI(url));
                }
            } catch (Exception ignored) {
                // 開不了就算了，不跳窗
            }
        }, "bbs-open-url");
        t.setDaemon(true);
        t.start();
    }

    // ---- 站台管理 ----

    /** 站台管理（內嵌在分頁裡，不另外跳視窗）。 */
    final class SiteManager extends JPanel {
        private final DefaultListModel<Site> model = new DefaultListModel<>();
        private final JList<Site> list = new JList<>(model);
        private final JTextField nameField = new JTextField(24);
        private final JTextField urlField = new JTextField(32);
        private final JComboBox<String> encField = new JComboBox<>(new String[] {"UTF-8", "Big5"});
        private final JTextField loginUserField = new JTextField(16);
        private final JPasswordField loginPassField = new JPasswordField(16);
        private final JLabel note = new JLabel(" ");
        private final CandyButton addButton = new CandyButton("新增站台", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        private final CandyButton saveButton = new CandyButton("儲存", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        private final CandyButton deleteButton = new CandyButton("刪除", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        private String editingId;

        /** #1788 唯讀欄位樣式：淺灰底、偏灰字。 */
        final Color READ_ONLY_BACKGROUND = new Color(0xE4, 0xE4, 0xE4);
        final Color READ_ONLY_FOREGROUND = new Color(0x5A, 0x5A, 0x5A);

        SiteManager() {
            super(new BorderLayout(8, 8));
            setOpaque(false);
            Font font = UiFonts.chinesePlain(13);
            list.setFont(font);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    fill(list.getSelectedValue());
                }
            });
            JScrollPane scroll = new JScrollPane(list);
            scroll.setPreferredSize(new Dimension(200, 200));
            JLabel listTitle = new JLabel("站台書籤");
            listTitle.setFont(UiFonts.chineseBold(12));
            JPanel left = new JPanel(new BorderLayout(0, 6));
            left.setOpaque(false);
            left.add(listTitle, BorderLayout.NORTH);
            left.add(scroll, BorderLayout.CENTER);
            add(left, BorderLayout.WEST);

            nameField.setFont(font);
            urlField.setFont(UiFonts.latinPlain(13));
            encField.setFont(UiFonts.latinPlain(13));
            note.setFont(font);
            note.setForeground(CandyTheme.MUTED);
            JPanel form = new JPanel(new GridBagLayout());
            form.setOpaque(false);
            GridBagConstraints c = new GridBagConstraints();
            c.insets = new Insets(4, 4, 4, 4);
            c.anchor = GridBagConstraints.WEST;
            addRow(form, c, 0, "名稱", nameField);
            addRow(form, c, 1, "網址", urlField);
            addRow(form, c, 2, "編碼", encField);
            loginUserField.setFont(UiFonts.latinPlain(13));
            loginUserField.setToolTipText("連上站台出現帳號提示時自動輸入；留空代表不自動登入");
            loginPassField.setFont(UiFonts.latinPlain(13));
            loginPassField.setToolTipText("選填：出現密碼提示時自動輸入；只存在這台電腦");
            addRow(form, c, 3, "帳號", loginUserField);
            addRow(form, c, 4, "密碼", loginPassField);
            JLabel loginHint = new JLabel("自動登入：帳號留空＝不啟用，密碼選填");
            loginHint.setFont(UiFonts.chinesePlain(12));
            loginHint.setForeground(CandyTheme.MUTED);
            c.gridx = 1;
            c.gridy = 5;
            form.add(loginHint, c);
            JLabel example = new JLabel("例：wss://ws.ptt.cc/bbs、telnet://bbs.example.org:23");
            example.setFont(UiFonts.chinesePlain(12));
            example.setForeground(CandyTheme.MUTED);
            c.gridx = 1;
            c.gridy = 6;
            form.add(example, c);
            c.gridy = 7;
            form.add(note, c);
            // 返回終端機改由上方工具列原本「站台管理」的位置負責，這裡只留書籤的新增／儲存／刪除
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            buttons.setOpaque(false);
            buttons.add(addButton);
            buttons.add(saveButton);
            buttons.add(deleteButton);
            c.gridy = 8;
            form.add(buttons, c);
            JPanel formWrap = new JPanel(new BorderLayout());
            formWrap.setOpaque(false);
            formWrap.add(form, BorderLayout.NORTH);
            add(formWrap, BorderLayout.CENTER);

            addButton.addActionListener(e -> {
                list.clearSelection();
                editingId = null;
                nameField.setText("");
                urlField.setText("wss://");
                encField.setSelectedItem("UTF-8");
                loginUserField.setText("");
                loginPassField.setText("");
                setEditable(true);
                note("輸入名稱與網址後按「儲存」");
            });
            saveButton.addActionListener(e -> save());
            deleteButton.addActionListener(e -> delete());
        }

        private void addRow(JPanel form, GridBagConstraints c, int row, String label, java.awt.Component field) {
            JLabel l = new JLabel(label);
            l.setFont(UiFonts.chinesePlain(13));
            c.gridx = 0;
            c.gridy = row;
            c.fill = GridBagConstraints.NONE;
            form.add(l, c);
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            form.add(field, c);
            c.fill = GridBagConstraints.NONE;
        }

        void refresh(String selectId) {
            model.clear();
            int sel = -1;
            List<Site> all = sites.all();
            for (int i = 0; i < all.size(); i++) {
                model.addElement(all.get(i));
                if (all.get(i).id.equals(selectId)) {
                    sel = i;
                }
            }
            if (sel >= 0) {
                list.setSelectedIndex(sel);
            } else {
                fill(null);
            }
        }

        private void fill(Site s) {
            if (s == null) {
                editingId = null;
                nameField.setText("");
                urlField.setText("");
                loginUserField.setText("");
                loginPassField.setText("");
                setEditable(true);
                deleteButton.setEnabled(false);
                return;
            }
            editingId = s.builtIn ? null : s.id;
            nameField.setText(s.name);
            urlField.setText(s.url);
            encField.setSelectedItem(s.encoding.label);
            loginUserField.setText(s.loginUser);
            loginPassField.setText(s.loginPass);
            setEditable(!s.builtIn);
            deleteButton.setEnabled(!s.builtIn);
            note(s.builtIn ? "內建站台只能改自動登入的帳號與密碼" : " ");
        }

        private void setEditable(boolean on) {
            nameField.setEditable(on);
            urlField.setEditable(on);
            applyReadOnlyStyle(nameField, on);
            applyReadOnlyStyle(urlField, on);
            encField.setEnabled(on);
            // 自動登入欄位與儲存鈕內建站台也能用
            saveButton.setEnabled(true);
        }

        /**
         * #1788 內建站台的名稱／網址維持可選取複製（不 setEnabled(false)），
         * 但改成淺灰底＋灰字，讓人一眼看出不能修改；恢復可編輯時回到主題原本的底色與文字色。
         */
        private void applyReadOnlyStyle(JTextField field, boolean editable) {
            if (editable) {
                Color bg = UIManager.getColor("TextField.background");
                Color fg = UIManager.getColor("TextField.foreground");
                field.setBackground(bg != null ? bg : Color.WHITE);
                field.setForeground(fg != null ? fg : Color.BLACK);
            } else {
                field.setBackground(READ_ONLY_BACKGROUND);
                field.setForeground(READ_ONLY_FOREGROUND);
            }
        }

        private void note(String s) {
            note.setText(s);
        }

        void save() {
            AnsiParser.Encoding enc = AnsiParser.Encoding.parse((String) encField.getSelectedItem());
            String user = loginUserField.getText();
            String pass = new String(loginPassField.getPassword());
            try {
                Site selected = list.getSelectedValue();
                Site s;
                if (selected != null && selected.builtIn) {
                    s = sites.setBuiltInLogin(selected.id, user, pass);
                } else if (editingId == null) {
                    s = sites.add(nameField.getText(), urlField.getText(), enc, user, pass);
                } else {
                    s = sites.update(editingId, nameField.getText(), urlField.getText(), enc, user, pass);
                }
                reloadSites(s.id);
                refresh(s.id);
                note("已儲存「" + s.name + "」");
            } catch (IllegalArgumentException e) {
                note(e.getMessage());
            } catch (IOException e) {
                note("儲存失敗：" + e.getMessage());
            }
        }

        void delete() {
            Site s = list.getSelectedValue();
            if (s == null || s.builtIn) {
                return;
            }
            try {
                sites.remove(s.id);
                reloadSites(SiteStore.SELF_ID);
                refresh(SiteStore.SELF_ID);
                note("已刪除「" + s.name + "」");
            } catch (IOException e) {
                note("刪除失敗：" + e.getMessage());
            }
        }

        JTextField nameField() {
            return nameField;
        }

        JTextField urlField() {
            return urlField;
        }

        JComboBox<String> encField() {
            return encField;
        }

        JTextField loginUserField() {
            return loginUserField;
        }

        JPasswordField loginPassField() {
            return loginPassField;
        }

        JList<Site> siteList() {
            return list;
        }

        String noteText() {
            return note.getText();
        }

        void startNew() {
            addButton.doClick();
        }
    }
}
