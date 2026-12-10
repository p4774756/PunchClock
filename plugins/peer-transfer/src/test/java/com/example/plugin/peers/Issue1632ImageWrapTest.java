package com.example.plugin.peers;

import com.example.ChatProtocol;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1632：一則訊息多張圖時，聊天視窗拉窄要自動換行並撐開高度，右邊的圖不能被切掉消失；
 * 每張圖和自己的「✎ 標註」是一組，一起換行。帶 {@code -Dissue1632.shots=資料夾} 時另存寬／窄截圖。
 */
public class Issue1632ImageWrapTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static String picture(Color a, Color b, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setPaint(new GradientPaint(0, 0, a, w, h, b));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.WHITE);
        g.fillOval(w / 3, h / 3, w / 3, h / 3);
        g.dispose();
        return PeerImage.encode(img);
    }

    private static void layoutAll(Component c) {
        c.doLayout();
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                layoutAll(k);
            }
        }
        c.validate();
    }

    private static void collectUnits(Component c, List<JComponent> out) {
        if (c instanceof JComponent && Boolean.TRUE.equals(((JComponent) c).getClientProperty(PeerChatTranscript.IMAGE_UNIT))) {
            out.add((JComponent) c);
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                collectUnits(k, out);
            }
        }
    }

    private static Rectangle in(Component c, Component root) {
        return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), root);
    }

    private static JLabel firstLabelWithText(Component c, String text) {
        if (c instanceof JLabel && text.equals(((JLabel) c).getText())) {
            return (JLabel) c;
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                JLabel l = firstLabelWithText(k, text);
                if (l != null) {
                    return l;
                }
            }
        }
        return null;
    }

    /** 模擬視窗：transcript 放在捲動面板裡，改變捲動面板大小後重新排版。 */
    private static void resize(JScrollPane sp, int w, int h) {
        sp.setSize(w, h);
        for (int i = 0; i < 3; i++) {
            layoutAll(sp);
        }
    }

    @Test
    public void multipleImagesWrapAndStayVisibleWhenNarrow() throws Exception {
        String two = ChatProtocol.joinPeerImages(Arrays.asList(
                picture(new Color(255, 140, 120), new Color(120, 80, 200), 400, 300),
                picture(new Color(80, 200, 160), new Color(30, 90, 160), 400, 300)));
        String shots = System.getProperty("issue1632.shots");
        SwingUtilities.invokeAndWait(() -> {
            try {
                PeerChatStore store = new PeerChatStore();
                PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
                t.setImageAnnotator(img -> { });
                t.append(store.addMessage("alice", false, "兩張截圖給你看", two, 1_000L));
                t.append(store.addMessage("alice", false, "第二則訊息，要在圖片下面", "", 2_000L));
                JScrollPane sp = new JScrollPane(t);
                sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

                // 寬：兩組並排在同一列
                resize(sp, 640, 520);
                List<JComponent> units = new ArrayList<>();
                collectUnits(t, units);
                assertEquals(2, units.size());
                for (JComponent u : units) {
                    assertTrue("每組都有縮圖和「✎ 標註」", firstLabelWithText(u, "✎ 標註") != null);
                }
                Rectangle a = in(units.get(0), t);
                Rectangle b = in(units.get(1), t);
                assertEquals("寬視窗兩組同一列", a.y, b.y);
                assertTrue(b.x > a.x + a.width - 1);
                save(sp, shots, "issue-1632-wide.png");

                // 窄：第二組換到下一列，高度撐開，完整可見，下一則訊息排在圖片下方
                resize(sp, 330, 620);
                units.clear();
                collectUnits(t, units);
                a = in(units.get(0), t);
                b = in(units.get(1), t);
                assertTrue("窄視窗第二組換到下一列：" + a + " / " + b, b.y >= a.y + a.height);
                Container imageRow = units.get(1).getParent();
                Rectangle rowRect = in(imageRow, t);
                assertTrue("圖片列高度要撐開到包住第二組：" + rowRect + " / " + b,
                        rowRect.y + rowRect.height >= b.y + b.height);
                int contentRight = t.getWidth() - t.getInsets().right;
                for (JComponent u : units) {
                    Rectangle r = in(u, t);
                    assertTrue("不能超出右邊：" + r + " > " + contentRight, r.x + r.width <= contentRight);
                    JLabel link = firstLabelWithText(u, "✎ 標註");
                    Rectangle lr = in(link, t);
                    assertTrue("標註跟著自己的圖：" + lr + " / " + r, r.contains(lr));
                }
                JLabel next = null;
                for (Component c : t.getComponents()) {
                    JLabel l = firstLabelWithText(c, "第二則訊息，要在圖片下面");
                    if (l != null) {
                        next = l;
                    }
                }
                if (next == null) {
                    // 訊息本文是 JTextArea：用整列位置判斷
                    Component lastRow = t.getComponent(t.getComponentCount() - 1);
                    Rectangle nr = in(lastRow, t);
                    assertTrue("下一則訊息在圖片下方：" + nr + " / " + b, nr.y >= b.y + b.height);
                }
                assertTrue("transcript 高度包含兩列圖片", t.getPreferredSize().height >= b.y + b.height);
                save(sp, shots, "issue-1632-narrow.png");
                int narrowHeight = t.getPreferredSize().height;

                // 再拉寬：回到同一列，高度縮回
                resize(sp, 640, 520);
                units.clear();
                collectUnits(t, units);
                assertEquals(in(units.get(0), t).y, in(units.get(1), t).y);
                assertTrue("拉寬後高度要縮回，不留空白：" + t.getPreferredSize().height + " < " + narrowHeight,
                        t.getPreferredSize().height < narrowHeight - 100);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void wrapLayoutHeightFollowsWidth() {
        JPanel row = new JPanel();
        ImageWrapLayout layout = new ImageWrapLayout(6, 4);
        row.setLayout(layout);
        for (int i = 0; i < 3; i++) {
            JPanel p = new JPanel();
            p.setPreferredSize(new java.awt.Dimension(100, 50));
            row.add(p);
        }
        layout.setWrapWidth(1000);
        int one = row.getPreferredSize().height;
        layout.setWrapWidth(240);
        int two = row.getPreferredSize().height;
        layout.setWrapWidth(120);
        int three = row.getPreferredSize().height;
        assertEquals(50 + 8, one);
        assertEquals(50 * 2 + 4 + 8, two);
        assertEquals(50 * 3 + 8 + 8, three);
    }

    private static void save(JScrollPane sp, String dir, String name) throws Exception {
        if (dir == null || dir.isEmpty()) {
            return;
        }
        BufferedImage img = new BufferedImage(sp.getWidth(), sp.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        sp.printAll(g);
        g.dispose();
        Path out = Paths.get(dir);
        Files.createDirectories(out);
        ImageIO.write(img, "png", out.resolve(name).toFile());
    }
}
