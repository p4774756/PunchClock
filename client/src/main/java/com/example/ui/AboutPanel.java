package com.example.ui;

import com.example.AppVersion;

import javax.imageio.ImageIO;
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
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;

/**
 * 「設定 → 關於」（#1494）：SysHelper 是辦公室工具箱、核心加可抽換外掛的簡單說明，
 * 作者資訊與網站／GitHub 連結（交給系統瀏覽器開）。照片跟網站首頁同一張：先顯示內建的那張，
 * 之後由 {@code AppAboutUi} 在背景向伺服器讀站長設定的照片，讀到就換上。
 *
 * <p>屬於核心，不依賴任何外掛；沒有網路也能完整顯示。文案維持辦公室低調：不提打卡或出勤。
 */
public final class AboutPanel extends JPanel {

    public static final String PRODUCT_NAME = "SysHelper";
    public static final String TAGLINE = "SysHelper，辦公室工具箱：需要什麼功能就裝什麼外掛，不用就移除";
    public static final String ARCHITECTURE =
            "主程式只帶連線、設定與更新；其他功能都是外掛，在「外掛」分頁自由安裝或移除，"
                    + "移除任何外掛都不影響主程式。";
    public static final String AUTHOR = "p4774756";
    /** 「關於我」介紹文字的內建預設，跟網站首頁的預設同一句；站長在主控台改了，連得上伺服器時會換成站長設定的。 */
    public static final String DEFAULT_ABOUT_TEXT = "東海資工系畢業，軟韌體工程師，擅長推拿拔罐。";
    public static final String EMAIL = "p4774756@gmail.com";
    public static final String WEBSITE_URL = "https://ping-pong-server-jbot.onrender.com";
    public static final String GITHUB_URL = "https://github.com/p4774756/PunchClock";
    public static final String BUNDLED_PHOTO = "/about/author.jpg";

    static final int PHOTO_W = 132;
    static final int PHOTO_H = 165;

    private final JLabel photoLabel = new JLabel("", SwingConstants.CENTER);
    private final Consumer<String> openLink;
    private BufferedImage photo;
    private boolean photoDithered;
    private final CompactShellPanels.WrappingLabel aboutText;

    public AboutPanel(Font mainFont, Font boldFont, Consumer<String> openLink) {
        super(new BorderLayout(0, 10));
        this.openLink = openLink == null ? url -> { } : openLink;
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);

        photoLabel.setPreferredSize(new Dimension(PHOTO_W, PHOTO_H));
        photoLabel.setMinimumSize(new Dimension(PHOTO_W, PHOTO_H));
        photoLabel.setMaximumSize(new Dimension(PHOTO_W, PHOTO_H));
        photoLabel.setBorder(new LineBorder(NightTheme.MUTED, 1));
        photoLabel.setToolTipText("跟網站首頁同一張照片");
        setPhoto(loadBundledPhoto());

        JLabel name = new JLabel(PRODUCT_NAME + "  v" + AppVersion.VERSION);
        name.setFont(UiFonts.chineseBold(16));
        name.setAlignmentX(LEFT_ALIGNMENT);

        CompactShellPanels.WrappingLabel tagline = new CompactShellPanels.WrappingLabel(TAGLINE).trackWidth();
        tagline.setFont(mainFont);
        tagline.setAlignmentX(LEFT_ALIGNMENT);

        JPanel intro = new JPanel();
        intro.setOpaque(false);
        intro.setLayout(new BoxLayout(intro, BoxLayout.Y_AXIS));
        intro.add(name);
        intro.add(Box.createVerticalStrut(6));
        intro.add(tagline);

        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        top.add(photoLabel, BorderLayout.WEST);
        top.add(intro, BorderLayout.CENTER);

        CompactShellPanels.WrappingLabel arch = new CompactShellPanels.WrappingLabel(ARCHITECTURE).trackWidth();
        arch.setFont(mainFont);
        arch.setForeground(NightTheme.MUTED);
        arch.setAlignmentX(LEFT_ALIGNMENT);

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
        info.add(arch);
        info.add(Box.createVerticalStrut(10));
        aboutText = new CompactShellPanels.WrappingLabel(DEFAULT_ABOUT_TEXT).trackWidth();
        aboutText.setFont(mainFont);
        aboutText.setAlignmentX(LEFT_ALIGNMENT);
        info.add(aboutText);
        info.add(Box.createVerticalStrut(10));
        info.add(author);
        info.add(Box.createVerticalStrut(2));
        info.add(email);
        info.add(Box.createVerticalStrut(8));
        info.add(links);

        add(top, BorderLayout.NORTH);
        add(info, BorderLayout.CENTER);
    }

    /** 內建的那張（跟網站預設照片同一張）；讀不到回傳 {@code null}，畫面就只有文字。 */
    public static BufferedImage loadBundledPhoto() {
        try (InputStream in = AboutPanel.class.getResourceAsStream(BUNDLED_PHOTO)) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException | RuntimeException e) {
            return null;
        }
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
