package com.example.ui;

import org.junit.Test;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.plaf.metal.MetalFileChooserUI;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * macOS 選檔面板深底黑字修正：外掛直接 new 的選檔面板也要換成 Metal 淺色面板，
 * 下拉選單（資料夾、檔案格式）淺底黑字，停用的確定按鈕文字仍看得清楚。headless 執行。
 */
public class MacFileChooserContrastTest {

    private static final Color DARK_THEME_FIELD = new Color(0x0D, 0x11, 0x18);

    @Test
    public void doesNotDependOnReflectionIntoSwingInternals() throws Exception {
        Path src = Path.of("src/main/java/com/example/ui/MacSwingContrast.java");
        if (!Files.exists(src)) {
            src = Path.of("client/src/main/java/com/example/ui/MacSwingContrast.java");
        }
        String text = Files.readString(src, StandardCharsets.UTF_8);
        assertFalse("Java 17+ 不開放 javax.swing 給未命名模組，反射 setUI 會失敗", text.contains(".setAccessible("));
        assertTrue(text.contains("chooser.updateUI()"));
    }

    @Test
    public void pluginCreatedChooserGetsMetalLightCombosAndReadableButtons() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            // 模擬經典 DOS 外掛：直接 new JFileChooser()，只選資料夾
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("選擇 DOS 遊戲資料夾");
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            MacSwingContrast.restyleFileChooser(chooser);
            assertTrue(chooser.getUI() instanceof MetalFileChooserUI);
            assertEquals("只選資料夾的設定要保留", JFileChooser.DIRECTORIES_ONLY, chooser.getFileSelectionMode());
            checkCombos(chooser);
            checkButtons(chooser);
        });
    }

    @Test
    public void coreChooserCombosAreReadableToo() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JFileChooser chooser = UiFonts.fileChooser();
            MacSwingContrast.restyleFileChooser(chooser);
            checkCombos(chooser);
            checkButtons(chooser);
        });
    }

    @Test
    public void comboCurrentValueIsPaintedLightWithDarkText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JFileChooser chooser = new JFileChooser();
            MacSwingContrast.restyleFileChooser(chooser);
            List<JComboBox<?>> combos = new ArrayList<>();
            collectCombos(chooser, combos);
            assertFalse(combos.isEmpty());
            JComboBox<?> combo = combos.get(0);
            combo.setSize(220, 26);
            combo.doLayout();
            BufferedImage img = new BufferedImage(220, 26, BufferedImage.TYPE_INT_RGB);
            combo.paint(img.getGraphics());
            int dark = 0;
            int light = 0;
            // 只看文字區（避開右側箭頭）
            for (int x = 4; x < 180; x++) {
                for (int y = 3; y < 23; y++) {
                    Color c = new Color(img.getRGB(x, y));
                    if (MacSwingContrast.contrast(c, DARK_THEME_FIELD) < 1.3) {
                        dark++;
                    }
                    if (MacSwingContrast.luminance(c) > 0.8) {
                        light++;
                    }
                }
            }
            assertTrue("下拉目前選取值的底色應為淺色，而不是主題的深色：" + dark, light > dark * 3);
        });
    }

    private static void checkCombos(JFileChooser chooser) {
        List<JComboBox<?>> combos = new ArrayList<>();
        collectCombos(chooser, combos);
        assertFalse("選檔面板應有下拉選單", combos.isEmpty());
        for (JComboBox<?> combo : combos) {
            assertTrue("下拉應使用淺色 UI：" + combo.getUI().getClass().getName(),
                    combo.getUI() instanceof MacSwingContrast.LightComboBoxUI);
            assertTrue(combo.getRenderer() instanceof MacSwingContrast.ReadableRenderer);
            JList<Object> list = new JList<>();
            Component normal = raw(combo).getListCellRendererComponent(list, combo.getSelectedItem(), 0, false, false);
            assertTrue("清單未選中項目需淺底深字",
                    MacSwingContrast.contrast(normal.getForeground(), normal.getBackground()) >= 4.5);
            assertTrue(MacSwingContrast.luminance(normal.getBackground()) > 0.5);
            Component selected = raw(combo).getListCellRendererComponent(list, combo.getSelectedItem(), 0, true, false);
            assertTrue("清單選中項目需有足夠對比",
                    MacSwingContrast.contrast(selected.getForeground(), selected.getBackground()) >= 3.0);
            Component current = raw(combo).getListCellRendererComponent(list, combo.getSelectedItem(), -1, false, false);
            assertTrue("目前選取值需深字", MacSwingContrast.luminance(current.getForeground()) < 0.2);
        }
    }

    private static void checkButtons(JFileChooser chooser) {
        List<JButton> buttons = new ArrayList<>();
        collectButtons(chooser, buttons);
        int checked = 0;
        for (JButton b : buttons) {
            String label = b.getText() == null ? "" : b.getText().trim();
            if (label.isEmpty() || b.getParent() instanceof javax.swing.JToolBar) {
                continue;
            }
            checked++;
            assertTrue(label + " 應使用可讀的按鈕 UI", b.getUI() instanceof MacSwingContrast.ReadableButtonUI);
            b.setEnabled(false);
            b.setSize(90, 28);
            BufferedImage img = new BufferedImage(90, 28, BufferedImage.TYPE_INT_RGB);
            b.paint(img.getGraphics());
            Color bg = new Color(img.getRGB(4, 14));
            boolean readableText = false;
            for (int x = 0; x < 90; x++) {
                for (int y = 0; y < 28; y++) {
                    Color c = new Color(img.getRGB(x, y));
                    if (MacSwingContrast.contrast(c, bg) >= 3.0 && MacSwingContrast.luminance(c) < MacSwingContrast.luminance(bg)) {
                        readableText = true;
                    }
                }
            }
            assertTrue("停用的「" + label + "」按鈕文字需與底色有足夠對比", readableText);
            b.setEnabled(true);
        }
        assertTrue("應找到選檔面板的按鈕", checked >= 2);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static javax.swing.ListCellRenderer raw(JComboBox<?> combo) {
        return combo.getRenderer();
    }

    private static void collectCombos(Component c, List<JComboBox<?>> out) {
        if (c instanceof JComboBox) {
            out.add((JComboBox<?>) c);
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                collectCombos(child, out);
            }
        }
    }

    private static void collectButtons(Component c, List<JButton> out) {
        if (c instanceof JButton) {
            out.add((JButton) c);
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                collectButtons(child, out);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void collect(Component c, List<T> out, Class<T> type) {
        if (type.isInstance(c)) {
            out.add((T) c);
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                collect(child, out, type);
            }
        }
    }
}
