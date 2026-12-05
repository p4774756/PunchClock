package com.example.plugin.peers;

import com.example.plugin.peers.HeartbeatService.PeerInfo;
import com.example.PeerFileRules;
import com.example.ChatProtocol;

import com.example.model.CheckInHistoryEntry;
import com.example.model.CheckInTask;
import com.example.plugin.ExternalPluginLoader;
import com.example.plugin.PluginContext;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginTabs;
import com.example.plugin.TabOrder;
import com.example.plugin.host.MissingFeaturePanel;
import com.example.plugin.host.PluginIds;
import com.example.service.CheckInHistoryService;
import com.example.service.ClientUpdateCoordinator;
import com.example.service.CloudEndpointSettings;
import com.example.service.ConfigPersistenceService;
import com.example.service.RelayProxyService;
import com.example.service.SchedulerService;
import com.example.service.TaskPersistenceService;
import com.example.service.TransferCancel;
import com.example.service.UpdateIdlePolicy;
import com.example.service.UpdateNotice;
import com.example.ui.AppBranding;
import com.example.ui.AppIconImages;
import com.example.ui.ClientIdApplyUi;
import com.example.ui.CloseAction;
import com.example.ui.CloseChoiceDialog;
import com.example.ui.HeartbeatStatusText;
import com.example.ui.NightTheme;
import com.example.ui.PanelFactory.*;
import com.example.ui.PanelFactory;
import com.example.ui.RecentValuesHelper;
import com.example.ui.TransferProgressDialog;
import com.example.ui.UiFonts;
import com.example.ui.WindowChrome;
import com.example.ui.hud.AnimeShell;
import com.example.ui.hud.CharacterTheme;
import com.example.ui.hud.HomeBrief;
import com.example.ui.hud.HomeMoodPool;
import com.example.ui.hud.HomePortrait;
import com.example.ui.hud.ShellDimensions;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.PeerFeature;
import com.example.ui.NightTheme;
import com.example.plugin.host.PeerHost;
import com.example.plugin.host.PluginIds;
import com.example.ui.hud.AnimeShell;
import com.example.ui.hud.HomeBrief;

/**
 * 好友與傳檔外掛的主控（#1368 PR5）。原本在 App 裡的好友在線、聊天、收檔、送檔、好友表、
 * 裝置 ID／大頭照／狀態，以及連雲端的心跳全部搬到這裡；外掛移除時主程式不會連線、也不會有任何好友入口。
 * 資料（設定檔、聊天紀錄只在記憶體、收到的檔案位置）維持原樣。
 */
final class FriendsController {

    private static final String SELF_PEER_SUFFIX = "（本機）";
    /** 名為「後台」的寄件者只能收、不能回。 */
    private static final String ADMIN_PEER_ID = "後台";
    private static final Color ALERT_RED = new Color(0xB0, 0x00, 0x20);

    final PeerHost host;
    final PeerPanelFactory.PeerInteractionRefs peerRefs = new PeerPanelFactory.PeerInteractionRefs();
    final PanelFactory.ServerConfigRefs serverRefs;
    final HeartbeatService heartbeatService = new HeartbeatService();
    final PeerTableUi peerTableUi;
    /** 最近一次心跳成功的時間；狀態列用來顯示「最後更新」。 */
    private LocalTime lastHeartbeatOk;
    /** 同事聊天紀錄（只存記憶體）。 */
    private final PeerChatStore chatStore = new PeerChatStore();
    private final Map<String, PeerChatWindow> chatWindows = new LinkedHashMap<>();
    /** 有未讀訊息／邀請的同事（辦公室低調：僅標記，不彈窗）。 */
    private final Set<String> unreadPeerIds = new LinkedHashSet<>();
    /** 待使用者打開聊天再決定的直傳邀請。 */
    private final Map<String, PendingRelayOffer> pendingRelayOffers = new LinkedHashMap<>();
    /** 最近一次從該同事收到訊息時附帶的大頭照。 */
    final Map<String, String> peerAvatars = new HashMap<>();
    boolean peerInteractionEnabled = true;
    private boolean peerFileBusy;
    /** 最近一次心跳回報為在線的同事。傳檔只對這些人直傳。 */
    final Set<String> onlinePeerIds = new HashSet<>();
    /** 上一輪心跳已知在線的好友，用於首頁事件泡泡。 */
    final Set<String> previousOnlinePeerIds = new HashSet<>();
    /** 標為最愛的好友裝置 ID（存在 config.json）。 */
    final Set<String> favoritePeerIds = new HashSet<>();
    /** 最近一次心跳看到的其他好友，首頁「最近在線」用。 */
    List<PeerInfo> latestPeers = List.of();
    /** 首頁好友卡的大頭照。同一張編碼不重複解碼。 */
    private String cachedAvatarId = "";
    private String cachedAvatarEncoded = "";
    private BufferedImage cachedAvatar;

    FriendsController(PeerHost host) {
        this.host = host;
        this.serverRefs = host.serverRefs();
        this.peerTableUi = new PeerTableUi(this);
    }

    // ---- 主程式提供的小工具（名稱沿用原本 App 的寫法） ----

    private void appendLog(String message) {
        host.log(message);
    }

    boolean isCloudEnabled() {
        return host.cloudChecked();
    }

    private void saveCloudConfig() {
        host.saveConfig();
    }

    void refreshMainStatusBar() {
        host.refreshStatusBar();
    }

    private void showQuietNotice(String text) {
        host.showQuietNotice(text);
    }

    private ConfigPersistenceService.CloudConfig config() {
        return host.config();
    }

    private AnimeShell shell() {
        return host.shell();
    }

    private void refreshWindowTitle() {
        host.setTitleClientId(heartbeatService.getClientId());
    }

    private void bindPeerInteractionListeners() {
        if (peerRefs.openChatButton != null) {
            peerRefs.openChatButton.addActionListener(e -> openChatWithSelectedPeer());
        }
        if (peerRefs.transferButton != null) {
            peerRefs.transferButton.addActionListener(e -> openTransferDialog(getSelectedPeerClientId(), host.window(), null));
        }
        if (peerRefs.peerTable != null) {
            peerRefs.peerTable.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    int row = peerRefs.peerTable.rowAtPoint(e.getPoint());
                    if (row < 0) {
                        return;
                    }
                    int viewColumn = peerRefs.peerTable.columnAtPoint(e.getPoint());
                    if (viewColumn >= 0
                            && peerRefs.peerTable.convertColumnIndexToModel(viewColumn)
                            == PeerPanelFactory.PEER_FAVORITE_COLUMN) {
                        Object value = peerRefs.peerTableModel.getValueAt(row, 0);
                        toggleFavoritePeer(parsePeerRowId(value != null ? value.toString() : null));
                        return;
                    }
                    if (e.getClickCount() == 2) {
                        openChatWithSelectedPeer();
                    }
                }
            });
            peerRefs.peerTable.getSelectionModel().addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    refreshOpenChatButton();
                }
            });
        }
        if (peerRefs.chooseAvatarButton != null) {
            peerRefs.chooseAvatarButton.addActionListener(e -> choosePeerAvatar());
        }
        if (peerRefs.clearAvatarButton != null) {
            peerRefs.clearAvatarButton.addActionListener(e -> clearPeerAvatar());
        }
        if (peerRefs.statusTextField != null) {
            peerRefs.statusTextField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    updateStatusApplyButtonState();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    updateStatusApplyButtonState();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                    updateStatusApplyButtonState();
                }
            });
            peerRefs.statusTextField.addActionListener(e -> applyPeerStatusFromUi());
            peerRefs.statusTextField.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusLost(java.awt.event.FocusEvent e) {
                    applyPeerStatusFromUi();
                }
            });
        }
        if (peerRefs.statusApplyButton != null) {
            peerRefs.statusApplyButton.addActionListener(e -> applyPeerStatusFromUi());
        }
        if (peerRefs.statusCancelButton != null) {
            peerRefs.statusCancelButton.addActionListener(e -> revertPeerStatusFromUi());
        }
    }

    /** 加入／取消最愛；好友列表會重排並存檔。 */
    private void toggleFavoritePeer(String peerId) {
        if (peerId == null || peerId.isBlank()) {
            return;
        }
        if (!favoritePeerIds.remove(peerId)) {
            favoritePeerIds.add(peerId);
        }
        saveCloudConfig();
        peerTableUi.updatePeerTable(latestPeers);
    }

    String getSelectedPeerClientId() {
        if (peerRefs.peerTable == null) return null;
        int row = peerRefs.peerTable.getSelectedRow();
        if (row < 0) return null;
        Object value = peerRefs.peerTableModel.getValueAt(row, 0);
        return parsePeerRowId(value != null ? value.toString() : null);
    }

    private void openChatWithSelectedPeer() {
        String peerId = getSelectedPeerClientId();
        if (peerId == null) {
            appendLog("[警告] [聊天] 請先在列表中選擇一位同事");
            return;
        }
        if (isSelfClientId(peerId)) {
            appendLog("[警告] [聊天] 無法和本機聊天");
            return;
        }
        openChatForUser(peerId);
    }

    /** 使用者主動開啟聊天：可搶焦點，並處理待決定的直傳。 */
    private void openChatForUser(String peerId) {
        if (peerId == null || peerId.isBlank()) {
            return;
        }
        clearPeerUnread(peerId);
        PeerChatWindow window = ensureChatWindow(peerId);
        window.showAndFocus();
        presentPendingRelayOffer(peerId, window);
    }

    private void refreshOpenChatButton() {
        if (peerRefs.openChatButton == null) {
            return;
        }
        String selected = getSelectedPeerClientId();
        peerRefs.openChatButton.setEnabled(peerInteractionEnabled && selected != null && !isSelfClientId(selected));
        if (peerRefs.transferButton != null) {
            // 傳檔視窗本身可以挑好友；有選就預選，沒選也能開。
            peerRefs.transferButton.setEnabled(peerInteractionEnabled);
        }
    }

    private PeerChatWindow ensureChatWindow(String peerId) {
        PeerChatWindow existing = chatWindows.get(peerId);
        if (existing != null) {
            return existing;
        }
        PeerChatWindow window = new PeerChatWindow(peerId, chatHost, host.appIcon(),
                chatStore.entries(peerId), ADMIN_PEER_ID.equals(peerId));
        window.setPeerOnline(onlinePeerIds.contains(peerId));
        window.setInteractionEnabled(isCloudEnabled() && peerInteractionEnabled);
        window.setFileBusy(peerFileBusy);
        window.setPeerAvatar(peerAvatars.getOrDefault(peerId, ""));
        window.setLocationRelativeTo(host.window());
        int offset = 28 * chatWindows.size();
        java.awt.Point origin = window.getLocation();
        window.setLocation(origin.x + offset, origin.y + offset);
        chatWindows.put(peerId, window);
        return window;
    }

    /** 把一筆紀錄補到已開著的視窗（沒開視窗就只留在紀錄裡）。 */
    private void chatAppend(String peerId, PeerChatStore.Entry entry) {
        PeerChatWindow window = chatWindows.get(peerId);
        if (window != null) {
            window.append(entry);
        }
    }

    private void chatNote(String peerId, String text) {
        if (peerId == null || peerId.isBlank()) {
            return;
        }
        chatAppend(peerId, chatStore.addNote(peerId, text, null));
    }

    private void rememberPeerAvatar(String peerId, String avatar) {
        if (avatar == null || avatar.isBlank()) {
            return;
        }
        applyPeerAvatar(peerId, avatar);
    }

    /** 以心跳 peers snapshot 為準同步頭貼；空白則清掉並讓聊天視窗改畫首字圓圈。 */
    void applyPeerAvatarsFromSnapshot(java.util.List<PeerInfo> peers) {
        if (peers == null) {
            return;
        }
        for (PeerInfo peer : peers) {
            if (peer == null || peer.clientId == null || peer.clientId.isBlank()) {
                continue;
            }
            applyPeerAvatar(peer.clientId, peer.avatar);
        }
    }

    private void applyPeerAvatar(String peerId, String avatar) {
        String value = avatar == null ? "" : avatar.trim();
        if (value.isEmpty()) {
            peerAvatars.remove(peerId);
        } else {
            peerAvatars.put(peerId, value);
        }
        PeerChatWindow window = chatWindows.get(peerId);
        if (window != null) {
            window.setPeerAvatar(value);
        }
    }

    /** 收到同事的訊息：只記紀錄與未讀標記，不開窗、不搶焦點、不出聲。 */
    private void receiveChatMessage(String fromId, String text, String imageEncoded, Long sentAtMs, String avatar) {
        rememberPeerAvatar(fromId, avatar);
        InboundPeerDelivery.deliver(chatWindows, chatStore, fromId, text, imageEncoded, sentAtMs);
        Window focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow();
        if (TaskbarPeerUnread.shouldMarkPeerUnread(chatWindows.get(fromId), focused)) {
            markPeerUnread(fromId);
        } else {
            clearPeerUnread(fromId);
        }
    }

    private void markPeerUnread(String peerId) {
        if (peerId == null || peerId.isBlank() || isSelfClientId(peerId)) {
            return;
        }
        unreadPeerIds.add(peerId);
        refreshPeerUnreadMarkers();
    }

    private void clearPeerUnread(String peerId) {
        if (peerId == null || !unreadPeerIds.remove(peerId)) {
            return;
        }
        refreshPeerUnreadMarkers();
    }

    private void refreshPeerUnreadMarkers() {
        if (peerRefs.peerTable != null) {
            peerRefs.peerTable.putClientProperty(PeerPanelFactory.PEER_UNREAD_CLIENT_KEY, new LinkedHashSet<>(unreadPeerIds));
            peerRefs.peerTable.repaint();
        }
        if (shell() != null) {
            shell().setFriendNavUnread(unreadPeerIds.size());
        }
        TaskbarPeerUnread.syncBadge(unreadPeerIds.size(), host.baseIcons(), this::applyPeerUnreadFrameIcons);
    }

    private void applyPeerUnreadFrameIcons(java.util.List<Image> icons) {
        host.setFrameIcons(icons);
    }

    private final PeerChatWindow.Host chatHost = new PeerChatWindow.Host() {
        @Override
        public boolean canSend(String peerId) {
            return isCloudEnabled() && peerId != null && !ADMIN_PEER_ID.equals(peerId) && !isSelfClientId(peerId);
        }

        @Override
        public void sendMessage(String peerId, String text, String imageEncoded, Consumer<Boolean> done) {
            if (!onlinePeerIds.contains(peerId)) {
                appendLog("[訊息] 【" + peerId + "】目前不在線，無法傳送");
                chatNote(peerId, "對方目前離線，上線後才能傳");
                done.accept(false);
                return;
            }
            heartbeatService.sendPeerMessage(peerId, text, imageEncoded, host::log, ok ->
                    SwingUtilities.invokeLater(() -> {
                        boolean sent = Boolean.TRUE.equals(ok);
                        if (sent) {
                            chatAppend(peerId, chatStore.addMessage(peerId, true, text, imageEncoded, null));
                        } else {
                            chatNote(peerId, "訊息沒有送出，請確認雲端連線");
                        }
                        done.accept(sent);
                    }));
        }

        @Override
        public boolean sendQueuedFiles(String peerId, java.awt.Component owner, java.util.List<java.nio.file.Path> files) {
            if (peerFileBusy) {
                UiFonts.showMessage(
                        owner == null ? host.window() : owner,
                        "還有檔案在傳送，這一批先留在聊天視窗。",
                        "傳送檔案",
                        JOptionPane.INFORMATION_MESSAGE);
                return false;
            }
            return sendChosenFiles(peerId, files == null ? java.util.List.of() : new ArrayList<>(files), owner, "");
        }

        @Override
        public void chatClosed(PeerChatWindow window) {
            chatWindows.remove(window.peerId(), window);
        }

        @Override
        public void chatFocused(PeerChatWindow window) {
            if (window != null) {
                clearPeerUnread(window.peerId());
            }
        }
    };

    private void refreshChatWindows() {
        boolean cloud = isCloudEnabled() && peerInteractionEnabled;
        for (PeerChatWindow window : chatWindows.values()) {
            window.setInteractionEnabled(cloud);
            window.setPeerOnline(onlinePeerIds.contains(window.peerId()));
            window.setFileBusy(peerFileBusy);
        }
    }


    private BufferedImage recentFace(PeerInfo recent) {
        if (recent == null || recent.clientId == null) {
            return null;
        }
        String encoded = peerAvatars.getOrDefault(recent.clientId, "");
        if (recent.clientId.equals(cachedAvatarId) && encoded.equals(cachedAvatarEncoded)) {
            return cachedAvatar;
        }
        cachedAvatarId = recent.clientId;
        cachedAvatarEncoded = encoded;
        cachedAvatar = PeerAvatar.decode(encoded);
        return cachedAvatar;
    }

    private PeerInfo mostRecentPeer() {
        PeerInfo bestOnline = null;
        long bestOnlineAt = Long.MIN_VALUE;
        PeerInfo bestAny = null;
        long bestAnyAt = Long.MIN_VALUE;
        for (PeerInfo peer : latestPeers) {
            if (peer == null) {
                continue;
            }
            long seenAt = peerSeenAt(peer);
            if (bestAny == null || seenAt >= bestAnyAt) {
                bestAny = peer;
                bestAnyAt = seenAt;
            }
            if ("ONLINE".equalsIgnoreCase(peer.status) && (bestOnline == null || seenAt >= bestOnlineAt)) {
                bestOnline = peer;
                bestOnlineAt = seenAt;
            }
        }
        return bestOnline != null ? bestOnline : bestAny;
    }

    private static long peerSeenAt(PeerInfo peer) {
        if (peer.lastSeen == null || peer.lastSeen.isBlank()) {
            return Long.MIN_VALUE;
        }
        try {
            return Instant.parse(peer.lastSeen).toEpochMilli();
        } catch (RuntimeException ex) {
            return Long.MIN_VALUE;
        }
    }

    private void openRecentFriendChat() {
        PeerInfo recent = mostRecentPeer();
        if (!isCloudEnabled() || recent == null || recent.clientId == null || recent.clientId.isBlank()) {
            host.showTab(PluginIds.PEER_TRANSFER);
            return;
        }
        openChatForUser(recent.clientId);
    }

    void promptSendFile() {
        openTransferDialog(null, host.window(), List.of());
    }

    /** 首頁與聊天室共用的傳送視窗。preselectId 有在線就先勾選；initialFiles 先放進清單，按傳送才送出。 */
    private void openTransferDialog(String preselectId, java.awt.Component owner, java.util.List<Path> initialFiles) {
        if (owner == null) {
            owner = host.window();
        }
        if (preselectId != null && preselectId.isBlank()) {
            appendLog("[警告] [檔案] 請先選擇一位同事");
            return;
        }
        if (isSelfClientId(preselectId)) {
            appendLog("[警告] [檔案] 無法傳送檔案給本機");
            return;
        }
        if (!isCloudEnabled()) {
            UiFonts.showMessage(owner, "請先到設定啟用雲端，才能傳檔。", "傳送檔案", JOptionPane.INFORMATION_MESSAGE);
            host.showTab(PluginIds.PEER_TRANSFER);
            return;
        }
        List<TransferPick.Friend> friends = transferFriends();
        if (preselectId != null && friends.stream().noneMatch(friend -> preselectId.equals(friend.clientId))) {
            friends.add(new TransferPick.Friend(
                    preselectId,
                    onlinePeerIds.contains(preselectId),
                    "",
                    peerAvatars.getOrDefault(preselectId, "")));
        }
        if (friends.isEmpty()) {
            UiFonts.showMessage(owner, "目前沒有可傳送的好友。", "傳送檔案", JOptionPane.INFORMATION_MESSAGE);
            host.showTab(PluginIds.PEER_TRANSFER);
            return;
        }
        TransferPick.Result picked = FileTransferDialog.show(owner, friends, preselectId, initialFiles);
        if (picked == null) {
            return;
        }
        if (picked.clientIds().size() == 1) {
            sendChosenFiles(picked.clientIds().get(0), picked.files(), owner, picked.note());
        } else {
            sendChosenFilesToMany(picked.clientIds(), picked.files(), owner, picked.note());
        }
    }

    private List<TransferPick.Friend> transferFriends() {
        List<TransferPick.Friend> friends = new ArrayList<>();
        for (PeerInfo peer : latestPeers) {
            if (peer == null || peer.clientId == null || peer.clientId.isBlank() || isSelfClientId(peer.clientId)) {
                continue;
            }
            friends.add(new TransferPick.Friend(
                    peer.clientId,
                    "ONLINE".equalsIgnoreCase(peer.status),
                    peer.appVersion,
                    peerAvatars.getOrDefault(peer.clientId, "")));
        }
        return friends;
    }

    private enum SendEnd { OK, FAILED, CANCELLED }

    private static void endSend(java.util.function.Consumer<SendEnd> finished, SendEnd end) {
        if (finished != null) {
            finished.accept(end);
        }
    }

    /**
     * 同一批檔案依序傳給多位同事（一次只跑一位，避免進度視窗與忙碌狀態互相打架）。
     * 每位仍各自壓縮、上傳；全部結束後只彙總提示一次。使用者取消其中一位就停止後面的人。
     */
    private void sendChosenFilesToMany(java.util.List<String> clientIds, java.util.List<Path> files,
                                       java.awt.Component owner, String note) {
        if (owner == null) {
            owner = host.window();
        }
        if (clientIds == null || clientIds.isEmpty() || files == null || files.isEmpty()) {
            return;
        }
        java.util.List<String> queue = new ArrayList<>();
        for (String id : clientIds) {
            if (id == null || id.isBlank() || queue.contains(id)) {
                continue;
            }
            if (isSelfClientId(id)) {
                appendLog("[警告] [檔案] 無法傳送檔案給本機");
                continue;
            }
            queue.add(id);
        }
        BatchSend batch = new BatchSend(queue, new ArrayList<>(files), owner, note == null ? "" : note);
        batch.next();
    }

    /** 多人傳送的進行狀態。所有方法都在 EDT 上執行。 */
    private final class BatchSend {
        private final java.util.List<String> queue;
        private final java.util.List<Path> files;
        private final java.awt.Component owner;
        private final String note;
        private final java.util.List<String> sent = new ArrayList<>();
        private final java.util.List<String> failed = new ArrayList<>();
        private int index;
        private boolean stopped;

        private BatchSend(java.util.List<String> queue, java.util.List<Path> files,
                          java.awt.Component owner, String note) {
            this.queue = queue;
            this.files = files;
            this.owner = owner;
            this.note = note;
        }

        void next() {
            if (stopped || index >= queue.size()) {
                summarize();
                return;
            }
            String id = queue.get(index++);
            java.util.function.Consumer<SendEnd> finished = end -> {
                if (end == SendEnd.OK) {
                    sent.add(id);
                } else if (end == SendEnd.CANCELLED) {
                    failed.add(id + "（已取消）");
                    stopped = true;
                } else {
                    failed.add(id);
                }
                next();
            };
            if (onlinePeerIds.contains(id)) {
                startRelaySend(id, files, owner, finished, true);
                sendTransferNote(id, note);
            } else {
                appendLog("[檔案] 【" + id + "】目前不在線，無法傳檔");
                failed.add(id + "（不在線）");
                next();
            }
        }

        private void summarize() {
            if (stopped) {
                for (int i = index; i < queue.size(); i++) {
                    failed.add(queue.get(i) + "（未傳送）");
                }
            }
            if (sent.isEmpty() && failed.isEmpty()) {
                return;
            }
            if (!sent.isEmpty()) {
                celebrateTransfer();
            }
            StringBuilder text = new StringBuilder();
            text.append("已傳送給 ").append(sent.size()).append(" 位");
            if (!sent.isEmpty()) {
                text.append("：").append(String.join("、", sent));
            }
            if (!failed.isEmpty()) {
                text.append("\n未完成 ").append(failed.size()).append(" 位：").append(String.join("、", failed));
            }
            appendLog("[檔案] " + text.toString().replace('\n', ' '));
            UiFonts.showMessage(owner, text.toString(), "傳送檔案",
                    failed.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
        }
    }

    /** @return 已經開始直傳。離線或沒有檔案時為 false。 */
    private boolean sendChosenFiles(String toClientId, java.util.List<Path> files, java.awt.Component owner, String note) {
        if (owner == null) {
            owner = host.window();
        }
        if (toClientId == null || toClientId.isBlank() || files == null || files.isEmpty()) {
            return false;
        }
        if (isSelfClientId(toClientId)) {
            appendLog("[警告] [檔案] 無法傳送檔案給本機");
            return false;
        }
        if (!onlinePeerIds.contains(toClientId)) {
            appendLog("[檔案] 【" + toClientId + "】目前不在線，無法傳檔");
            UiFonts.showWarning(
                    owner,
                    "【" + toClientId + "】目前不在線，無法傳檔。\n雙方都要在線才能直傳。",
                    "傳送檔案");
            return false;
        }
        startRelaySend(toClientId, files, owner);
        sendTransferNote(toClientId, note);
        return true;
    }

    /** 傳檔視窗的選填訊息走原本的同事訊息，不改檔案協定。 */
    private void sendTransferNote(String toClientId, String note) {
        if (note == null || note.isBlank() || toClientId == null || toClientId.isBlank()) {
            return;
        }
        String text = note.trim();
        heartbeatService.sendPeerMessage(toClientId, text, host::log, ok ->
                SwingUtilities.invokeLater(() -> {
                    if (Boolean.TRUE.equals(ok)) {
                        chatAppend(toClientId, chatStore.addMessage(toClientId, true, text, "", null));
                    }
                }));
    }

    private void setSendFileBusy(boolean busy) {
        peerFileBusy = busy;
        refreshChatWindows();
    }

    /** 對方在線：即時直傳，伺服器只在記憶體轉手、不留檔。 */
    private void startRelaySend(String toClientId, java.util.List<Path> files, java.awt.Component owner) {
        startRelaySend(toClientId, files, owner, null, false);
    }

    /**
     * @param finished 這位收件人傳送流程結束後呼叫，可為 null
     * @param quiet    多人批次傳送時為 true：不跳每人一次的成功訊息，也不在每人完成時放動畫
     */
    private void startRelaySend(String toClientId, java.util.List<Path> files, java.awt.Component owner,
                                java.util.function.Consumer<SendEnd> finished, boolean quiet) {
        setSendFileBusy(true);
        PeerChatWindow chat = ensureChatWindow(toClientId);
        chat.showAndFocus();
        PeerChatRelayCard card = chat.addRelayCard();
        TransferCancel cancel = new TransferCancel();
        card.setOnCancel(cancel::cancel);
        String displayName = HeartbeatService.displayNameOf(files);
        card.showOutboundTransfer(displayName, "");
        card.setPreparing(files.size() > 1
                ? "正在壓縮 " + files.size() + " 個項目…"
                : Files.isDirectory(files.get(0))
                ? "正在壓縮資料夾「" + displayName + "」…"
                : "正在通知【" + toClientId + "】…");
        StringBuilder failDetail = new StringBuilder();
        heartbeatService.sendPeerFileRelay(
                toClientId,
                files,
                msg -> {
                    appendLog(msg);
                    if (msg != null && msg.contains("[失敗]")) {
                        failDetail.setLength(0);
                        failDetail.append(msg);
                    }
                },
                (done, total) -> card.setProgress(done, total, true),
                card::setStatus,
                cancel,
                outcome -> SwingUtilities.invokeLater(() -> {
                    setSendFileBusy(false);
                    switch (outcome) {
                        case DELIVERED:
                            card.finishSuccess(true, displayName);
                            chatNote(toClientId, "已直傳「" + displayName + "」");
                            if (!quiet) {
                                celebrateTransfer();
                            }
                            endSend(finished, SendEnd.OK);
                            break;
                        case UNSUPPORTED_SERVER:
                            card.finishFailure("伺服器尚未支援直傳，請更新雲端後再試。");
                            if (!quiet) {
                                UiFonts.showWarning(owner, "伺服器尚未支援直傳，請更新雲端後再試。", "傳送檔案");
                            }
                            endSend(finished, SendEnd.FAILED);
                            break;
                        case RECIPIENT_UNAVAILABLE:
                            card.finishFailure("【" + toClientId + "】目前無法直傳。");
                            if (!quiet) {
                                UiFonts.showWarning(
                                        owner,
                                        "【" + toClientId + "】目前無法直傳（剛離線，或桌面端版本較舊）。",
                                        "傳送檔案");
                            }
                            endSend(finished, SendEnd.FAILED);
                            break;
                        case FAILED:
                            String detail = failDetail.toString().trim();
                            card.finishFailure(detail.isEmpty()
                                    ? "直傳沒有完成。對方可能拒收、逾時未接收，或連線中斷。"
                                    : detail);
                            if (!quiet) {
                                UiFonts.showWarning(
                                        owner,
                                        "直傳沒有完成。對方可能拒收、逾時未接收，或連線中斷。"
                                                + (detail.isEmpty() ? "" : "\n\n" + detail),
                                        "傳送檔案");
                            }
                            endSend(finished, SendEnd.FAILED);
                            break;
                        case CANCELLED:
                            card.finishCancelled();
                            endSend(finished, SendEnd.CANCELLED);
                            break;
                        default:
                            card.finishFailure("直傳沒有完成。");
                            endSend(finished, SendEnd.FAILED);
                            break;
                    }
                }));
    }

    /**
     * 在線排前面，離線排後面。最愛只在同一組裡排最上面，組內維持原本順序。
     */
    static List<PeerInfo> orderPeers(List<PeerInfo> peers, Set<String> favorites) {
        return PeerOrdering.orderPeers(peers, favorites);
    }

    void setPeerInteractionEnabled(boolean enabled) {
        peerInteractionEnabled = enabled;
        refreshOpenChatButton();
        refreshChatWindows();
    }

    String parsePeerRowId(String displayId) {
        if (displayId == null) {
            return null;
        }
        if (displayId.endsWith(SELF_PEER_SUFFIX)) {
            return displayId.substring(0, displayId.length() - SELF_PEER_SUFFIX.length());
        }
        return displayId;
    }

    private boolean isSelfClientId(String clientId) {
        return clientId != null && clientId.equals(heartbeatService.getClientId());
    }

    /** 傳檔完成時笑一下。進度更新不要呼叫。 */
    private void celebrateTransfer() {
        if (shell() != null) {
            shell().flashEvent("傳檔完成了。", 4000L);
        }
    }

    /** 舊版客戶端仍可能送出的 21 點協定字串；靜默忽略。 */
    static boolean isQuietlyIgnoredPeerText(String text) {
        return text != null && text.startsWith("GAME|bj|v1|");
    }

    private void showPeerMessage(String fromId, String text, Long sentAtMs, String avatar) {
        if (isQuietlyIgnoredPeerText(text)) {
            return;
        }
        String timeLabel = formatPeerMessageTime(sentAtMs);
        appendLog("[訊息] 【戳】（" + timeLabel + "）來自【" + fromId + "】：" + text);
        receiveChatMessage(fromId, text, "", sentAtMs, avatar);
    }

    private void showPeerImageMessage(String fromId, String text, String imageEncoded, Long sentAtMs, String avatar) {
        String timeLabel = formatPeerMessageTime(sentAtMs);
        String safeText = text == null ? "" : text;
        java.util.List<String> images = ChatProtocol.splitPeerImages(imageEncoded);
        int count = images == null ? 1 : images.size();
        appendLog("[訊息] 【戳】（" + timeLabel + "）來自【" + fromId + "】（含"
                + (count > 1 ? " " + count + " 張圖片" : "圖片") + "）："
                + (safeText.isEmpty() ? "（僅圖片）" : safeText));
        receiveChatMessage(fromId, safeText, imageEncoded, sentAtMs, avatar);
    }

    private void showPeerRelayOffer(String fromId, String relayId, String filename, long size,
                                    boolean folder, Long sentAtMs) {
        String timeLabel = formatPeerMessageTime(sentAtMs);
        String sanitized = PeerFileRules.sanitizeFilename(filename);
        String safeName = sanitized.isEmpty() ? "download" : sanitized;
        String sizeLabel = PeerFileRules.formatSize(Math.max(0, size));
        appendLog("[檔案] （" + timeLabel + "）【" + fromId + "】要直傳「" + safeName + "」（" + sizeLabel + "）");
        chatNote(fromId, "對方要直傳「" + safeName + "」（" + sizeLabel + "）");
        pendingRelayOffers.put(relayId, new PendingRelayOffer(fromId, relayId, safeName, size, folder, sentAtMs));
        PeerChatWindow openWindow = InboundPeerRelayOffer.openChatWindow(chatWindows, fromId);
        if (openWindow != null) {
            presentPendingRelayOffer(fromId, openWindow);
        } else {
            markPeerUnread(fromId);
        }
    }

    private void presentPendingRelayOffer(String peerId, PeerChatWindow window) {
        if (peerId == null || window == null) {
            return;
        }
        java.util.List<PendingRelayOffer> offers = new java.util.ArrayList<>();
        for (Map.Entry<String, PendingRelayOffer> entry : pendingRelayOffers.entrySet()) {
            PendingRelayOffer offer = entry.getValue();
            if (peerId.equals(offer.fromId)) {
                offers.add(offer);
            }
        }
        if (offers.isEmpty()) {
            return;
        }
        for (PendingRelayOffer offer : offers) {
            pendingRelayOffers.remove(offer.relayId);
            String sizeLabel = PeerFileRules.formatSize(Math.max(0, offer.size));
            PeerChatRelayCard card = window.addRelayCard();
            card.showInboundOffer(
                    offer.fromId,
                    offer.safeName,
                    sizeLabel,
                    offer.folder,
                    PeerFileRules.RELAY_ACCEPT_TIMEOUT_MS,
                    () -> pickRelaySavePath(offer.fromId, offer.relayId, offer.safeName, window, card),
                    () -> {
                        declineRelay(offer.relayId);
                        card.setOfferClosed("已拒收");
                        appendLog("[檔案] 已拒收「" + offer.safeName + "」");
                    });
        }
    }

    private static final class PendingRelayOffer {
        final String fromId;
        final String relayId;
        final String safeName;
        final long size;
        final boolean folder;
        final Long sentAtMs;

        PendingRelayOffer(String fromId, String relayId, String safeName, long size, boolean folder, Long sentAtMs) {
            this.fromId = fromId;
            this.relayId = relayId;
            this.safeName = safeName;
            this.size = size;
            this.folder = folder;
            this.sentAtMs = sentAtMs;
        }
    }

    private void declineRelay(String relayId) {
        heartbeatService.declinePeerRelay(relayId, host::log);
    }

    /** 選儲存位置不佔住畫面，採用非模態檔案對話框。 */
    private void pickRelaySavePath(String fromId, String relayId, String safeName, Component dialogParent,
                                   PeerChatRelayCard offerCard) {
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setDialogTitle("儲存同事直傳的檔案");
        Path downloadDir = PeerFileRules.defaultDownloadDirectory();
        chooser.setCurrentDirectory(downloadDir.toFile());
        chooser.setSelectedFile(downloadDir.resolve(safeName).toFile());
        UiFonts.showModelessSave(dialogParent, chooser, file -> {
            if (file == null) {
                declineRelay(relayId);
                appendLog("[檔案] 已取消儲存「" + safeName + "」");
                offerCard.setOfferClosed("已取消（未選儲存位置）");
                return;
            }
            Path dest = PeerFileRules.resolveSavePath(file.toPath(), safeName);
            if (Files.exists(dest)) {
                UiFonts.showModelessConfirm(
                        dialogParent,
                        "檔案已存在，要覆蓋嗎？\n" + dest.toAbsolutePath(),
                        "儲存檔案",
                        "覆蓋",
                        "取消",
                        () -> startRelayReceive(fromId, relayId, safeName, dest, dialogParent, offerCard),
                        () -> {
                            declineRelay(relayId);
                            appendLog("[檔案] 已取消覆蓋「" + dest.getFileName() + "」");
                            offerCard.setOfferClosed("已取消（不覆蓋）");
                        });
                return;
            }
            startRelayReceive(fromId, relayId, safeName, dest, dialogParent, offerCard);
        }, () -> {
            declineRelay(relayId);
            appendLog("[檔案] 已取消儲存「" + safeName + "」");
            offerCard.setOfferClosed("已取消（未選儲存位置）");
        });
    }

    private void startRelayReceive(
            String fromId, String relayId, String safeName, Path dest, Component dialogParent,
            PeerChatRelayCard offerCard) {
        StringBuilder failDetail = new StringBuilder();
        PeerChatWindow chat = dialogParent instanceof PeerChatWindow
                ? (PeerChatWindow) dialogParent
                : ensureChatWindow(fromId);
        PeerChatRelayCard card = chat.addRelayCard();
        TransferCancel cancel = new TransferCancel();
        card.setOnCancel(cancel::cancel);
        // 開始接收了：上方「請在 3 分鐘內決定」的確認卡收起來，只留進度卡
        offerCard.collapse();
        card.showInboundTransfer(safeName, "");
        card.setPreparing("正在連線，等待【" + fromId + "】送出「" + safeName + "」…");
        heartbeatService.receivePeerRelay(relayId, dest, msg -> {
            appendLog(msg);
            if (msg != null && (msg.contains("[失敗]") || msg.contains("[警告]"))) {
                failDetail.setLength(0);
                failDetail.append(msg);
            }
        }, (done, total) -> card.setProgress(done, total, false), card::setStatus, cancel, ok ->
                SwingUtilities.invokeLater(() -> {
                    if (ok) {
                        celebrateTransfer();
                        card.showSaved(dest);
                    } else if (!cancel.isCancelled()) {
                        String detail = failDetail.toString().trim();
                        card.finishFailure(detail.isEmpty()
                                ? "直傳沒有完成。對方可能已取消或離線。"
                                : detail);
                    } else {
                        card.finishCancelled();
                    }
                }));
    }

    private Path avatarFile() {
        return PeerAvatar.fileBeside(host.configPath());
    }

    private void applyAvatarFromConfig(ConfigPersistenceService.CloudConfig config) {
        String encoded = "";
        if (config != null && config.customAvatar) {
            encoded = PeerAvatar.loadEncoded(avatarFile());
            if (encoded.isEmpty()) {
                config.customAvatar = false;
            }
        }
        if (encoded.isEmpty()) {
            encoded = PeerAvatar.defaultEncoded();
        }
        heartbeatService.setAvatarEncoded(encoded);
        refreshAvatarPreview(encoded);
    }

    private void applyPeerStatusFromConfig(ConfigPersistenceService.CloudConfig config) {
        String text = config == null ? "" : com.example.PeerFileRules.sanitizeStatusText(config.statusText);
        heartbeatService.setStatusText(text);
        if (peerRefs.statusTextField != null) {
            String shown = peerRefs.statusTextField.getText();
            if (!text.equals(shown)) {
                peerRefs.statusTextField.setText(text);
            }
            com.example.ui.ConfirmEditSupport.setCommitted(peerRefs.statusTextField, text);
        }
        if (config() != null) {
            config().statusText = text;
        }
        updateStatusApplyButtonState();
    }

    private void applyPeerStatusFromUi() {
        if (peerRefs.statusTextField == null || host.suppressConfigSave()) {
            return;
        }
        String text = com.example.PeerFileRules.sanitizeStatusText(peerRefs.statusTextField.getText());
        if (!text.equals(peerRefs.statusTextField.getText())) {
            peerRefs.statusTextField.setText(text);
            return;
        }
        boolean statusChanged = !text.equals(com.example.PeerFileRules.sanitizeStatusText(heartbeatService.getStatusText()));
        heartbeatService.setStatusText(text);
        if (config() != null) {
            config().statusText = text;
        }
        saveCloudConfig();
        if (statusChanged) {
            showQuietNotice(text.isEmpty() ? "已清除狀態" : "狀態已儲存");
        }
        com.example.ui.ConfirmEditSupport.setCommitted(peerRefs.statusTextField, text);
        updateStatusApplyButtonState();
    }

    private void revertPeerStatusFromUi() {
        if (peerRefs.statusTextField == null) {
            return;
        }
        com.example.ui.ConfirmEditSupport.revertText(peerRefs.statusTextField);
        updateStatusApplyButtonState();
    }

    private void updateStatusApplyButtonState() {
        if (peerRefs.statusTextField == null) {
            return;
        }
        String draft = com.example.PeerFileRules.sanitizeStatusText(peerRefs.statusTextField.getText());
        String effective = com.example.PeerFileRules.sanitizeStatusText(heartbeatService.getStatusText());
        boolean dirty = com.example.ui.ConfirmEditSupport.isDirty(draft, effective);
        com.example.ui.ConfirmEditSupport.syncButtons(
                peerRefs.statusApplyButton, peerRefs.statusCancelButton, dirty, dirty);
    }

    private void refreshAvatarPreview(String encoded) {
        if (peerRefs.avatarPreview == null) {
            return;
        }
        peerRefs.avatarPreview.setIcon(PeerAvatar.previewIcon(
                encoded, PeerAvatar.defaultSource(), PeerAvatar.PREVIEW_SIZE));
        if (peerRefs.clearAvatarButton != null) {
            boolean custom = config() != null
                    && config().customAvatar;
            peerRefs.clearAvatarButton.setEnabled(custom);
        }
    }

    private void choosePeerAvatar() {
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setDialogTitle("選擇大頭照");
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                "圖片檔 (JPG / PNG / GIF)", "jpg", "jpeg", "png", "gif"));
        int result = UiFonts.showOpenDialog(chooser, host.window());
        if (result != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return;
        }
        try {
            String encoded = PeerAvatar.importImage(chooser.getSelectedFile().toPath(), avatarFile());
            heartbeatService.setAvatarEncoded(encoded);
            if (config() != null) {
                config().customAvatar = true;
            }
            refreshAvatarPreview(encoded);
            saveCloudConfig();
            appendLog("[設定] 已更新訊息大頭照，對方下次收到訊息或圖片時會看到");
        } catch (Exception ex) {
            appendLog("[失敗] 無法使用這張大頭照：" + ex.getMessage());
            UiFonts.showWarning(
                    host.window(),
                    "無法讀取這張圖片，請改選 JPG、PNG 或 GIF。",
                    "大頭照");
        }
    }

    private void clearPeerAvatar() {
        PeerAvatar.deleteFile(avatarFile());
        heartbeatService.setAvatarEncoded(PeerAvatar.defaultEncoded());
        if (config() != null) {
            config().customAvatar = false;
        }
        refreshAvatarPreview(PeerAvatar.defaultEncoded());
        saveCloudConfig();
        appendLog("[設定] 已還原預設大頭照");
    }

    private static Long parseEpochMillis(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static long parseLongOrZero(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static String formatPeerMessageTime(Long epochMs) {
        LocalDateTime time = (epochMs != null && epochMs > 0)
                ? java.time.LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochMilli(epochMs),
                        java.time.ZoneId.systemDefault())
                : LocalDateTime.now();
        return time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    private void applyClientIdFromUI(boolean persist) {
        if (host.suppressConfigSave()) return;
        if (peerRefs.clientIdCombo == null) return;
        Object item = peerRefs.clientIdCombo.getSelectedItem();
        if (item == null) return;
        String clientId = item.toString().trim();
        if (clientId.isEmpty()) return;

        String previous = heartbeatService.getClientId();
        String normalizedNew = PeerFileRules.normalizeClientId(clientId);
        boolean changed = !normalizedNew.isEmpty() && !normalizedNew.equals(previous);

        ensureClientIdOption(clientId);
        heartbeatService.setClientId(clientId);
        refreshWindowTitle();
        if (!isCloudEnabled()) {
            peerTableUi.refreshPeerInteractionState();
        }
        if (persist) {
            saveCloudConfig();
        }
        if (changed) {
            appendLog("[裝置] 裝置 ID 已改為 " + heartbeatService.getClientId());
            showClientIdSavedFeedback();
        }
        com.example.ui.ConfirmEditSupport.setCommitted(peerRefs.clientIdCombo, heartbeatService.getClientId());
        updateClientIdApplyButtonState();
    }

    private void revertClientIdFromUi() {
        if (peerRefs.clientIdCombo == null) {
            return;
        }
        boolean previous = host.suppressConfigSave();
        host.suppressConfigSave(true);
        try {
            com.example.ui.ConfirmEditSupport.revertCombo(peerRefs.clientIdCombo);
        } finally {
            host.suppressConfigSave(previous);
        }
        updateClientIdApplyButtonState();
    }

    private String clientIdDraftFromUi() {
        if (peerRefs.clientIdCombo == null) {
            return "";
        }
        java.awt.Component editor = peerRefs.clientIdCombo.getEditor().getEditorComponent();
        if (editor instanceof javax.swing.text.JTextComponent) {
            return ((javax.swing.text.JTextComponent) editor).getText();
        }
        Object item = peerRefs.clientIdCombo.getSelectedItem();
        return item != null ? item.toString() : "";
    }

    private void updateClientIdApplyButtonState() {
        String draft = clientIdDraftFromUi();
        String effective = heartbeatService.getClientId();
        boolean canSave = ClientIdApplyUi.isApplyEnabled(draft, effective);
        String draftNorm = com.example.PeerFileRules.normalizeClientId(draft);
        String effectiveNorm = com.example.PeerFileRules.normalizeClientId(effective);
        boolean dirty = com.example.ui.ConfirmEditSupport.isDirty(draftNorm, effectiveNorm);
        com.example.ui.ConfirmEditSupport.syncButtons(
                peerRefs.clientIdApplyButton, peerRefs.clientIdCancelButton, dirty, canSave);
    }

    private void showClientIdSavedFeedback() {
        showQuietNotice("裝置 ID 已儲存");
    }

    private void ensureClientIdOption(String clientId) {
        if (clientId == null || clientId.isBlank() || peerRefs.clientIdCombo == null) return;
        javax.swing.ComboBoxModel<String> model = peerRefs.clientIdCombo.getModel();
        for (int i = 0; i < model.getSize(); i++) {
            if (clientId.equals(model.getElementAt(i))) {
                return;
            }
        }
        peerRefs.clientIdCombo.addItem(clientId);
    }

    private void applyHeartbeatTokenFromUI() {
        if (serverRefs.heartbeatTokenField != null) {
            char[] tokenChars = serverRefs.heartbeatTokenField.getPassword();
            if (tokenChars.length > 0) {
                heartbeatService.setHeartbeatToken(new String(tokenChars));
            }
        }
    }

    void startHeartbeatService() {
        if (!host.cloudChecked() || serverRefs.serverUrlCombo == null) return;
        String serverUrl = RecentValuesHelper.getValue(serverRefs.serverUrlCombo);
        if (!serverUrl.isEmpty()) {
            CloudEndpointSettings.setServerUrl(serverUrl);
            applyHeartbeatTokenFromUI();
            saveCloudConfig();
            heartbeatService.startHeartbeat(serverUrl, host::log, isOk -> {
                SwingUtilities.invokeLater(() -> {
                    if (serverRefs.enableServerCheckBox != null && !serverRefs.enableServerCheckBox.isSelected()) {
                        serverRefs.heartbeatStatusLabel.setText("[離線] 未連線 (已停用)");
                        serverRefs.heartbeatStatusLabel.setForeground(NightTheme.MUTED);
                        return;
                    }
                    LocalTime now = LocalTime.now();
                    if (isOk) {
                        lastHeartbeatOk = now;
                        serverRefs.heartbeatStatusLabel.setText(HeartbeatStatusText.connected(now));
                        serverRefs.heartbeatStatusLabel.setForeground(NightTheme.MUTED);
                    } else {
                        serverRefs.heartbeatStatusLabel.setText(heartbeatService.isLocalNetworkOutage()
                                ? HeartbeatStatusText.localNetworkDown()
                                : HeartbeatStatusText.disconnected(lastHeartbeatOk));
                        serverRefs.heartbeatStatusLabel.setForeground(ALERT_RED);
                    }
                    refreshMainStatusBar();
                });
            });
        }
    }

    /** 接上心跳的各種回呼：任務、好友列表、更新通知與伺服器指令。 */
    void bindHeartbeat() {
        heartbeatService.setTasksProvider(host.tasks());
        heartbeatService.setPeersListener(peers ->
                SwingUtilities.invokeLater(() -> peerTableUi.updatePeerTable(peers)));
        heartbeatService.setUpdateListener(notice ->
                SwingUtilities.invokeLater(() -> host.serverUpdateNotice(notice)));
        heartbeatService.setCommandListener(command -> {
            if ("CANCEL_SCHEDULE".equalsIgnoreCase(command)) {
                SwingUtilities.invokeLater(() -> {
                    com.example.plugin.host.ScheduleFeature feature = CoreServices.scheduleFeature();
                    if (feature != null) {
                        feature.handleRemoteCancelAll();
                    }
                });
            } else if (command.startsWith("CANCEL_TASK:")) {
                String taskId = command.substring("CANCEL_TASK:".length()).trim();
                SwingUtilities.invokeLater(() -> {
                    com.example.plugin.host.ScheduleFeature feature = CoreServices.scheduleFeature();
                    if (feature != null) {
                        feature.handleRemoteCancelTask(taskId);
                    }
                });
            } else if (command.startsWith("MSG|")) {
                // MSG|fromId|sentAtMs|avatar|text（sentAtMs／avatar 可為空；text 可含 |）
                String[] parts = command.split("\\|", 5);
                if (parts.length >= 5) {
                    String fromId = parts[1];
                    Long sentAtMs = parseEpochMillis(parts[2]);
                    String avatar = parts[3];
                    String text = parts[4];
                    SwingUtilities.invokeLater(() -> showPeerMessage(fromId, text, sentAtMs, avatar));
                } else if (parts.length >= 4) {
                    String fromId = parts[1];
                    Long sentAtMs = parseEpochMillis(parts[2]);
                    String text = parts[3];
                    SwingUtilities.invokeLater(() -> showPeerMessage(fromId, text, sentAtMs, ""));
                } else if (parts.length >= 3) {
                    String fromId = parts[1];
                    String text = parts[2];
                    SwingUtilities.invokeLater(() -> showPeerMessage(fromId, text, null, ""));
                }
            } else if (command.startsWith("MSGI|")) {
                // MSGI|fromId|sentAtMs|avatar|image|text（avatar／text 可為空；text 可含 |）
                String[] parts = command.split("\\|", 6);
                if (parts.length >= 5) {
                    String fromId = parts[1];
                    Long sentAtMs = parseEpochMillis(parts[2]);
                    String avatar = parts[3];
                    String image = parts[4];
                    String text = parts.length >= 6 ? parts[5] : "";
                    SwingUtilities.invokeLater(() -> showPeerImageMessage(fromId, text, image, sentAtMs, avatar));
                }
            } else if (command.startsWith("RELAY|")) {
                // RELAY|base64fromId|relayId|size|kind|sentAtMs|filename（filename 可含 |）
                String[] parts = command.split("\\|", 7);
                if (parts.length >= 7) {
                    String fromId = PeerFileRules.decodeName(parts[1]);
                    String relayId = parts[2];
                    long size = parseLongOrZero(parts[3]);
                    boolean folder = PeerFileRules.isFolderKind(parts[4]);
                    Long sentAtMs = parseEpochMillis(parts[5]);
                    String filename = parts[6];
                    SwingUtilities.invokeLater(() ->
                            showPeerRelayOffer(fromId, relayId, filename, size, folder, sentAtMs));
                }
            }
        });
    }


    // ---- 外掛生命週期與設定 ----

    /** 組好友分頁（含內網傳檔區）並接好所有事件。 */
    JComponent buildPanel(Runnable showCloudSettings) {
        peerRefs.lanHubPanel = serverRefs.lanHubPanel;
        JComponent panel = PeerTabPanel.build(peerRefs, showCloudSettings);
        bindPeerInteractionListeners();
        bindClientIdListeners();
        return panel;
    }

    private void bindClientIdListeners() {
        peerRefs.clientIdCombo.addActionListener(e -> applyClientIdFromUI(true));
        java.awt.Component editor = peerRefs.clientIdCombo.getEditor().getEditorComponent();
        editor.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                applyClientIdFromUI(true);
            }
        });
        peerRefs.clientIdCombo.addItemListener(e -> {
            if (e.getStateChange() == ItemEvent.SELECTED) {
                updateClientIdApplyButtonState();
            }
        });
        if (editor instanceof javax.swing.text.JTextComponent) {
            javax.swing.text.JTextComponent textEditor = (javax.swing.text.JTextComponent) editor;
            textEditor.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent ev) {
                    updateClientIdApplyButtonState();
                }

                @Override
                public void removeUpdate(DocumentEvent ev) {
                    updateClientIdApplyButtonState();
                }

                @Override
                public void changedUpdate(DocumentEvent ev) {
                    updateClientIdApplyButtonState();
                }
            });
        }
        if (peerRefs.clientIdApplyButton != null) {
            peerRefs.clientIdApplyButton.addActionListener(e -> applyClientIdFromUI(true));
        }
        if (peerRefs.clientIdCancelButton != null) {
            peerRefs.clientIdCancelButton.addActionListener(e -> revertClientIdFromUi());
        }
    }

    /** 設定檔載入後套用好友相關設定。 */
    void applyConfig(ConfigPersistenceService.CloudConfig config) {
        favoritePeerIds.clear();
        if (config.favoritePeers != null) {
            for (String id : config.favoritePeers) {
                if (id != null && !id.isBlank()) {
                    favoritePeerIds.add(id.trim());
                }
            }
        }
        if (peerRefs.clientIdCombo != null && config.clientId != null) {
            ensureClientIdOption(config.clientId);
            peerRefs.clientIdCombo.setSelectedItem(config.clientId);
            heartbeatService.setClientId(config.clientId);
            com.example.ui.ConfirmEditSupport.setCommitted(peerRefs.clientIdCombo, config.clientId);
            updateClientIdApplyButtonState();
        }
        refreshWindowTitle();
        if (config.heartbeatToken != null) {
            heartbeatService.setHeartbeatToken(config.heartbeatToken);
        }
        if (serverRefs.trustAllSslCheckBox != null) {
            heartbeatService.setTrustAllSsl(config.trustAllSsl);
        }
        applyAvatarFromConfig(config);
        applyPeerStatusFromConfig(config);
        peerTableUi.refreshPeerInteractionState();
    }

    /** 存檔前把好友相關設定寫回。 */
    void captureConfig(ConfigPersistenceService.CloudConfig config) {
        Object clientItem = peerRefs.clientIdCombo == null ? null : peerRefs.clientIdCombo.getSelectedItem();
        if (clientItem != null) {
            config.clientId = clientItem.toString().trim();
        }
        List<String> favorites = new ArrayList<>(favoritePeerIds);
        java.util.Collections.sort(favorites);
        config.favoritePeers = favorites;
        if (peerRefs.statusTextField != null) {
            config.statusText = com.example.PeerFileRules.sanitizeStatusText(peerRefs.statusTextField.getText());
            heartbeatService.setStatusText(config.statusText);
        } else {
            config.statusText = com.example.PeerFileRules.sanitizeStatusText(config.statusText);
        }
    }

    /** 使用者在設定頁勾選或取消連線。 */
    void cloudToggled(boolean enabled) {
        if (enabled) {
            appendLog("[連線] 已勾選啟用雲端狀態回報，啟動單向心跳中...");
            peerTableUi.refreshPeerInteractionState();
            startHeartbeatService();
        } else {
            appendLog("[離線] 已取消勾選，斷開雲端狀態回報（本機獨立運作模式）。");
            heartbeatService.stopHeartbeat();
            serverRefs.heartbeatStatusLabel.setText("[離線] 未連線 (已停用)");
            serverRefs.heartbeatStatusLabel.setForeground(NightTheme.MUTED);
            peerTableUi.refreshPeerInteractionState();
        }
    }

    void shutdown() {
        heartbeatService.stopHeartbeat();
    }

    boolean transferBusy() {
        return peerFileBusy;
    }

    String statusLine() {
        return peerRefs.peerStatusLabel == null ? ""
                : com.example.ui.CompactShellPanels.plainText(peerRefs.peerStatusLabel.getText());
    }

    PeerFeature.HomeFriends homeSummary() {
        String recentName = "還沒有好友";
        String recentState = "";
        PeerInfo recent = mostRecentPeer();
        BufferedImage recentFace = null;
        boolean recentKnown = false;
        if (recent != null) {
            recentName = recent.clientId;
            recentState = "ONLINE".equalsIgnoreCase(recent.status) ? "在線" : "離線";
            recentFace = recentFace(recent);
            recentKnown = true;
        } else if (!isCloudEnabled()) {
            recentName = "雲端未啟用";
        }
        return new PeerFeature.HomeFriends(onlinePeerIds.size(), recentName, recentState, recentFace, recentKnown);
    }

    boolean openRecentFriend() {
        PeerInfo recent = mostRecentPeer();
        if (!isCloudEnabled() || recent == null || recent.clientId == null || recent.clientId.isBlank()) {
            return false;
        }
        openChatForUser(recent.clientId);
        return true;
    }

    void refreshUnreadBadge() {
        TaskbarPeerUnread.syncBadge(unreadPeerIds.size(), host.baseIcons(), this::applyPeerUnreadFrameIcons);
    }
}
