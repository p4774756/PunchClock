package com.example.plugin.peers;

import java.awt.Image;
import java.awt.Taskbar;
import java.awt.Window;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * macOS Dock／工作列：好友未讀徽章（只更新圖示角標，不跳動、不閃爍）；不支援時靜默略過。
 */
public final class TaskbarPeerUnread {

    private TaskbarPeerUnread() {}

    /** 與導覽「好友與傳檔」紅點同一未讀人數；0 表示清除徽章。 */
    public static String badgeTextForPeerUnreadCount(int unreadPeerCount) {
        int count = Math.max(0, unreadPeerCount);
        if (count <= 0) {
            return "";
        }
        if (count > 9) {
            return "9+";
        }
        return String.valueOf(count);
    }

    /**
     * 收到同事訊息時，是否要標成未讀。
     * 該同事的聊天視窗已顯示，且視窗作用中或本身就是目前焦點時，回傳 {@code false}。
     */
    public static boolean shouldMarkPeerUnread(PeerChatWindow peerWindow, Window focusedWindow) {
        if (peerWindow == null) {
            return true;
        }
        return shouldMarkPeerUnread(peerWindow.isShowing(), peerWindow.isActive(), peerWindow, focusedWindow);
    }

    /**
     * 可單測的未讀決策：視窗已顯示且（作用中或就是目前焦點）時不要標未讀。
     */
    public static boolean shouldMarkPeerUnread(
            boolean showing, boolean active, Object peerWindow, Object focusedWindow) {
        if (peerWindow == null) {
            return true;
        }
        return !(showing && (active || peerWindow == focusedWindow));
    }

    /**
     * 聊天視窗取得焦點或被啟動時，清掉該同事未讀並回傳更新後的徽章文字。
     */
    public static String clearUnreadAndBadgeText(Set<String> unreadPeerIds, String peerId) {
        if (unreadPeerIds != null && peerId != null) {
            unreadPeerIds.remove(peerId);
        }
        int count = unreadPeerIds == null ? 0 : unreadPeerIds.size();
        return badgeTextForPeerUnreadCount(count);
    }

    public static void syncBadge(int unreadPeerCount) {
        syncBadge(unreadPeerCount, null, null);
    }

    /**
     * 同步未讀徽章：macOS 等走 Dock {@code setIconBadge}；否則以 {@code setFrameIcons} 套用疊圖圖示。
     */
    public static void syncBadge(
            int unreadPeerCount, List<Image> baseIcons, Consumer<List<Image>> setFrameIcons) {
        boolean usedNativeBadge = false;
        try {
            if (Taskbar.isTaskbarSupported()) {
                Taskbar taskbar = Taskbar.getTaskbar();
                String badge = badgeTextForPeerUnreadCount(unreadPeerCount);
                boolean textBadge = taskbar.isSupported(Taskbar.Feature.ICON_BADGE_TEXT);
                boolean numberBadge = taskbar.isSupported(Taskbar.Feature.ICON_BADGE_NUMBER);
                if (textBadge) {
                    taskbar.setIconBadge(badge);
                    usedNativeBadge = true;
                } else if (numberBadge) {
                    taskbar.setIconBadge(badge);
                    usedNativeBadge = true;
                }
                if (!usedNativeBadge && setFrameIcons != null && baseIcons != null && !baseIcons.isEmpty()) {
                    applyComposedFrameAndTaskbarIcons(taskbar, baseIcons, unreadPeerCount, setFrameIcons);
                } else if (usedNativeBadge && baseIcons != null && !baseIcons.isEmpty()) {
                    if (setFrameIcons != null) {
                        setFrameIcons.accept(baseIcons);
                    }
                    if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
                        taskbar.setIconImage(baseIcons.get(baseIcons.size() - 1));
                    }
                }
            } else if (setFrameIcons != null && baseIcons != null && !baseIcons.isEmpty()) {
                applyComposedFrameAndTaskbarIcons(null, baseIcons, unreadPeerCount, setFrameIcons);
            }
        } catch (Exception ignored) {
            if (setFrameIcons != null && baseIcons != null && !baseIcons.isEmpty()) {
                try {
                    List<Image> icons = TaskbarPeerUnreadIcons.composeTaskbarIcons(baseIcons, unreadPeerCount);
                    setFrameIcons.accept(icons);
                } catch (Exception ignoredAgain) {
                    // 疊圖失敗時略過
                }
            }
        }
    }

    private static void applyComposedFrameAndTaskbarIcons(
            Taskbar taskbar,
            List<Image> baseIcons,
            int unreadPeerCount,
            Consumer<List<Image>> setFrameIcons) {
        List<Image> icons = TaskbarPeerUnreadIcons.composeTaskbarIcons(baseIcons, unreadPeerCount);
        setFrameIcons.accept(icons);
        if (taskbar != null && taskbar.isSupported(Taskbar.Feature.ICON_IMAGE) && !icons.isEmpty()) {
            taskbar.setIconImage(icons.get(icons.size() - 1));
        }
    }
}
