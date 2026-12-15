package com.example.plugin.peers;

import java.awt.Desktop;
import java.awt.Frame;
import java.awt.Image;
import java.awt.Taskbar;
import java.awt.Window;
import java.awt.desktop.AppForegroundEvent;
import java.awt.desktop.AppForegroundListener;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * macOS Dock／工作列：好友未讀徽章（只更新圖示角標，不跳動、不閃爍）；不支援時靜默略過。
 */
public final class TaskbarPeerUnread {

    private static volatile boolean appForegroundTracking;
    private static volatile boolean appInForeground = true;
    private static volatile boolean foregroundListenerInstalled;
    /** 回到前景時要做的事；外掛重新載入時會換成新的，不會呼叫到舊的控制器。 */
    private static volatile Runnable foregroundCallback;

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
     * 安裝 App 前景監聽（支援時）：回到前景時呼叫 {@code onForeground}，不支援或失敗則靜默略過。
     */
    public static void installAppForegroundHandler(Runnable onForeground) {
        foregroundCallback = onForeground;
        if (foregroundListenerInstalled) {
            return;
        }
        synchronized (TaskbarPeerUnread.class) {
            if (foregroundListenerInstalled) {
                return;
            }
            try {
                if (!Desktop.isDesktopSupported()) {
                    return;
                }
                Desktop desktop = Desktop.getDesktop();
                if (!desktop.isSupported(Desktop.Action.APP_EVENT_FOREGROUND)) {
                    return;
                }
                appForegroundTracking = true;
                desktop.addAppEventListener(new AppForegroundListener() {
                    @Override
                    public void appRaisedToForeground(AppForegroundEvent e) {
                        appInForeground = true;
                        Runnable callback = foregroundCallback;
                        if (callback != null) {
                            callback.run();
                        }
                    }

                    @Override
                    public void appMovedToBackground(AppForegroundEvent e) {
                        appInForeground = false;
                    }
                });
                foregroundListenerInstalled = true;
            } catch (Exception ignored) {
                appForegroundTracking = false;
            }
        }
    }

    /** 控制器關閉時呼叫，避免常駐的前景監聽握著舊的控制器。 */
    public static void clearAppForegroundHandler(Runnable onForeground) {
        if (foregroundCallback == onForeground) {
            foregroundCallback = null;
        }
    }

    static Runnable appForegroundCallbackForTest() {
        return foregroundCallback;
    }

    static void resetAppForegroundStateForTest() {
        foregroundCallback = null;
        appForegroundTracking = false;
        appInForeground = true;
        foregroundListenerInstalled = false;
    }

    static void setAppForegroundStateForTest(boolean tracking, boolean inForeground) {
        appForegroundTracking = tracking;
        appInForeground = inForeground;
    }

    /**
     * 收到同事訊息或傳檔邀請時，是否要標成未讀。
     */
    public static boolean shouldMarkPeerUnread(PeerChatWindow peerWindow, Window focusedWindow) {
        if (peerWindow == null) {
            return true;
        }
        boolean iconified = (peerWindow.getExtendedState() & Frame.ICONIFIED) != 0;
        return shouldMarkPeerUnread(peerWindow.isShowing(), iconified, peerWindow, focusedWindow);
    }

    /**
     * 可單測的未讀決策：只有視窗顯示中、未縮小，且就是目前鍵盤焦點視窗（App 在背景時焦點常為 null）才算正在看。
     */
    public static boolean shouldMarkPeerUnread(
            boolean showing, boolean iconified, Object peerWindow, Object focusedWindow) {
        return !isPeerChatCurrentlyViewed(showing, iconified, peerWindow, focusedWindow);
    }

    /**
     * 可單測：使用者是否正在看這個聊天視窗（含 App 是否在前景）。
     */
    public static boolean isPeerChatCurrentlyViewed(
            boolean showing, boolean iconified, Object peerWindow, Object focusedWindow, boolean appInForeground) {
        if (peerWindow == null) {
            return false;
        }
        if (!showing || iconified) {
            return false;
        }
        if (appForegroundTracking && !appInForeground) {
            return false;
        }
        return peerWindow == focusedWindow;
    }

    static boolean isPeerChatCurrentlyViewed(
            boolean showing, boolean iconified, Object peerWindow, Object focusedWindow) {
        boolean foregroundOk = appForegroundTracking ? appInForeground : true;
        return isPeerChatCurrentlyViewed(showing, iconified, peerWindow, focusedWindow, foregroundOk);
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