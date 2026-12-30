package com.example.ui;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.ButtonModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * 按鈕與切換按鈕：依實際畫出來的像素檢查文字對比 ≥ 4.5:1，
 * 避免深黑主題下淺底配淺色字。主題在類別載入時決定，兩種主題各開一個子 JVM。
 */
public class ButtonContrastGuardTest {

    @Test
    public void buttonsAreReadableInBbsTheme() throws Exception {
        run("bbs");
    }

    @Test
    public void buttonsAreReadableInClassicTheme() throws Exception {
        run("classic");
    }

    @Test
    public void detectorRejectsLightTextOnWhiteAndAcceptsDarkText() {
        BufferedImage img = new BufferedImage(80, 30, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 80, 30);
        g.dispose();
        BufferedImage bad = copy(img);
        bad = withText(bad, new Color(0xF1, 0xF5, 0xF9));
        BufferedImage good = withText(copy(img), Color.BLACK);
        Rectangle all = new Rectangle(0, 0, 80, 30);
        assertTrue(measure(bad, img, all).ratio < 4.5);
        assertTrue(measure(good, img, all).ratio >= 4.5);
    }

    private static BufferedImage copy(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    private static BufferedImage withText(BufferedImage img, Color color) {
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(25, 10, 30, 10);
        g.dispose();
        return img;
    }

    static double contrast(Color a, Color b) {
        double la = lum(a);
        double lb = lum(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double lum(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static final class Measure {
        Color background;
        Color foreground;
        double ratio;

        @Override
        public String toString() {
            return String.format("bg=%s fg=%s contrast=%.2f:1", hex(background), hex(foreground), ratio);
        }

        private static String hex(Color c) {
            return c == null ? "none" : String.format("#%06X", c.getRGB() & 0xFFFFFF);
        }
    }

    /** 同一次繪製拿掉文字後再畫一次，兩者不同的像素就是文字；沒有文字差異視為看不見。 */
    static Measure measure(BufferedImage withText, BufferedImage withoutText, Rectangle r) {
        Map<Integer, Integer> counts = new HashMap<>();
        for (int y = r.y + 4; y < r.y + r.height - 4; y++) {
            for (int x = r.x + 4; x < r.x + r.width - 4; x++) {
                counts.merge(withoutText.getRGB(x, y), 1, Integer::sum);
            }
        }
        Measure m = new Measure();
        m.background = new Color(mostCommon(counts, new Color(0, 0, 0).getRGB()));
    
        Map<Integer, Integer> textCounts = new HashMap<>();
        Map<Integer, Double> textContrast = new HashMap<>();
        for (int y = Math.max(0, r.y); y < Math.min(withText.getHeight(), r.y + r.height); y++) {
            for (int x = Math.max(0, r.x); x < Math.min(withText.getWidth(), r.x + r.width); x++) {
                int a = withText.getRGB(x, y);
                int b = withoutText.getRGB(x, y);
                if (a != b) {
                    textCounts.merge(a, 1, Integer::sum);
                    double c = contrast(new Color(a), new Color(b));
                    textContrast.merge(a, c, Math::max);
                }
            }
        }
        m.ratio = 1.0;
        // 只認可重複出現的像素，取文字中對比最大的顏色（抗鋸齒邊緣會較低）。
        for (Map.Entry<Integer, Integer> e : textCounts.entrySet()) {
            if (e.getValue() < 2) {
                continue;
            }
            double c = textContrast.get(e.getKey());
            if (c > m.ratio) {
                m.ratio = c;
                m.foreground = new Color(e.getKey());
            }
        }
        return m;
    }

    private static int mostCommon(Map<Integer, Integer> counts, int fallback) {
        int best = fallback;
        int max = 0;
        for (Map.Entry<Integer, Integer> e : counts.entrySet()) {
            if (e.getValue() > max) {
                max = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }

    private static void run(String theme) throws Exception {
        String java = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        List<String> cmd = new ArrayList<>();
        cmd.add(java);
        cmd.add("-Djava.awt.headless=" + System.getProperty("java.awt.headless", "true"));
        cmd.add("-Dsyshelper.theme=" + theme);
        String out = System.getenv("BUTTON_CONTRAST_OUT");
        if (out != null && !out.isEmpty()) {
            cmd.add("-Dbutton.contrast.out=" + out);
        }
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(Probe.class.getName());
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder log = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                log.append(line).append('\n');
            }
        }
        int code = p.waitFor();
        assertEquals("theme=" + theme + " probe failed:\n" + log, 0, code);
        assertTrue(log.toString(), log.toString().contains("OK " + theme));
    }

    public static final class Probe {
        private static final List<String> failures = new ArrayList<>();
        private static final StringBuilder report = new StringBuilder();
        private static String theme;

        public static void main(String[] args) throws Exception {
            theme = UiTheme.current().id();
            NightTheme.installLook();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    tokenPanel();
                    otherButtons();
                } catch (Throwable t) {
                    t.printStackTrace();
                    failures.add(t.toString());
                }
            });
            String out = System.getProperty("button.contrast.out");
            if (out != null) {
                Path dir = Paths.get(out);
                Files.createDirectories(dir);
                Files.write(dir.resolve(theme + "-contrast.txt"), report.toString().getBytes(StandardCharsets.UTF_8));
            }
            System.out.print(report);
            if (!failures.isEmpty()) {
                System.out.println(String.join("\n", failures));
                System.exit(1);
            }
            System.out.println("OK " + theme);
            System.exit(0);
        }

        private static JPanel lanPanel(PanelFactory.ServerConfigRefs refs) {
            PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            JPanel host = new JPanel(new BorderLayout());
            host.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            host.add(refs.lanHubPanel, BorderLayout.NORTH);
            return host;
        }

        private static void tokenPanel() throws Exception {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JPanel host = lanPanel(refs);
            JToggleButton show = refs.lanHubShowTokenButton;
            JPasswordField token = (JPasswordField) refs.lanHubTokenField;

            // 建立後、尚未套用整頁主題，也必須是主題按鈕。
            check(host, 880, 620, show, "token-initial", null);

            NightTheme.apply(host);
            NightTheme.apply(host);

            String[] states = {"disabled", "enabled", "selected", "pressed", "disabled-selected"};
            for (String state : states) {
                boolean selected = state.equals("selected") || state.equals("disabled-selected");
                show.setEnabled(true);
                if (show.isSelected() != selected) {
                    show.doClick(0);
                }
                assertEquals(selected ? "遮住" : "顯示", show.getText());
                assertEquals(selected, token.getEchoChar() == 0);
                boolean enabled = !state.startsWith("disabled");
                show.setEnabled(enabled);
                refs.lanHubCopyButton.setEnabled(enabled);
                refs.lanHubRegenerateButton.setEnabled(enabled);
                refs.lanHubUrlField.setText(enabled ? "http://192.168.1.10:17380" : "");
                token.setText(enabled ? "test-token-123" : "");
                ButtonModel model = show.getModel();
                if (state.equals("pressed")) {
                    model.setArmed(true);
                    model.setPressed(true);
                }
                check(host, 880, 620, show, "token-" + state, state);
                assertTrue("Token 切換按鈕應使用主題樣式",
                        Boolean.TRUE.equals(show.getClientProperty(CandyButton.MARK)));
                Measure other = lastMeasure(host, 880, 620, refs.lanHubCopyButton);
                report.append(theme).append(" token-").append(state).append(" 複製網址與 Token ")
                        .append(other).append('\n');
                if (currentMeasure != null && other.background != null
                        && !currentMeasure.background.equals(other.background)
                        && (state.equals("disabled") || state.equals("enabled") || state.equals("disabled-selected"))) {
                    failures.add(theme + " " + state + " Token 按鈕底色與同頁其他按鈕不同："
                            + currentMeasure + " vs " + other);
                }
                if (state.equals("pressed")) {
                    model.setArmed(false);
                    model.setPressed(false);
                }
            }

            // 窄視窗也要看得到文字。
            show.setEnabled(true);
            show.setSelected(false);
            show.setText("顯示");
            token.setEchoChar('•');
            check(host, 380, 760, show, "token-narrow", "narrow");
        }

        private static Measure currentMeasure;

        private static void otherButtons() throws Exception {
            JPanel host = new JPanel(new java.awt.GridLayout(0, 1, 4, 4));
            host.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
            JToggleButton generic = new JToggleButton("切換");
            JButton plain = new JButton("一般按鈕");
            CandyButton candy = new CandyButton("次要按鈕", CandyButton.Variant.SECONDARY);
            CandySwitch sw = new CandySwitch();
            JCheckBox checkBox = new CandyCheckBox("勾選", false);
            JRadioButton radio = new JRadioButton("單選");
            Object switchUi = sw.getUI();
            host.add(generic);
            host.add(plain);
            host.add(candy);
            host.add(sw);
            host.add(checkBox);
            host.add(radio);

            JFileChooser chooser = new JFileChooser();
            JToggleButton chooserToggle = new JToggleButton("檢視");
            Object chooserUi = chooserToggle.getUI();
            chooser.add(chooserToggle);
            // 選檔面板本身刻意維持淺色；套用主主題時不可改掉裡面的檢視切換鈕。
            host.add(chooser);

            NightTheme.apply(host);
            NightTheme.apply(host);
            assertSame(switchUi, sw.getUI());
            assertFalse(checkBox.isOpaque());
            assertSame(chooserUi, chooserToggle.getUI());
            host.remove(chooser);
            host.remove(sw);
            host.remove(checkBox);
            host.remove(radio);

            for (AbstractButton b : new AbstractButton[] {generic, plain, candy}) {
                b.setFont(UiFonts.chinesePlain(13));
                b.setEnabled(true);
            }
            check(host, 320, 150, generic, "generic-enabled", "generic-enabled");
            generic.setSelected(true);
            generic.setText("已選取");
            check(host, 320, 150, generic, "generic-selected", "generic-selected");
            generic.setEnabled(false);
            check(host, 320, 150, generic, "generic-disabled", "generic-disabled");

            for (boolean enabled : new boolean[] {true, false}) {
                plain.setEnabled(enabled);
                candy.setEnabled(enabled);
                check(host, 320, 150, plain, "plain-" + (enabled ? "enabled" : "disabled"),
                        "plain-" + (enabled ? "enabled" : "disabled"));
                check(host, 320, 150, candy, "candy-" + (enabled ? "enabled" : "disabled"),
                        "candy-" + (enabled ? "enabled" : "disabled"));
            }

            JPanel copyable = UiFonts.buildCopyablePanel("訊息內容");
            AbstractButton copyButton = findButton(copyable, "複製文字");
            assertTrue(copyButton != null);
            JPanel wrapper = new JPanel(new BorderLayout());
            wrapper.setBackground(NightTheme.PANEL);
            wrapper.add(copyable, BorderLayout.CENTER);
            check(wrapper, 460, 220, copyButton, "copyable-enabled", "copyable-enabled");
            copyButton.setEnabled(false);
            check(wrapper, 460, 220, copyButton, "copyable-disabled", "copyable-disabled");
        }

        private static AbstractButton findButton(Component c, String text) {
            if (c instanceof AbstractButton && text.equals(((AbstractButton) c).getText())) {
                return (AbstractButton) c;
            }
            if (c instanceof Container) {
                for (Component child : ((Container) c).getComponents()) {
                    AbstractButton found = findButton(child, text);
                    if (found != null) {
                        return found;
                    }
                }
            }
            return null;
        }

        private static void layout(Component c) {
            if (c instanceof Container) {
                Container container = (Container) c;
                container.doLayout();
                for (Component child : container.getComponents()) {
                    layout(child);
                }
            }
        }

        private static BufferedImage render(JPanel host, int w, int h) {
            BufferedImage img = WindowChrome.renderOffscreen(host, w, h, NightTheme.PANEL);
            for (int i = 0; i < 3; i++) {
                layout(host);
            }
            Graphics2D g = img.createGraphics();
            try {
                g.setColor(NightTheme.PANEL);
                g.fillRect(0, 0, w, h);
                host.paint(g);
            } finally {
                g.dispose();
            }
            return img;
        }

        private static Measure lastMeasure(JPanel host, int w, int h, AbstractButton button) {
            return inspect(host, w, h, button).measure;
        }

        static final class Shot {
            BufferedImage image;
            Measure measure;
        }

        private static Shot inspect(JPanel host, int w, int h, AbstractButton button) {
            Shot shot = new Shot();
            shot.image = render(host, w, h);
            Rectangle r = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), host);
            assertTrue("按鈕沒有尺寸：" + button.getText() + " " + r, r.width > 8 && r.height > 8);
            assertTrue("按鈕超出畫面：" + button.getText() + " " + r, new Rectangle(0, 0, w, h).contains(r));
            String text = button.getText();
            BufferedImage blank = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            button.setText("");
            try {
                Graphics2D g = blank.createGraphics();
                g.setColor(NightTheme.PANEL);
                g.fillRect(0, 0, w, h);
                host.paint(g);
                g.dispose();
            } finally {
                button.setText(text);
            }
            shot.measure = measure(shot.image, blank, r);
            return shot;
        }

        private static void check(JPanel host, int w, int h, AbstractButton button, String name, String save)
                throws Exception {
            Shot shot = inspect(host, w, h, button);
            Measure m = shot.measure;
            currentMeasure = m;
            String line = theme + " " + name + " 「" + button.getText() + "」 ui="
                    + button.getUI().getClass().getName() + " " + m;
            report.append(line).append('\n');
            if (m.ratio < 4.5) {
                failures.add("對比不足：" + line);
            }
            String out = System.getProperty("button.contrast.out");
            if (out != null && save != null) {
                Path dir = Paths.get(out);
                Files.createDirectories(dir);
                ImageIO.write(shot.image, "png", dir.resolve(theme + "-" + name + ".png").toFile());
            }
        }
    }
}
