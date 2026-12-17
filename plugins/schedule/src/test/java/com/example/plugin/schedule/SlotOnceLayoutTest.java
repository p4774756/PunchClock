package com.example.plugin.schedule;

import com.example.plugin.host.HeartbeatPort;
import com.example.service.CheckInHistoryService;
import com.example.service.ConfigPersistenceService;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.SchedulerService;
import com.example.service.TaskPersistenceService;
import com.example.ui.ClassicBevel;
import com.example.ui.CompactShellPanels;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;
import com.example.ui.WindowChrome;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertTrue;

/** #1717 槽位卡的「模式／日期」列：標準與窄寬度都不能被切掉或疊在一起；順便輸出截圖。 */
public class SlotOnceLayoutTest {

    private static final int[][] SIZES = {{960, 800}, {520, 800}, {380, 820}};

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    static final class Built {
        JPanel tab;
        PanelFactory.SlotPanelRefs refs;
        SlotController controller;
        SchedulerService scheduler;
    }

    Built build(boolean once) throws Exception {
        Built b = new Built();
        Path dir = tmp.newFolder().toPath();
        b.refs = new PanelFactory.SlotPanelRefs();
        PanelFactory.CheckInHistoryRefs historyRefs = new PanelFactory.CheckInHistoryRefs();
        JPanel slotPanel = PanelFactory.createSlotPanel(b.refs,
                UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
        JPanel historyPanel = PanelFactory.createCheckInHistoryPanel(
                historyRefs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
        JPanel body = new JPanel(new BorderLayout(0, 0));
        body.setOpaque(false);
        body.add(slotPanel, BorderLayout.NORTH);
        body.add(historyPanel, BorderLayout.CENTER);
        b.tab = new JPanel(new BorderLayout(0, 6));
        b.tab.setOpaque(false);
        b.tab.setBorder(new EmptyBorder(8, 8, 8, 8));
        b.tab.add(body, BorderLayout.CENTER);
        b.scheduler = new SchedulerService();
        Clock clock = Clock.fixed(LocalDateTime.of(2090, 1, 1, 9, 0).atZone(ZoneId.of("UTC")).toInstant(), ZoneId.of("UTC"));
        b.controller = new SlotController(null, b.refs, historyRefs, b.scheduler, HeartbeatPort.NONE,
                new TaskPersistenceService(dir.resolve("tasks.json")),
                new CheckInHistoryService(dir.resolve("history.json")),
                new ConfigPersistenceService(dir.resolve("config.json")),
                line -> { }, () -> { }, dir.resolve(SlotOnce.FILE_NAME), clock);
        b.controller.bindUi();
        CloudConfig config = new CloudConfig();
        config.targetUrl = "https://www.msn.com/zh-tw";
        config.buttonId = "finance";
        config.workIn.hour = 9;
        config.workIn.minute = 30;
        config.workIn.enabled = false;
        b.controller.loadConfigToUi(config);
        if (once) {
            b.controller.oncePanelForTests().hourCombo.setSelectedIndex(9);
            b.controller.oncePanelForTests().minuteCombo.setSelectedIndex(30);
            b.controller.dateFieldForTests().setText("2090-01-03");
        }
        return b;
    }

    private static BufferedImage render(Built b, int w, int h) {
        BufferedImage img = WindowChrome.renderOffscreen(b.tab, w, h, ClassicBevel.FACE);
        return img;
    }

    @Test
    public void onceRowIsNeverClippedOrOverlappingAtAnyWidth() throws Exception {
        List<Throwable> failures = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (boolean once : new boolean[] {false, true}) {
                    for (int[] size : SIZES) {
                        Built b = build(once);
                        BufferedImage img = render(b, size[0], size[1]);
                        render(b, size[0], size[1]); // 第二輪：排版穩定後再量
                        String where = (once ? "單次日期 " : "預設 ") + size[0] + "x" + size[1];
                        assertCardLaidOutCleanly(b, where);
                        Path out = Paths.get("target", "shots-1717");
                        Files.createDirectories(out);
                        ImageIO.write(img, "png", out.resolve((once ? "once-" : "daily-") + size[0] + ".png").toFile());
                        b.scheduler.shutdown();
                    }
                }
            } catch (Throwable t) {
                failures.add(t);
            }
        });
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.get(0));
        }
    }

    @Test
    public void onceHintWrapsInsteadOfClippingAtNarrowWidth() throws Exception {
        List<Throwable> failures = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                Built b = build(true);
                b.controller.dateFieldForTests().setText("2089-12-31"); // 已過：會顯示提示
                for (int[] size : SIZES) {
                    BufferedImage img = render(b, size[0], size[1]);
                    render(b, size[0], size[1]);
                    assertTrue("提示要顯示", b.controller.onceHintForTests().isVisible());
                    assertCardLaidOutCleanly(b, "提示 " + size[0]);
                    Path out = Paths.get("target", "shots-1717");
                    Files.createDirectories(out);
                    ImageIO.write(img, "png", out.resolve("once-hint-" + size[0] + ".png").toFile());
                }
                b.scheduler.shutdown();
            } catch (Throwable t) {
                failures.add(t);
            }
        });
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.get(0));
        }
    }

    @Test
    public void enabledOnceShowsSingleTargetAndCountdownWithoutClipping() throws Exception {
        List<Throwable> failures = new ArrayList<>();
        Built[] holder = new Built[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                holder[0] = build(true);
                holder[0].tab.setSize(520, 800);
                holder[0].controller.oncePanelForTests().randomOffsetCheckBox.setSelected(false);
                holder[0].controller.oncePanelForTests().enabledCheckBox.doClick(); // 啟用：鎖定並排程
                holder[0].controller.refreshSlotCards();
            } catch (Throwable t) {
                failures.add(t);
            }
        });
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> {
            try {
                Built b = holder[0];
                assertTrue(b.controller.oncePanelForTests().enabledCheckBox.isSelected());
                String trigger = b.controller.oncePanelForTests().triggerLabel.getText();
                assertTrue(trigger, trigger.startsWith("2090-01-03 09:"));
                assertTrue(b.controller.oncePanelForTests().countdownLabel.getText(), b.controller.oncePanelForTests().countdownLabel.getText().contains("天"));
                for (int[] size : SIZES) {
                    BufferedImage img = render(b, size[0], size[1]);
                    render(b, size[0], size[1]);
                    assertCardLaidOutCleanly(b, "已啟用單次 " + size[0]);
                    Path out = Paths.get("target", "shots-1717");
                    Files.createDirectories(out);
                    ImageIO.write(img, "png", out.resolve("once-enabled-" + size[0] + ".png").toFile());
                }
                b.scheduler.shutdown();
            } catch (Throwable t) {
                failures.add(t);
            }
        });
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.get(0));
        }
    }

    /** 卡片內每個可見元件都在卡片範圍內、沒被壓縮到比自己需要的還窄、彼此不重疊。 */
    private static void assertCardLaidOutCleanly(Built b, String where) {
        JPanel card = b.controller.oncePanelForTests().panel;
        Rectangle cardBounds = new Rectangle(0, 0, card.getWidth(), card.getHeight());
        List<Component> leaves = new ArrayList<>();
        collectLeaves(card, leaves);
        assertTrue(where + " 找不到單次日期欄", leaves.contains(b.controller.dateFieldForTests()));
        List<Rectangle> rects = new ArrayList<>();
        for (Component c : leaves) {
            Rectangle r = SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), card);
            rects.add(r);
            assertTrue(where + " 超出卡片：" + describe(c) + " " + r + " card=" + cardBounds, cardBounds.contains(r));
            if (c instanceof JLabel && !(c instanceof CompactShellPanels.WrappingLabel)
                    && ((JLabel) c).getText() != null && !((JLabel) c).getText().isBlank()
                    && c != b.refs.workIn.statusLabel && c != b.refs.workIn.countdownLabel
                    && c != b.refs.workIn.triggerLabel && c != b.refs.workIn.resultLabel
                    && c != b.refs.workIn.lockedSettingsLabel
                    && c != b.controller.oncePanelForTests().statusLabel && c != b.controller.oncePanelForTests().countdownLabel
                    && c != b.controller.oncePanelForTests().triggerLabel && c != b.controller.oncePanelForTests().resultLabel
                    && c != b.controller.oncePanelForTests().lockedSettingsLabel) {
                assertTrue(where + " 文字被擠窄：" + describe(c) + " w=" + c.getWidth() + " pref=" + c.getPreferredSize().width,
                        c.getWidth() >= c.getPreferredSize().width - 1);
            }
            if (c instanceof CompactShellPanels.WrappingLabel) {
                assertTrue(where + " 提示折行後高度不夠：" + describe(c) + " h=" + c.getHeight() + " pref=" + c.getPreferredSize().height,
                        c.getHeight() >= c.getPreferredSize().height - 1);
            }
            if (c == b.controller.dateFieldForTests()) {
                assertTrue(where + " 欄位被壓扁：" + describe(c) + " " + r, c.getWidth() >= 56 && c.getHeight() >= 20);
            }
        }
        for (int i = 0; i < leaves.size(); i++) {
            for (int j = i + 1; j < leaves.size(); j++) {
                Rectangle inter = rects.get(i).intersection(rects.get(j));
                assertTrue(where + " 元件重疊：" + describe(leaves.get(i)) + " " + rects.get(i) + " vs "
                                + describe(leaves.get(j)) + " " + rects.get(j),
                        inter.isEmpty() || inter.width <= 1 || inter.height <= 1);
            }
        }
    }

    private static String describe(Component c) {
        String text = c instanceof JLabel ? ((JLabel) c).getText()
                : c instanceof JButton ? ((JButton) c).getText()
                : c instanceof JCheckBox ? ((JCheckBox) c).getText()
                : c instanceof JTextField ? ((JTextField) c).getText() : "";
        return c.getClass().getSimpleName() + "「" + text + "」";
    }

    private static void collectLeaves(Container root, List<Component> out) {
        for (Component c : root.getComponents()) {
            if (!c.isVisible()) {
                continue;
            }
            if (c instanceof JLabel || c instanceof JComboBox || c instanceof JTextField
                    || c instanceof JCheckBox || c instanceof JButton) {
                if (c.getWidth() > 0 && c.getHeight() > 0) {
                    out.add(c);
                }
            } else if (c instanceof Container) {
                collectLeaves((Container) c, out);
            }
        }
    }

    @SuppressWarnings("unused")
    private static JComponent unused;
}
