package com.example.plugin.peers;

import com.example.ui.CandyDraw;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;


import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Locale;
import java.util.Map;

/**
 * 傳檔視窗左側的一位好友。沒有大頭照時畫名稱首字，離線時灰色且不能選。
 */
public final class FriendListItem extends JComponent {

    /** #1368 灰色系統風：矮一點的列、小頭貼，選取用淡藍、滑過只微微變亮（不再大紫色）。 */
    public static final int ROW_HEIGHT = 44;
    private static final int AVATAR = 28;
    private static final int CHECK = 16;
    private static final Color ONLINE_DOT = new Color(0x3D, 0xDC, 0x84);
    // #1809 之後預設 BBS 深黑、文字是亮色；列底色若仍是經典的淺灰，亮字會看不見，所以 BBS 改用深色列。
    static final Color SELECTED_FILL = PeerThemeColors.pick(PeerThemeColors.BBS_BLUE, new Color(0xD6, 0xE2, 0xF3));
    static final Color IDLE = PeerThemeColors.pick(PeerThemeColors.BBS_FIELD, new Color(0xE4, 0xE4, 0xE4));
    static final Color OFFLINE_FILL = PeerThemeColors.pick(new Color(0x12, 0x18, 0x22), new Color(0xCC, 0xCC, 0xCC));
    private static final Color SELECTED_EDGE = PeerThemeColors.pick(PeerThemeColors.BBS_CYAN, new Color(0x31, 0x6A, 0xC5));
    private static final Color IDLE_HOT = PeerThemeColors.pick(new Color(0x1A, 0x22, 0x30), new Color(0xF2, 0xF2, 0xF2));
    private static final Color ROW_EDGE = PeerThemeColors.pick(PeerThemeColors.BBS_EDGE, new Color(0xA8, 0xA8, 0xA8));
    static final Color STATUS_ONLINE = PeerThemeColors.pick(PeerThemeColors.BBS_GREEN, new Color(0x1E, 0x6E, 0x3A));
    private static final Color OFFLINE_INITIAL = PeerThemeColors.pick(PeerThemeColors.BBS_TEXT, new Color(0x2A, 0x20, 0x48));

    private static final Color[] FACES = {
            new Color(0xFF, 0x78, 0xB5),
            new Color(0xB7, 0x9A, 0xEF),
            new Color(0x7A, 0xA2, 0xF7),
            new Color(0xE0, 0xA3, 0x6A),
            new Color(0x6F, 0xCF, 0x97)
    };

    private final String clientId;
    private final boolean online;
    private final String statusLine;
    private final Icon avatar;
    private final Color face;
    private boolean selected;
    private Runnable onActivate;

    public FriendListItem(String clientId, boolean online, String appVersion, String avatarEncoded) {
        this.clientId = clientId == null ? "" : clientId;
        this.online = online;
        this.statusLine = statusLine(online, appVersion);
        this.avatar = avatarIcon(avatarEncoded, AVATAR);
        this.face = faceColor(this.clientId);
        setOpaque(false);
        setToolTipText(this.clientId + (online ? "（在線）" : "（離線，無法傳送）"));
        setCursor(Cursor.getPredefinedCursor(online
                ? Cursor.HAND_CURSOR
                : Cursor.DEFAULT_CURSOR));
        if (online) {
            CandyTheme.watch(this);
        }
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!FriendListItem.this.online || onActivate == null) {
                    return;
                }
                onActivate.run();
            }
        });
    }

    public static String statusLine(boolean online, String appVersion) {
        String status = online ? "在線" : "離線";
        if (appVersion == null || appVersion.isBlank()) {
            return status;
        }
        return status + " · " + appVersion.trim();
    }

    public static String initial(String clientId) {
        String text = clientId == null ? "" : clientId.trim();
        if (text.isEmpty()) {
            return "?";
        }
        int point = text.codePointAt(0);
        String letter = new String(Character.toChars(point));
        if (letter.length() == 1 && Character.isLetter(letter.charAt(0))) {
            return letter.toUpperCase(Locale.ROOT);
        }
        return letter;
    }

    public static Color faceColor(String clientId) {
        String key = clientId == null ? "" : clientId;
        int index = Math.floorMod(key.hashCode(), FACES.length);
        return FACES[index];
    }

    /** 圓形大頭照。沒有圖片時用名稱首字。 */
    public static JComponent badge(String clientId, boolean online, String avatarEncoded, int size) {
        return new Badge(clientId, online, avatarIcon(avatarEncoded, size), size);
    }

    /**
     * 聊天視窗與好友欄共用：有自訂頭貼就畫圓形照片，否則畫首字圓圈（不要回退 App 女孩圖）。
     */
    public static Icon previewOrInitial(String encoded, String clientId, int size) {
        int s = Math.max(16, size);
        Icon photo = avatarIcon(encoded, s);
        if (photo != null) {
            return photo;
        }
        return initialIcon(clientId, s);
    }

    public static Icon initialIcon(String clientId, int size) {
        int s = Math.max(16, size);
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(
                s, s, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = CandyDraw.quality((Graphics2D) image.getGraphics());
        try {
            // 不要走 paintBadge 的離線灰色；聊天／清單預設圓圈保持彩色首字。
            g2.setColor(faceColor(clientId));
            g2.fillOval(0, 0, s, s);
            g2.setColor(CandyTheme.PINK_INK);
            java.awt.Font font = UiFonts.chineseBold(Math.max(10, s * 11 / 18));
            g2.setFont(font);
            String letter = initial(clientId);
            FontMetrics metrics = g2.getFontMetrics();
            int x = (s - metrics.stringWidth(letter)) / 2;
            int y = (s - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(letter, x, y);
        } finally {
            g2.dispose();
        }
        return new javax.swing.ImageIcon(image);
    }

    public String clientId() {
        return clientId;
    }

    public boolean isOnline() {
        return online;
    }

    public void setSelected(boolean selected) {
        if (this.selected == selected) {
            return;
        }
        this.selected = selected;
        repaint();
    }

    public boolean isItemSelected() {
        return selected;
    }

    public void setOnActivate(Runnable onActivate) {
        this.onActivate = onActivate;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(220, ROW_HEIGHT);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(140, ROW_HEIGHT);
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, ROW_HEIGHT);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = CandyDraw.quality((Graphics2D) g);
        int w = Math.max(1, getWidth() - 1);
        int h = Math.max(1, getHeight() - 1);
        float hover = online ? CandyTheme.hover(this) : 0f;
        if (selected && online) {
            g2.setColor(SELECTED_FILL);
        } else if (!online) {
            g2.setColor(OFFLINE_FILL);
        } else {
            g2.setColor(CandyTheme.mix(IDLE, IDLE_HOT, hover));
        }
        g2.fillRect(0, 0, w, h);
        g2.setColor(selected && online ? SELECTED_EDGE : ROW_EDGE);
        g2.drawRect(0, 0, w, h);

        int ay = (getHeight() - AVATAR) / 2;
        paintBadge(g2, 8, ay, AVATAR, clientId, online, avatar, face);

        int textX = 8 + AVATAR + 8;
        int textW = Math.max(0, getWidth() - textX - 12 - (selected && online ? CHECK + 6 : 0));
        if (selected && online) {
            int cx = getWidth() - 12 - CHECK;
            int cy = (getHeight() - CHECK) / 2;
            g2.setColor(SELECTED_EDGE);
            g2.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g2.drawLine(cx + 3, cy + CHECK / 2, cx + CHECK / 2 - 1, cy + CHECK - 4);
            g2.drawLine(cx + CHECK / 2 - 1, cy + CHECK - 4, cx + CHECK - 2, cy + 3);
            g2.setStroke(new java.awt.BasicStroke(1f));
        }
        g2.setFont(UiFonts.chineseBold(13));
        FontMetrics nameMetrics = g2.getFontMetrics();
        g2.setFont(UiFonts.chinesePlain(11));
        FontMetrics statusMetrics = g2.getFontMetrics();
        int block = nameMetrics.getHeight() + 2 + statusMetrics.getHeight();
        int top = Math.max(2, (getHeight() - block) / 2);
        g2.setFont(UiFonts.chineseBold(13));
        g2.setColor(!online ? CandyTheme.MUTED : CandyTheme.INK);
        g2.drawString(CandyTheme.fit(clientId, nameMetrics, textW), textX, top + nameMetrics.getAscent());

        g2.setFont(UiFonts.chinesePlain(11));
        g2.setColor(online ? STATUS_ONLINE : CandyTheme.MUTED);
        g2.drawString(CandyTheme.fit(statusLine, statusMetrics, textW), textX,
                top + nameMetrics.getHeight() + 2 + statusMetrics.getAscent());
        g2.dispose();
    }

    static void paintBadge(Graphics2D g, int x, int y, int size, String clientId, boolean online,
                           Icon avatar, Color face) {
        if (avatar != null) {
            avatar.paintIcon(null, g, x, y);
        } else {
            g.setColor(online ? face : CandyTheme.DISABLED);
            g.fillOval(x, y, size, size);
            g.setColor(online ? CandyTheme.PINK_INK : OFFLINE_INITIAL);
            g.setFont(UiFonts.chineseBold(Math.max(12, size / 2 - 2)));
            String letter = initial(clientId);
            FontMetrics metrics = g.getFontMetrics();
            int lx = x + (size - metrics.stringWidth(letter)) / 2;
            int ly = y + (size - metrics.getHeight()) / 2 + metrics.getAscent();
            g.drawString(letter, lx, ly);
        }
        g.setColor(new Color(255, 255, 255, online ? 90 : 40));
        g.drawOval(x, y, size - 1, size - 1);
        if (online) {
            int dot = Math.max(8, size / 5);
            int dx = x + size - dot;
            int dy = y + size - dot;
            g.setColor(new Color(0x24, 0x18, 0x3F));
            g.fillOval(dx - 2, dy - 2, dot + 4, dot + 4);
            g.setColor(ONLINE_DOT);
            g.fillOval(dx, dy, dot, dot);
        }
    }

    /**
     * 已解碼的大頭照與圓形圖示快取。好友搜尋每打一個字就重建全部列，
     * 不快取的話同一張大頭照每一列會解碼兩次、每次重建又再解一次。
     */
    private static final Map<String, java.awt.image.BufferedImage> DECODED_AVATARS = lruCache(64);
    private static final Map<String, Boolean> BROKEN_AVATARS = lruCache(64);
    private static final Map<String, Icon> AVATAR_ICONS = lruCache(256);

    private static <V> Map<String, V> lruCache(int max) {
        return java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, V>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > max;
            }
        });
    }

    private static java.awt.image.BufferedImage decodedAvatar(String encoded) {
        java.awt.image.BufferedImage cached = DECODED_AVATARS.get(encoded);
        if (cached != null) {
            return cached;
        }
        if (BROKEN_AVATARS.containsKey(encoded)) {
            return null;
        }
        java.awt.image.BufferedImage image = PeerAvatar.decode(encoded);
        if (image == null) {
            BROKEN_AVATARS.put(encoded, Boolean.TRUE);
        } else {
            DECODED_AVATARS.put(encoded, image);
        }
        return image;
    }

    private static Icon avatarIcon(String encoded, int size) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }
        String key = size + "\u0000" + encoded;
        Icon cached = AVATAR_ICONS.get(key);
        if (cached != null) {
            return cached;
        }
        java.awt.image.BufferedImage image = decodedAvatar(encoded);
        if (image == null) {
            return null;
        }
        Icon icon = PeerAvatar.circleIcon(image, size);
        AVATAR_ICONS.put(key, icon);
        return icon;
    }

    /** 圓形大頭照，給右側「發送給」卡片用。 */
    public static final class Badge extends JComponent {
        private final String clientId;
        private final boolean online;
        private final Icon avatar;
        private final Color face;
        private final int size;

        private Badge(String clientId, boolean online, Icon avatar, int size) {
            this.clientId = clientId == null ? "" : clientId;
            this.online = online;
            this.avatar = avatar;
            this.face = faceColor(this.clientId);
            this.size = Math.max(16, size);
            setOpaque(false);
            Dimension box = new Dimension(this.size, this.size);
            setPreferredSize(box);
            setMinimumSize(box);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = CandyDraw.quality((Graphics2D) g);
            int x = Math.max(0, (getWidth() - size) / 2);
            int y = Math.max(0, (getHeight() - size) / 2);
            paintBadge(g2, x, y, size, clientId, online, avatar, face);
            g2.dispose();
        }
    }

    /** 寬度不夠時省略文字，避免把旁邊的按鈕擠出視窗。 */
    public static final class FitLabel extends JLabel {
        private String full = "";

        public FitLabel(java.awt.Font font, Color color) {
            setFont(font);
            setForeground(color);
            setOpaque(false);
        }

        public void setFullText(String text) {
            full = text == null ? "" : text;
            setText(full);
            setToolTipText(full.isEmpty() ? null : full);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = CandyDraw.quality((Graphics2D) g);
            g2.setFont(getFont());
            g2.setColor(getForeground());
            FontMetrics metrics = g2.getFontMetrics();
            String shown = CandyTheme.fit(full, metrics, Math.max(0, getWidth()));
            int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(shown, 0, y);
            g2.dispose();
        }
    }
}
