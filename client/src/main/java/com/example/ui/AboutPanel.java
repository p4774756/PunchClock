package com.example.ui;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.border.LineBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/**
 * 「設定 → 關於」：「關於開發者」左圖右文排版（照片在左，自介、作者、信箱與網站／GitHub 按鈕在右）。
 * 不再放 App 名稱、版本與工具箱說明（版本在「設定 → 版本」看）。照片跟網站首頁同一張：一開始不放照片，
 * 由 {@code AppAboutUi} 在背景向伺服器讀站長設定的照片，讀到才顯示照片框；讀不到（離線等）就只有文字靠左。
 *
 * <p>屬於核心，不依賴任何外掛；沒有網路也能完整顯示。文案維持辦公室低調：不提打卡或出勤。
 */
public final class AboutPanel extends JPanel {

    public static final String AUTHOR = "p4774756";
    /**
     * 還沒讀到網站「關於我」文字前（或離線時）顯示的詼諧預設，每次建立面板時隨機挑一句；
     * 讀到網站資料（{@code /api/home-about}）後就換成站長設定的文字。短句，排版不會撐開。
     */
    public static final java.util.List<String> HUMOROUS_FALLBACKS = java.util.List.of(
            "自我介紹還在雲端排隊，先讓這句冷笑話代班一下。",
            "作者本人去泡茶了，回來前先假裝這裡很有深度。",
            "關於我？等網站想好再說，目前請先欣賞這片留白。",
            "程式會寫，冷笑話也會寫，只是介紹還沒下載完。",
            "連線中……其實只是在等一句比較像樣的自我介紹。",
            "介紹正在路上散步，牠說快到了，大概吧。");

    /**
     * 「關於我」介紹文字的內建預設（詼諧清單的第一句，測試與相容用）。
     * 面板實際顯示的是 {@link #HUMOROUS_FALLBACKS} 隨機挑的一句。
     */
    public static final String DEFAULT_ABOUT_TEXT = HUMOROUS_FALLBACKS.get(0);

    /** 從詼諧預設清單隨機挑一句。 */
    public static String randomHumorousFallback() {
        return HUMOROUS_FALLBACKS.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(HUMOROUS_FALLBACKS.size()));
    }
    public static final String EMAIL = "p4774756@gmail.com";
    public static final String WEBSITE_URL = "https://ping-pong-server-jbot.onrender.com";
    public static final String GITHUB_URL = "https://github.com/p4774756/PunchClock";

    static final int PHOTO_W = 132;
    static final int PHOTO_H = 165;

    private final JLabel photoLabel = new JLabel("", SwingConstants.CENTER);
    private final Consumer<String> openLink;
    private BufferedImage photo;
    private boolean photoDithered;
    private final CompactShellPanels.WrappingLabel aboutText;

    public AboutPanel(Font mainFont, Font boldFont, Consumer<String> openLink) {
        super(new BorderLayout(14, 0));
        this.openLink = openLink == null ? url -> { } : openLink;
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);

        photoLabel.setPreferredSize(new Dimension(PHOTO_W, PHOTO_H));
        photoLabel.setMinimumSize(new Dimension(PHOTO_W, PHOTO_H));
        photoLabel.setMaximumSize(new Dimension(PHOTO_W, PHOTO_H));
        photoLabel.setBorder(new LineBorder(NightTheme.MUTED, 1));
        photoLabel.setToolTipText("跟網站首頁同一張照片");
        // 還沒讀到伺服器的照片前不放任何預設圖，照片框整個收起來，文字直接靠左
        photoLabel.setVisible(false);

        JLabel author = new JLabel("作者：" + AUTHOR);
        author.setFont(boldFont);
        author.setAlignmentX(LEFT_ALIGNMENT);
        JLabel email = new JLabel("信箱：" + EMAIL);
        email.setFont(mainFont);
        email.setAlignmentX(LEFT_ALIGNMENT);

        CandyButton websiteButton = new CandyButton("網站", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        websiteButton.setFont(UiFonts.chinesePlain(12));
        websiteButton.setToolTipText(WEBSITE_URL);
        websiteButton.addActionListener(e -> this.openLink.accept(WEBSITE_URL));
        CandyButton githubButton = new CandyButton("GitHub", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        githubButton.setFont(UiFonts.chinesePlain(12));
        githubButton.setToolTipText(GITHUB_URL);
        githubButton.addActionListener(e -> this.openLink.accept(GITHUB_URL));
        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        links.setOpaque(false);
        links.add(websiteButton);
        links.add(Box.createHorizontalStrut(8));
        links.add(githubButton);
        links.setAlignmentX(LEFT_ALIGNMENT);

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        aboutText = new CompactShellPanels.WrappingLabel(randomHumorousFallback()).trackWidth();
        aboutText.setFont(mainFont);
        aboutText.setAlignmentX(LEFT_ALIGNMENT);
        info.add(aboutText);
        info.add(Box.createVerticalStrut(10));
        info.add(author);
        info.add(Box.createVerticalStrut(2));
        info.add(email);
        info.add(Box.createVerticalStrut(10));
        info.add(links);

        // 照片在左（有照片才佔位），右邊文字貼著上緣，不再把自介丟到照片下方留一大片空白
        JPanel photoHolder = new JPanel(new BorderLayout());
        photoHolder.setOpaque(false);
        photoHolder.add(photoLabel, BorderLayout.NORTH);
        JPanel infoHolder = new JPanel(new BorderLayout());
        infoHolder.setOpaque(false);
        infoHolder.add(info, BorderLayout.NORTH);
        add(photoHolder, BorderLayout.WEST);
        add(infoHolder, BorderLayout.CENTER);
    }

    /** 換「關於我」介紹文字（需在 EDT）。純文字顯示，換行保留；空白就不換，維持原本那段。 */
    public void setAboutText(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        aboutText.setText(withLineBreaks(text.strip()));
    }

    public String aboutText() {
        return aboutText.getText();
    }

    /** WrappingLabel 會跳脫 HTML，但換行在 HTML 裡會被吃掉，所以先包成 html 再把換行換成 br。 */
    static String withLineBreaks(String plain) {
        String escaped = plain.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\r\n", "\n").replace("\r", "\n").replace("\n", "<br>");
        return "<html>" + escaped + "</html>";
    }

    /** 換照片（需在 EDT）。縮放時蓋滿框、略偏上取臉，跟網站首頁的取景一致；內建原圖在這裡套抖色。 */
    public void setPhoto(BufferedImage image) {
        setPhoto(image, false);
    }

    /**
     * 換照片（需在 EDT）。{@code preDithered} 為 true 表示伺服器已經套過同款 16 色抖色（#1647），
     * 只用最近鄰縮放取景、不再抖第二次，顆粒才不會被弄髒。
     */
    public void setPhoto(BufferedImage image, boolean preDithered) {
        if (image == null) {
            return;
        }
        photo = image;
        photoDithered = preDithered;
        photoLabel.setText(null);
        BufferedImage shown = preDithered
                ? cover(image, PHOTO_W - 2, PHOTO_H - 2, true)
                : LowFiDither.apply(cover(image, PHOTO_W - 2, PHOTO_H - 2));
        photoLabel.setIcon(new ImageIcon(shown));
        if (!photoLabel.isVisible()) {
            photoLabel.setVisible(true);
            revalidate();
            repaint();
        }
    }

    /** 照片框目前是否顯示（讀到伺服器照片後才顯示）。 */
    public boolean photoVisible() {
        return photoLabel.isVisible();
    }

    /** 目前這張是不是伺服器已抖色過的版本（測試用）。 */
    public boolean photoPreDithered() {
        return photoDithered;
    }

    public BufferedImage photo() {
        return photo;
    }

    public JLabel photoLabel() {
        return photoLabel;
    }

    static BufferedImage cover(BufferedImage src, int w, int h) {
        return cover(src, w, h, false);
    }

    /** {@code nearest} 為 true 時用最近鄰縮放（已抖色的圖不產生新的中間色）。 */
    static BufferedImage cover(BufferedImage src, int w, int h, boolean nearest) {
        double scale = Math.max(w / (double) src.getWidth(), h / (double) src.getHeight());
        int sw = Math.max(w, (int) Math.round(src.getWidth() * scale));
        int sh = Math.max(h, (int) Math.round(src.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, nearest
                    ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                    : RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, nearest
                    ? RenderingHints.VALUE_RENDER_SPEED
                    : RenderingHints.VALUE_RENDER_QUALITY);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            int x = (w - sw) / 2;
            int y = (int) Math.round((h - sh) * 0.18);
            g.drawImage(src, x, y, sw, sh, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
