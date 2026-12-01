package com.example.ui;

import org.junit.Test;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JFileChooser;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1203：macOS（Aqua）缺 Metal 的 FileChooser.* 字串與右鍵選單被全域深色主題洗成空白。
 * 全部以 headless 方式執行（不開視窗，只畫到 BufferedImage）。
 */
public class Issue1203FileChooserMenuTest {

    private static final String[] DARK_THEME_KEYS = {
            "PopupMenu.background", "PopupMenu.foreground",
            "Menu.background", "Menu.foreground",
            "MenuItem.background", "MenuItem.foreground",
            "RadioButtonMenuItem.background", "RadioButtonMenuItem.foreground",
            "CheckBoxMenuItem.background", "CheckBoxMenuItem.foreground",
    };

    @Test
    public void fileChooserTextsAreTraditionalChineseAndNeverRawKeys() {
        String[][] texts = UiFonts.fileChooserTexts();
        Map<String, String> byKey = new HashMap<>();
        for (String[] pair : texts) {
            assertEquals(2, pair.length);
            assertTrue(pair[0], pair[0].startsWith("FileChooser."));
            assertFalse(pair[1].isBlank());
            assertFalse("值不可是原始 key：" + pair[0], pair[1].startsWith("FileChooser."));
            byKey.put(pair[0], pair[1]);
        }
        assertEquals("名稱", byKey.get("FileChooser.fileNameHeaderText"));
        assertEquals("大小", byKey.get("FileChooser.fileSizeHeaderText"));
        assertEquals("類型", byKey.get("FileChooser.fileTypeHeaderText"));
        assertEquals("修改日期", byKey.get("FileChooser.fileDateHeaderText"));
        assertEquals("檢視", byKey.get("FileChooser.viewMenuLabelText"));
        assertEquals("清單", byKey.get("FileChooser.listViewActionLabelText"));
        assertEquals("詳細資料", byKey.get("FileChooser.detailsViewActionLabelText"));
        assertEquals("重新整理", byKey.get("FileChooser.refreshActionLabelText"));
        assertEquals("新建資料夾", byKey.get("FileChooser.newFolderActionLabelText"));
        assertEquals("{0} KB", byKey.get("FileChooser.fileSizeKiloBytes"));
    }

    @Test
    public void detailsTableHeadersShowChineseNotRawKeys() throws Exception {
        JFileChooser chooser = createChooser();
        List<String> headers = new ArrayList<>();
        for (Component c : flatten(chooser)) {
            if (c instanceof JTable) {
                JTable table = (JTable) c;
                for (int i = 0; i < table.getColumnCount(); i++) {
                    headers.add(String.valueOf(table.getColumnModel().getColumn(i).getHeaderValue()));
                }
            }
        }
        assertFalse("應該有詳細資料表頭", headers.isEmpty());
        for (String header : headers) {
            assertFalse("表頭不應是原始 key：" + header, header.startsWith("FileChooser."));
            assertFalse(header.contains("HeaderText"));
        }
        assertEquals("名稱", headers.get(0));
        assertTrue(headers.toString(), headers.contains("大小"));
        assertTrue(headers.toString(), headers.contains("修改日期"));
    }

    @Test
    public void contextMenuKeepsLightBackgroundAndDarkTextEvenUnderDarkTheme() throws Exception {
        Map<String, Object> saved = new HashMap<>();
        for (String key : DARK_THEME_KEYS) {
            saved.put(key, UIManager.get(key));
        }
        try {
            for (String key : DARK_THEME_KEYS) {
                UIManager.put(key, key.endsWith("foreground") ? new Color(235, 230, 250) : new Color(28, 20, 48));
            }
            JFileChooser chooser = createChooser();
            // 深色主題在選單建立「之後」才套用，也不能把已建好的右鍵選單洗掉。
            for (String key : DARK_THEME_KEYS) {
                UIManager.put(key, key.endsWith("foreground") ? new Color(250, 250, 250) : new Color(255, 255, 255));
            }
            JPopupMenu popup = findFilePanePopup(chooser);
            assertNotNull("找不到選檔面板右鍵選單", popup);
            List<JMenuItem> items = UiFonts.fileChooserMenuItemsForTest(popup);
            List<String> labels = new ArrayList<>();
            for (JMenuItem item : items) {
                labels.add(item.getText());
                assertReadable(item.getText(), item.getForeground(), item.getBackground());
                assertTrue(item.getText(), item.isOpaque());
            }
            assertTrue(labels.toString(), labels.contains("檢視"));
            assertTrue(labels.toString(), labels.contains("清單"));
            assertTrue(labels.toString(), labels.contains("詳細資料"));
            assertTrue(labels.toString(), labels.contains("重新整理"));
            assertTrue(labels.toString(), labels.contains("新建資料夾"));
            assertReadable("popup", popup.getForeground(), popup.getBackground());
            assertReadable("viewMenu popup", Color.BLACK, popup.getBackground());
            assertRendersDarkTextOnLight(popup);
        } finally {
            for (Map.Entry<String, Object> e : saved.entrySet()) {
                UIManager.put(e.getKey(), e.getValue());
            }
        }
    }

    @Test
    public void styleFileChooserPopupMenuFixesWhiteOnWhiteMenuAndSubMenu() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPopupMenu popup = new JPopupMenu();
            JMenu view = new JMenu("檢視");
            JRadioButtonMenuItem list = new JRadioButtonMenuItem("清單");
            JCheckBoxMenuItem check = new JCheckBoxMenuItem("勾選");
            view.add(list);
            view.add(check);
            JMenuItem refresh = new JMenuItem("重新整理");
            popup.add(view);
            popup.addSeparator();
            popup.add(refresh);
            // 模擬被深色主題洗成「白底淺字」。
            for (JMenuItem item : new JMenuItem[] {view, list, check, refresh}) {
                item.setForeground(new Color(245, 245, 245));
                item.setBackground(Color.WHITE);
            }
            popup.setBackground(Color.WHITE);
            popup.setForeground(new Color(245, 245, 245));

            UiFonts.styleFileChooserPopupMenu(popup);

            for (JMenuItem item : new JMenuItem[] {view, list, check, refresh}) {
                assertReadable(item.getText(), item.getForeground(), item.getBackground());
            }
            assertReadable("popup", popup.getForeground(), popup.getBackground());
            assertReadable("subpopup", view.getPopupMenu().getForeground(), view.getPopupMenu().getBackground());
            assertEquals(4, UiFonts.fileChooserMenuItemsForTest(popup).size());
        });
    }

    @Test
    public void popupBecomingVisibleRestoresColors() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPopupMenu popup = new JPopupMenu();
            JMenuItem refresh = new JMenuItem("重新整理");
            popup.add(refresh);
            UiFonts.styleFileChooserPopupMenu(popup);
            refresh.setForeground(new Color(250, 250, 250));
            refresh.setBackground(Color.WHITE);
            for (javax.swing.event.PopupMenuListener l : popup.getPopupMenuListeners()) {
                l.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup));
            }
            assertReadable("refresh", refresh.getForeground(), refresh.getBackground());
        });
    }

    // ----- helpers -----

    private static JFileChooser createChooser() throws Exception {
        AtomicReference<JFileChooser> holder = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> holder.set(UiFonts.fileChooser()));
        return holder.get();
    }

    private static JPopupMenu findFilePanePopup(JFileChooser chooser) throws Exception {
        AtomicReference<JPopupMenu> holder = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            for (Component c : flatten(chooser)) {
                if (c instanceof javax.swing.JComponent && c.getClass().getName().endsWith("FilePane")) {
                    holder.set(((javax.swing.JComponent) c).getComponentPopupMenu());
                    return;
                }
            }
        });
        return holder.get();
    }

    private static void assertRendersDarkTextOnLight(JPopupMenu popup) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            java.awt.Dimension size = popup.getPreferredSize();
            popup.setSize(size);
            popup.doLayout();
            for (Component c : popup.getComponents()) {
                c.setSize(size.width, c.getPreferredSize().height);
            }
            BufferedImage image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = image.createGraphics();
            try {
                popup.paint(g);
            } finally {
                g.dispose();
            }
            int light = 0;
            int dark = 0;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    double l = luminance(new Color(image.getRGB(x, y)));
                    if (l > 0.8) {
                        light++;
                    } else if (l < 0.2) {
                        dark++;
                    }
                }
            }
            int total = image.getWidth() * image.getHeight();
            assertTrue("選單應以淺色底為主：light=" + light + "/" + total, light > total / 2);
            assertTrue("選單應畫得出深色文字：dark=" + dark, dark > 20);
        });
    }

    private static void assertReadable(String what, Color fg, Color bg) {
        double ratio = contrast(fg, bg);
        assertTrue(what + " 對比不足 " + ratio + " fg=" + fg + " bg=" + bg, ratio >= 4.5);
        assertTrue(what + " 背景應為淺色", luminance(bg) > 0.5);
        assertTrue(what + " 前景應為深色", luminance(fg) < 0.3);
    }

    private static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double luminance(Color c) {
        return 0.2126 * channel(c.getRed()) + 0.7152 * channel(c.getGreen()) + 0.0722 * channel(c.getBlue());
    }

    private static double channel(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    private static List<Component> flatten(Component root) {
        List<Component> list = new ArrayList<>();
        list.add(root);
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                list.addAll(flatten(child));
            }
        }
        return list;
    }
}
