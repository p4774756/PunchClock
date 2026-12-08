package com.example.plugin.peers;

import com.example.PeerGraffiti;
import com.example.ui.CandyTheme;
import com.example.ui.NightTheme;
import org.junit.Test;
import javax.swing.JPopupMenu;
import javax.swing.JMenuItem;
import javax.swing.border.CompoundBorder;
import javax.swing.border.LineBorder;
import java.awt.event.MouseEvent;

import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.FontMetrics;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PeerChatTranscriptTest {

    @Test
    public void rendersIncomingAndOutgoingWithAlignment() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("John Wick", "SansSerif", 13);
            t.setSize(480, 320);
            t.append(store.addMessage("John Wick", false, "你好\n第二行", "", 1_000L));
            t.append(store.addMessage("John Wick", true, "收到", "", 2_000L));
            t.append(store.addMessage("John Wick", false, "店長說", "", 1_500L, "小王"));

            assertEquals("left", t.sideOf("你好"));
            assertEquals("left", t.sideOf("收到"));
            assertEquals("left", t.sideOf("店長說"));
            assertEquals("你好\n第二行", t.bodyOf("你好"));
            assertTrue(t.sideOf("小王").equals("left"));
            assertEquals("我", PeerChatTranscript.sourceLabel(
                    store.addMessage("John Wick", true, "x", "", 2_000L), "John Wick"));
            assertEquals("小王 · John Wick", PeerChatTranscript.sourceLabel(
                    store.addMessage("John Wick", false, "店長說", "", 1_500L, "小王"), "John Wick"));
            assertTrue(t.bodyOf("你好").contains("第二行"));
            assertFalse(t.preservesLayout("你好"));
        });
    }

    @Test
    public void skipsLegacyPokeAndRendersNote() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(480, 320);
            try {
                t.append(legacyPokeEntry("alice", false, 1_000L));
                t.append(legacyPokeEntry("alice", true, 2_000L));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
            t.append(store.addNote("alice", "已直傳「a.txt」", 3_000L));

            assertEquals("", t.sideOf("戳了你一下"));
            assertEquals("", t.sideOf("你戳了對方一下"));
            assertEquals("left", t.sideOf("已直傳"));
            assertEquals("我", PeerChatTranscript.sourceLabel(store.addNote("alice", "已直傳「b.txt」", 4_000L), "alice"));
            assertEquals("alice", PeerChatTranscript.sourceLabel(store.addNote("alice", "對方傳來「b.txt」", 5_000L), "alice"));
            assertEquals("", PeerChatTranscript.sourceLabel(store.addNote("alice", "訊息沒有送出", 6_000L), "alice"));
            assertEquals("已直傳「a.txt」", t.bodyOf("已直傳"));
        });
    }

    @Test
    public void graffitiDirectSkipsTagText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            String encoded;
            try {
                encoded = PeerImage.encode(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB));
            } catch (java.io.IOException ex) {
                throw new RuntimeException(ex);
            }
            t.append(store.addMessage("alice", false, PeerGraffiti.TAG_DIRECT, encoded, 1_000L));
            assertEquals("", t.bodyOf(PeerGraffiti.TAG_DIRECT));
            assertTrue(hasIcon(t));
        });
    }

    @Test
    public void embedsImageAndSurvivesBrokenImage() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(480, 320);
            String encoded;
            try {
                encoded = PeerImage.encode(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB));
            } catch (java.io.IOException ex) {
                throw new RuntimeException(ex);
            }
            t.append(store.addMessage("alice", false, "", encoded, 1_000L));
            assertTrue("圖片要以縮圖放進氣泡", hasIcon(t));

            t.append(store.addMessage("alice", false, "壞圖", "not-an-image", 2_000L));
            assertEquals("壞圖", t.bodyOf("壞圖"));
            assertTrue(treeText(t).contains("（圖片無法顯示）"));
        });
    }

    @Test
    public void keepsCodeIndentAndOffersTheOriginalTextForCopy() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String trace = "java.lang.IllegalStateException: boom\n"
                    + "    at com.example.App.main(App.java:10)\n"
                    + "\tstill indented";
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(480, 400);
            PeerChatStore.Entry entry = store.addMessage("alice", false, trace, "", 1_000L);
            t.append(entry);
            assertTrue(t.preservesLayout("IllegalStateException"));
            assertEquals(trace, t.bodyOf("IllegalStateException"));
            assertEquals(trace, PeerChatTranscript.copyPayload(entry));
            assertTrue(PeerChatTranscript.preserveLayout(trace));
            assertFalse(PeerChatTranscript.preserveLayout("你好\n第二行"));
        });
    }

    @Test
    public void rightClickCopiesSelectedOrWholeMessage() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String text = "這是一則超長訊息用來測試右鍵複製，可以整則或只複製選取的部分。";
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(480, 400);
            t.append(store.addMessage("alice", false, text, "", 1_000L));

            JTextArea body = t.bodyAreaOf("超長訊息");
            assertNotNull(body);
            JPopupMenu menu = t.messageCopyMenuOf("超長訊息");
            assertNotNull(menu);
            java.util.List<String> labels = new java.util.ArrayList<>();
            for (int i = 0; i < menu.getComponentCount(); i++) {
                if (menu.getComponent(i) instanceof JMenuItem) {
                    labels.add(((JMenuItem) menu.getComponent(i)).getText());
                }
            }
            assertTrue(labels.contains("複製選取文字"));
            assertTrue(labels.contains("複製整則訊息"));

            body.select(0, 2);
            JMenuItem copySel = (JMenuItem) menu.getClientProperty("punchclock.copySelection");
            JMenuItem copyAll = (JMenuItem) menu.getClientProperty("punchclock.copyAll");
            assertNotNull(copySel);
            assertNotNull(copyAll);
            MouseEvent press = new MouseEvent(
                    body, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                    0, 8, 8, 8, 8, 1, true, MouseEvent.BUTTON3);
            t.maybeShowMessageCopyPopup("超長訊息", press);
            assertTrue(copySel.isEnabled());
            assertTrue(copyAll.isEnabled());
            copySel.doClick();
            assertEquals("這是", t.lastCopiedText());
            copyAll.doClick();
            assertEquals(text, t.lastCopiedText());
            menu.setVisible(false);
        });
    }

    @Test
    public void fileNotesShowNameAndSize() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(520, 360);
            t.append(store.addMessage("alice", true, "int x = 1;", "", 1_000L));
            assertFalse(t.preservesLayout("int x"));
            assertEquals("int x = 1;", t.bodyOf("int x"));

            PeerChatTranscript.FileNotice notice = PeerChatTranscript.fileNotice(
                    "對方傳來「notes.txt」（12 KB）");
            assertEquals("notes.txt", notice.name);
            assertEquals("12 KB", notice.size);
            assertEquals("對方傳來", notice.status);
            assertEquals(null, PeerChatTranscript.fileNotice("訊息沒有送出"));
            t.append(store.addNote("alice", "對方傳來「notes.txt」（12 KB）", 2_000L));
            assertEquals("left", t.sideOf("notes.txt"));
            assertTrue(treeText(t).contains("檔案  notes.txt"));
            assertTrue(treeText(t).contains("12 KB"));
        });
    }

    @Test
    public void shortOwnMessageShowsFullText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(480, 320);
            t.append(store.addMessage("alice", false, "早安！今天有什麼需要我幫忙的嗎？", "", 1_000L));
            t.append(store.addMessage("alice", true, "行程", "", 2_000L));
            t.append(store.addMessage("alice", false, "好的，已幫您確認行程。", "", 3_000L));
            t.doLayout();
            assertEquals("行程", t.bodyOf("行程"));
            assertFalse(hasCopyButton(t));
            JTextArea later = findArea(t, "好的，已幫您確認行程。");
            FontMetrics fm = later.getFontMetrics(later.getFont());
            int needed = fm.stringWidth("好的，已幫您確認行程。");
            assertTrue("later message clipped: size=" + later.getSize() + " needW=" + needed,
                    later.getWidth() >= needed || later.getHeight() >= fm.getHeight() * 2);
        });
    }

    @Test
    public void clearEmptiesTranscript() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.append(store.addMessage("alice", false, "hi", "", 1L));
            t.clear();
            assertEquals("", t.sideOf("hi"));
            assertEquals(0, t.getComponentCount());
        });
    }

    @Test
    public void detectsPlainJavaSourceAndShowsCopyOnCodeBlock() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String code = "package com.example.demo;\n"
                    + "import java.util.List;\n"
                    + "public class Demo {\n"
                    + "  void run() { System.out.println(1); }\n"
                    + "}";
            assertTrue(PeerChatTranscript.looksLikeSourceCode(code));
            assertTrue(PeerChatTranscript.preserveLayout(code));
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(520, 400);
            t.append(store.addMessage("alice", false, code, "", 1_000L));
            assertTrue(t.preservesLayout("package com.example"));
            assertTrue(hasCopyButton(t));
        });
    }

    @Test
    public void messageTitleUsesNameDotTime() {
        PeerChatStore store = new PeerChatStore();
        PeerChatStore.Entry entry = store.addMessage("alice", false, "hi", "", 3_600_000L);
        String title = PeerChatTranscript.messageTitle(entry, "alice", ZoneOffset.UTC);
        assertTrue(title.contains(" · "));
        assertFalse(title.contains("("));
    }

    @Test
    public void formatsTodayAsTimeOnlyAndOtherDaysWithDate() {
        ZoneId zone = ZoneOffset.UTC;
        long now = System.currentTimeMillis();
        assertTrue(PeerChatTranscript.formatTime(now, zone).matches("\\d{2}:\\d{2}"));
        long longAgo = 86_400_000L * 400;
        assertTrue(PeerChatTranscript.formatTime(longAgo, zone).matches("\\d{2}-\\d{2} \\d{2}:\\d{2}"));
    }

    @Test
    public void newlyAppendedPlainMessageMatchesThemedPeerStyle() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(480, 320);
            t.append(store.addMessage("alice", false, "第一則", "", 1_000L));
            NightTheme.apply(t);
            t.append(store.addMessage("alice", true, "第二則", "", 2_000L));

            JTextArea first = findArea(t, "第一則");
            JTextArea second = findArea(t, "第二則");
            assertNotNull(first);
            assertNotNull(second);
            assertPlainMessageBodyStyle(first);
            assertPlainMessageBodyStyle(second);

            JLabel firstHeader = findMessageHeader(t, "第一則");
            JLabel secondHeader = findMessageHeader(t, "第二則");
            assertNotNull(firstHeader);
            assertNotNull(secondHeader);
            assertEquals(firstHeader.getForeground().getRGB(), secondHeader.getForeground().getRGB());
        });
    }

    @Test
    public void longBubblesClampToCompactWidth() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            String longText = "這是一則比較長的訊息，用來確認 340 寬的聊天視窗會自動換行，"
                    + "不會把氣泡或檔案卡片水平撐出視埠。";
            t.append(store.addMessage("alice", false, longText, "", 1_000L));
            t.append(store.addMessage("alice", true, "收到，視窗可以放在角落。", "", 2_000L));
            t.append(store.addNote("alice", "對方傳來「weekly-report.pdf」（2.4 MB）", 3_000L));
            t.setSize(340, 480);
            t.doLayout();
            t.validate();
            assertNoHorizontalOverflow(t, 340);
        });
    }

    private static void assertNoHorizontalOverflow(Component root, int width) {
        Rectangle viewport = new Rectangle(0, 0, width, Integer.MAX_VALUE);
        assertNoHorizontalOverflow(root, root, viewport);
    }

    private static void assertNoHorizontalOverflow(Component origin, Component component, Rectangle viewport) {
        Rectangle bounds = SwingUtilities.convertRectangle(
                component.getParent() == null ? component : component.getParent(),
                component.getParent() == null
                        ? new Rectangle(0, 0, component.getWidth(), component.getHeight())
                        : component.getBounds(),
                origin);
        assertTrue("元件超出視埠寬度：" + component.getClass().getSimpleName()
                        + " bounds=" + bounds + " text=" + describe(component),
                bounds.x + bounds.width <= viewport.width + 1);
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                assertNoHorizontalOverflow(origin, child, viewport);
            }
        }
    }

    private static String describe(Component component) {
        if (component instanceof JLabel) {
            return String.valueOf(((JLabel) component).getText());
        }
        if (component instanceof JTextArea) {
            return ((JTextArea) component).getText();
        }
        return component.getClass().getSimpleName();
    }

    private static PeerChatStore.Entry legacyPokeEntry(String peerId, boolean outgoing, long timeMs)
            throws Exception {
        Constructor<PeerChatStore.Entry> ctor = PeerChatStore.Entry.class.getDeclaredConstructor(
                String.class, boolean.class, PeerChatStore.Kind.class,
                String.class, String.class, long.class);
        ctor.setAccessible(true);
        return ctor.newInstance(peerId, outgoing, PeerChatStore.Kind.POKE, "", "", timeMs);
    }


    private static void assertPlainMessageBodyStyle(JTextArea area) {
        assertEquals(CandyTheme.FIELD.getRGB(), area.getBackground().getRGB());
        assertTrue(area.isOpaque());
        assertTrue(area.getBorder() instanceof CompoundBorder);
        LineBorder line = (LineBorder) ((CompoundBorder) area.getBorder()).getOutsideBorder();
        assertEquals(CandyTheme.EDGE.getRGB(), line.getLineColor().getRGB());
    }

    private static JLabel findMessageHeader(PeerChatTranscript transcript, String bodySnippet) {
        JTextArea body = findArea(transcript, bodySnippet);
        if (body == null) {
            return null;
        }
        Container block = body.getParent();
        while (block != null && !(block.getLayout() instanceof java.awt.BorderLayout)) {
            block = block.getParent();
        }
        if (block == null) {
            return null;
        }
        for (Component child : block.getComponents()) {
            if ("North".equals(((java.awt.BorderLayout) block.getLayout()).getConstraints(child))
                    && child instanceof Container) {
                for (Component headerChild : ((Container) child).getComponents()) {
                    if (headerChild instanceof JLabel) {
                        return (JLabel) headerChild;
                    }
                }
            }
        }
        return null;
    }

    private static JTextArea findArea(Component component, String text) {
        if (component instanceof JTextArea) {
            JTextArea area = (JTextArea) component;
            if (text.equals(area.getText())) {
                return area;
            }
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                JTextArea found = findArea(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean hasCopyButton(Component component) {
        if (component instanceof javax.swing.JButton) {
            String text = ((javax.swing.JButton) component).getText();
            if (text != null && text.startsWith("複製")) {
                return true;
            }
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                if (hasCopyButton(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasIcon(Component component) {
        if (component instanceof JLabel && ((JLabel) component).getIcon() != null) {
            return true;
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                if (hasIcon(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String treeText(Component component) {
        StringBuilder text = new StringBuilder();
        collect(component, text);
        return text.toString();
    }

    private static void collect(Component component, StringBuilder text) {
        if (component instanceof JLabel) {
            text.append(((JLabel) component).getText());
        }
        if (component instanceof javax.swing.text.JTextComponent) {
            text.append(((javax.swing.text.JTextComponent) component).getText());
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                collect(child, text);
            }
        }
    }
}
