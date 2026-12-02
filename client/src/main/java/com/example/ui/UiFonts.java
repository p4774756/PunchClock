package com.example.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JSeparator;
import javax.swing.JComponent;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.MenuElement;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.plaf.basic.BasicCheckBoxMenuItemUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicMenuUI;
import javax.swing.plaf.basic.BasicPopupMenuSeparatorUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;
import javax.swing.plaf.basic.BasicRadioButtonMenuItemUI;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.Action;
import javax.swing.JToolBar;
import javax.swing.plaf.metal.MetalButtonUI;
import javax.swing.plaf.metal.MetalFileChooserUI;
import javax.swing.plaf.metal.MetalLookAndFeel;
import java.awt.event.ActionEvent;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Window;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.KeyStroke;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 跨平台字型與對話框入口。
 * <p>
 * 主畫面中文用平台字（Mac：PingFang TC），英數欄位用 SansSerif。
 * 不要改 UIManager 全域字型——會連原本正常的標籤一起缺字。
 * 對話框請走 showMessage／showConfirm／fileChooser／showCopyableMessage，不要直接 new JOptionPane／JFileChooser。
 */
public final class UiFonts {

    /** 對話框訊息寬度，跟以往 HTML 訊息的 420px 對齊。 */
    private static final int MESSAGE_WIDTH = 420;
    /** 圖片預覽縮圖上限，跟以往對話框寬度對齊。 */
    private static final int IMAGE_PREVIEW_MAX_W = 420;
    private static final int IMAGE_PREVIEW_MAX_H = 320;
    /** 預覽視窗最小寬度：直圖時也要容下一整排「複製／另存／關閉」。 */
    static final int IMAGE_PREVIEW_MIN_WIDTH = 260;
    /** modelessDialog 預設 DO_NOTHING；預覽視窗必須改成 DISPOSE，系統標題列 X 才會關。 */
    static final int IMAGE_PREVIEW_CLOSE_OPERATION = JDialog.DISPOSE_ON_CLOSE;
    static final String IMAGE_PREVIEW_COPY = "複製";
    static final String IMAGE_PREVIEW_COPIED = "已複製";
    static final String IMAGE_PREVIEW_SAVE = "另存";
    static final String IMAGE_PREVIEW_CLOSE = "關閉";
    static final String IMAGE_PREVIEW_TOOLBAR_NAME = "image-preview-toolbar";
    /** 上次按確定的選檔資料夾。另存新檔若另外指定目錄，不會改到這裡。 */
    private static File rememberedOpenDirectory;
    private static Consumer<Path> openDirectoryChosen;

    private UiFonts() {
    }

    public static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    public static Font chinesePlain(int size) {
        return chinese(Font.PLAIN, size);
    }

    public static Font chineseBold(int size) {
        return chinese(Font.BOLD, size);
    }

    public static Font chinese(int style, int size) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return new Font("微軟正黑體", style, size);
        }
        if (os.contains("mac")) {
            return new Font("PingFang TC", style, size);
        }
        return new Font(Font.SANS_SERIF, style, size);
    }

    /** URL、ID、網路測試等以 ASCII 為主的文字 */
    public static Font latinPlain(int size) {
        return new Font(Font.SANS_SERIF, Font.PLAIN, size);
    }

    public static Font latinBold(int size) {
        return new Font(Font.SANS_SERIF, Font.BOLD, size);
    }

    public static void showWarning(Component parent, String message, String title) {
        showMessage(parent, message, title, JOptionPane.WARNING_MESSAGE);
    }

    public static void showMessage(Component parent, String message, String title, int messageType) {
        JOptionPane.showMessageDialog(parent, messageBody(message), title, messageType);
    }

    public static void showMessage(
            Component parent, String message, String title, int messageType, Icon icon) {
        JOptionPane.showMessageDialog(parent, messageBody(message), title, messageType, icon);
    }

    /**
     * 可選取、可一鍵複製的訊息對話框（給同事文字訊息用）。
     */
    public static void showCopyableMessage(
            Component parent, String message, String title, int messageType, Icon icon) {
        showCopyableMessage(parent, message, message, title, messageType, icon);
    }

    /**
     * @param copyText 按「複製文字」時放進剪貼簿的內容（可與顯示文字不同，例如不含時間）
     */
    public static void showCopyableMessage(
            Component parent, String message, String copyText, String title, int messageType, Icon icon) {
        JOptionPane.showMessageDialog(
                parent, buildCopyablePanel(message, copyText), title, messageType, icon);
    }

    /**
     * 同事圖文訊息：上方顯示縮圖（可另存原圖），下方是可複製的文字。
     *
     * @param copyText 空白時只顯示 message（純圖片、沒有文字可複製）
     */
    public static void showCopyableMessageWithImage(
            Component parent, String message, String copyText, String title, int messageType,
            Icon icon, BufferedImage image) {
        JDialog dialog = createCopyableImageDialog(parent, message, copyText, title, image);
        dialog.setVisible(true);
    }

    /**
     * 組好圖片預覽對話框（不顯示）。標題列關閉鈕會釋放視窗；
     * 底部是單列緊湊工具列，直圖時也不會折成兩行。
     */
    static JDialog createCopyableImageDialog(
            Component parent, String message, String copyText, String title, BufferedImage image) {
        JDialog dialog = modelessDialog(parent, title == null ? "" : title);
        // modelessDialog 預設 DO_NOTHING_ON_CLOSE（給確認／存檔對話框自己處理關閉）。
        // 圖片預覽沒有要攔截關閉，必須改回 DISPOSE，否則系統標題列的 X 不會有反應。
        dialog.setDefaultCloseOperation(IMAGE_PREVIEW_CLOSE_OPERATION);
        ImagePreviewUi ui = buildCopyableImageUi(dialog, message, copyText, image, dialog::dispose);
        dialog.setContentPane(ui.shell);
        installImagePreviewKeys(dialog.getRootPane(), ui.copyButton, image, dialog::dispose);
        dialog.pack();
        int chrome = dialog.getInsets().left + dialog.getInsets().right;
        int minWidth = ui.minimumWidth() + chrome;
        Dimension size = dialog.getSize();
        if (size.width < minWidth) {
            dialog.setSize(minWidth, size.height);
            dialog.validate();
        }
        dialog.setLocationRelativeTo(ownerOf(parent));
        return dialog;
    }

    static final class ImagePreviewUi {
        final JPanel shell;
        final JComponent toolbar;
        final CandyButton copyButton;
        final CandyButton saveButton;
        final CandyButton closeButton;

        ImagePreviewUi(
                JPanel shell,
                JComponent toolbar,
                CandyButton copyButton,
                CandyButton saveButton,
                CandyButton closeButton) {
            this.shell = shell;
            this.toolbar = toolbar;
            this.copyButton = copyButton;
            this.saveButton = saveButton;
            this.closeButton = closeButton;
        }

        int minimumWidth() {
            return Math.max(IMAGE_PREVIEW_MIN_WIDTH, toolbar.getPreferredSize().width + 16);
        }

        void layoutForPreferredSize() {
            int width = Math.max(shell.getPreferredSize().width, minimumWidth());
            int height = shell.getPreferredSize().height;
            shell.setSize(width, height);
            shell.doLayout();
            layoutTree(shell);
            shell.validate();
            height = Math.max(height, shell.getPreferredSize().height);
            shell.setSize(width, height);
            shell.doLayout();
            layoutTree(shell);
            shell.validate();
        }
    }

    static ImagePreviewUi buildCopyableImageUi(
            Component saveParent,
            String message,
            String copyText,
            BufferedImage image,
            Runnable onClose) {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setOpaque(false);

        CandyButton copyButton = null;
        CandyButton saveButton = null;
        if (image != null) {
            JLabel imageLabel = new JLabel(new ImageIcon(fitForDisplay(
                    image, IMAGE_PREVIEW_MAX_W, IMAGE_PREVIEW_MAX_H)));
            imageLabel.setHorizontalAlignment(JLabel.CENTER);
            imageLabel.setOpaque(false);
            imageLabel.setToolTipText("按右鍵可複製圖片");

            JMenuItem copyItem = new JMenuItem("複製圖片");
            copyItem.setFont(chinesePlain(12));
            copyItem.addActionListener(e -> copyImageToClipboard(image));
            JMenuItem saveItem = new JMenuItem("另存圖片…");
            saveItem.setFont(chinesePlain(12));
            saveItem.addActionListener(e -> saveImageWithDialog(saveParent, image));
            JPopupMenu popup = new JPopupMenu();
            popup.add(copyItem);
            popup.add(saveItem);
            imageLabel.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    maybeShow(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    maybeShow(e);
                }

                private void maybeShow(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        popup.show(e.getComponent(), e.getX(), e.getY());
                    }
                }
            });

            JPanel well = new JPanel(new BorderLayout());
            well.setOpaque(true);
            well.setBackground(Color.WHITE);
            well.setBorder(ClassicBevel.sunkenBorder(1));
            well.add(imageLabel, BorderLayout.CENTER);

            JPanel imageCenter = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
            imageCenter.setOpaque(false);
            imageCenter.add(well);
            panel.add(imageCenter, BorderLayout.NORTH);

            copyButton = new CandyButton(
                    IMAGE_PREVIEW_COPY, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
            copyButton.setName("image-preview-copy");
            copyButton.setFont(chinesePlain(12));
            CandyButton boundCopy = copyButton;
            copyButton.addActionListener(e -> {
                if (copyImageToClipboard(image)) {
                    boundCopy.setText(IMAGE_PREVIEW_COPIED);
                }
            });

            saveButton = new CandyButton(
                    IMAGE_PREVIEW_SAVE, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
            saveButton.setName("image-preview-save");
            saveButton.setFont(chinesePlain(12));
            saveButton.addActionListener(e -> saveImageWithDialog(saveParent, image));
        }

        CandyButton close = new CandyButton(
                IMAGE_PREVIEW_CLOSE, CandyButton.Variant.PRIMARY, CandyButton.Size.COMPACT);
        close.setName("image-preview-close");
        close.setFont(chinesePlain(12));
        close.addActionListener(e -> {
            if (onClose != null) {
                onClose.run();
            }
        });

        JPanel toolbar = new JPanel(new BorderLayout(8, 0));
        toolbar.setName(IMAGE_PREVIEW_TOOLBAR_NAME);
        toolbar.setOpaque(true);
        toolbar.setBackground(ClassicBevel.FACE);
        toolbar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(1, 0, 0, 0, ClassicBevel.LO),
                        BorderFactory.createMatteBorder(1, 0, 0, 0, Color.WHITE)),
                BorderFactory.createEmptyBorder(4, 6, 5, 6)));
        JPanel leading = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        leading.setOpaque(false);
        if (copyButton != null) {
            leading.add(copyButton);
        }
        if (saveButton != null) {
            leading.add(saveButton);
        }
        JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        trailing.setOpaque(false);
        trailing.add(close);
        toolbar.add(leading, BorderLayout.WEST);
        toolbar.add(trailing, BorderLayout.EAST);

        JPanel shell = new JPanel(new BorderLayout());
        shell.setOpaque(true);
        shell.setBackground(ClassicBevel.FACE);
        shell.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        shell.add(panel, BorderLayout.CENTER);
        shell.add(toolbar, BorderLayout.SOUTH);
        return new ImagePreviewUi(shell, toolbar, copyButton, saveButton, close);
    }

    static void installImagePreviewKeys(
            JComponent root, CandyButton copyButton, BufferedImage image, Runnable onClose) {
        root.registerKeyboardAction(
                e -> {
                    if (onClose != null) {
                        onClose.run();
                    }
                },
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        if (image != null && copyButton != null) {
            int mask = menuShortcutMask();
            root.registerKeyboardAction(
                    e -> {
                        if (copyImageToClipboard(image)) {
                            copyButton.setText(IMAGE_PREVIEW_COPIED);
                        }
                    },
                    KeyStroke.getKeyStroke(KeyEvent.VK_C, mask),
                    JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
    }

    private static int menuShortcutMask() {
        if (GraphicsEnvironment.isHeadless()) {
            return isMac() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
        }
        return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    }

    private static void layoutTree(Component component) {

        component.doLayout();
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                layoutTree(child);
            }
        }
    }

    private static Image fitForDisplay(BufferedImage image, int maxW, int maxH) {
        int w = image.getWidth();
        int h = image.getHeight();
        double ratio = Math.min(1.0, Math.min((double) maxW / w, (double) maxH / h));
        if (ratio >= 1.0) {
            return image;
        }
        return image.getScaledInstance(
                Math.max(1, (int) Math.round(w * ratio)),
                Math.max(1, (int) Math.round(h * ratio)),
                Image.SCALE_SMOOTH);
    }

    private static boolean copyImageToClipboard(BufferedImage image) {
        try {
            BufferedImage rgb = new BufferedImage(
                    image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = rgb.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
            g.drawImage(image, 0, 0, null);
            g.dispose();
            if (isMac() && MacImageClipboard.copyPng(rgb)) {
                return true;
            }
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new Transferable() {
                @Override
                public DataFlavor[] getTransferDataFlavors() {
                    return new DataFlavor[]{DataFlavor.imageFlavor};
                }

                @Override
                public boolean isDataFlavorSupported(DataFlavor flavor) {
                    return DataFlavor.imageFlavor.equals(flavor);
                }

                @Override
                public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                    if (!isDataFlavorSupported(flavor)) {
                        throw new UnsupportedFlavorException(flavor);
                    }
                    return rgb;
                }
            }, null);
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static void saveImageWithDialog(Component parent, BufferedImage image) {
        JFileChooser chooser = fileChooser();
        chooser.setDialogTitle("另存圖片");
        String stamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        chooser.setSelectedFile(new File("image-" + stamp + ".jpg"));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return;
        }
        File target = chooser.getSelectedFile();
        if (!target.getName().toLowerCase(Locale.ROOT).endsWith(".jpg")
                && !target.getName().toLowerCase(Locale.ROOT).endsWith(".jpeg")) {
            target = new File(target.getParentFile(), target.getName() + ".jpg");
        }
        if (target.exists()
                && showConfirm(parent, "檔案已存在，要覆蓋嗎？\n" + target.getName(), "另存圖片",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            if (!ImageIO.write(image, "jpg", target)) {
                showWarning(parent, "無法儲存圖片。", "另存圖片");
            }
        } catch (IOException ex) {
            showWarning(parent, "無法儲存圖片：" + ex.getMessage(), "另存圖片");
        }
    }

    public static int showConfirm(
            Component parent, String message, String title, int optionType, int messageType) {
        return JOptionPane.showConfirmDialog(
                parent, messageBody(message), title, optionType, messageType);
    }

    /**
     * 不擋住其他視窗。Mac 上模態對話框會把桌面寵物的計時器停住。
     */
    public static void showModelessMessage(Component parent, String message, String title) {
        JDialog dialog = modelessDialog(parent, title);
        JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        body.add(messageBody(message), BorderLayout.CENTER);
        CandyButton close = new CandyButton("關閉", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        close.setFont(chinesePlain(13));
        close.addActionListener(e -> dialog.dispose());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        actions.setOpaque(false);
        actions.add(close);
        body.add(actions, BorderLayout.SOUTH);
        NightTheme.apply(body);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setContentPane(body);
        dialog.pack();
        dialog.setLocationRelativeTo(ownerOf(parent));
        dialog.setVisible(true);
    }

    /** 兩個按鈕都不擋住其他視窗。關掉視窗與按第二個按鈕相同。 */
    public static void showModelessConfirm(
            Component parent, String message, String title,
            String yesText, String noText, Runnable onYes, Runnable onNo) {
        JDialog dialog = modelessDialog(parent, title);
        boolean[] answered = {false};
        Runnable no = () -> {
            if (answered[0]) {
                return;
            }
            answered[0] = true;
            dialog.dispose();
            if (onNo != null) {
                onNo.run();
            }
        };
        Runnable yes = () -> {
            if (answered[0]) {
                return;
            }
            answered[0] = true;
            dialog.dispose();
            if (onYes != null) {
                onYes.run();
            }
        };
        JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        body.add(messageBody(message), BorderLayout.CENTER);
        CandyButton accept = new CandyButton(
                yesText == null || yesText.isBlank() ? "確定" : yesText,
                CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        CandyButton decline = new CandyButton(
                noText == null || noText.isBlank() ? "取消" : noText,
                CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        accept.setFont(chinesePlain(13));
        decline.setFont(chinesePlain(13));
        accept.addActionListener(e -> yes.run());
        decline.addActionListener(e -> no.run());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        actions.add(decline);
        actions.add(accept);
        body.add(actions, BorderLayout.SOUTH);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                no.run();
            }
        });
        NightTheme.apply(body);
        dialog.setContentPane(body);
        dialog.pack();
        dialog.setLocationRelativeTo(ownerOf(parent));
        dialog.setVisible(true);
        dialog.toFront();
    }

    /** 選檔面板不佔住畫面執行緒，桌面寵物可以繼續動。 */
    public static void showModelessSave(
            Component parent, JFileChooser chooser, Consumer<File> onSave, Runnable onCancel) {
        JDialog dialog = modelessDialog(parent, chooser.getDialogTitle());
        boolean[] answered = {false};
        Runnable cancel = () -> {
            if (answered[0]) {
                return;
            }
            answered[0] = true;
            dialog.dispose();
            if (onCancel != null) {
                onCancel.run();
            }
        };
        chooser.addActionListener(e -> {
            if (answered[0]) {
                return;
            }
            if (JFileChooser.APPROVE_SELECTION.equals(e.getActionCommand())) {
                answered[0] = true;
                File file = chooser.getSelectedFile();
                dialog.dispose();
                if (onSave != null) {
                    onSave.accept(file);
                }
                return;
            }
            cancel.run();
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                cancel.run();
            }
        });
        dialog.setResizable(true);
        dialog.setContentPane(chooser);
        dialog.pack();
        dialog.setLocationRelativeTo(ownerOf(parent));
        dialog.setVisible(true);
    }

    private static JDialog modelessDialog(Component parent, String title) {
        JDialog dialog = new JDialog(ownerOf(parent), title == null ? "" : title, Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        dialog.setResizable(false);
        return dialog;
    }

    private static Window ownerOf(Component parent) {
        if (parent instanceof Window) {
            return (Window) parent;
        }
        return parent == null ? null : SwingUtilities.getWindowAncestor(parent);
    }

    /** 讓使用者點一個選項。關掉視窗時回傳 -1。 */
    public static int showChoice(Component parent, String message, String title, String[] options) {
        if (options == null || options.length == 0) {
            return -1;
        }
        // 選項是 JButton 元件時，JOptionPane 不會幫忙接點擊，要自己設定回傳值並關閉視窗。
        JOptionPane[] holder = new JOptionPane[1];
        Object[] buttons = new Object[options.length];
        for (int i = 0; i < options.length; i++) {
            JButton button = new JButton(options[i] == null ? "" : options[i]);
            button.setFont(chinesePlain(13));
            final Integer index = i;
            button.addActionListener(e -> holder[0].setValue(index));
            buttons[i] = button;
        }
        JOptionPane pane = new JOptionPane(
                messageBody(message),
                JOptionPane.QUESTION_MESSAGE,
                JOptionPane.DEFAULT_OPTION,
                null,
                buttons,
                buttons[0]);
        holder[0] = pane;
        javax.swing.JDialog dialog = pane.createDialog(parent, title);
        dialog.setVisible(true);
        dialog.dispose();
        Object value = pane.getValue();
        return value instanceof Integer ? (Integer) value : -1;
    }

    /**
     * macOS 原生選檔面板會把 Downloads 畫成「D wnlo ads」；改走 Metal，由 Swing 自己畫。
     */
    public static JFileChooser fileChooser() {
        JFileChooser chooser = createWithLightDefaults();
        if (isMac()) {
            applyFontTree(chooser, latinPlain(13));
        }
        if (rememberedOpenDirectory != null && rememberedOpenDirectory.isDirectory()) {
            chooser.setCurrentDirectory(rememberedOpenDirectory);
        }
        return chooser;
    }

    /**
     * 下次選檔從這個資料夾開始。空白、不存在或不是資料夾時清掉記憶。
     */
    public static void setRememberedOpenDirectory(String path) {
        if (path == null || path.isBlank()) {
            rememberedOpenDirectory = null;
            return;
        }
        File dir = new File(path.trim());
        rememberedOpenDirectory = dir.isDirectory() ? dir : null;
    }

    /** 選檔按確定後通知，用來寫進本機設定。傳 null 表示不再通知。 */
    public static void setOpenDirectoryListener(Consumer<Path> listener) {
        openDirectoryChosen = listener;
    }

    /**
     * 開啟選檔面板。按下確定後記住目前資料夾，下次 {@link #fileChooser()} 會從那裡開始。
     */
    public static int showOpenDialog(JFileChooser chooser, Component parent) {
        int result = chooser.showOpenDialog(parent);
        if (result == JFileChooser.APPROVE_OPTION) {
            rememberOpenDirectory(chooser.getCurrentDirectory());
        }
        return result;
    }

    static void rememberOpenDirectory(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        rememberedOpenDirectory = dir;
        Consumer<Path> listener = openDirectoryChosen;
        if (listener != null) {
            listener.accept(dir.toPath());
        }
    }

    /**
     * NightTheme 把 Label／List／ComboBox 前景設成淺色，Windows 原生選檔面板底色是白的，
     * 檔名、標籤就會變成白底白字。建立選檔面板的當下暫時換回淺色預設，建完再還原。
     */
    private static final String[] FILE_CHOOSER_METAL_ICON_KEYS = {
            "FileChooser.upFolderIcon",
            "FileChooser.homeFolderIcon",
            "FileChooser.newFolderIcon",
            "FileChooser.listViewIcon",
            "FileChooser.detailsViewIcon",
    };

    private static final String[] FILE_CHOOSER_TOOLBAR_TIPS = {
            "上一層", "家目錄", "新建資料夾", "清單", "詳細資料",
    };

    private static final Color FILE_CHOOSER_MENU_BG = new Color(250, 250, 250);
    private static final Color FILE_CHOOSER_MENU_FG = new Color(20, 20, 20);
    private static final Color FILE_CHOOSER_MENU_SELECTION_BG = new Color(51, 153, 255);
    private static final Color FILE_CHOOSER_MENU_SELECTION_FG = Color.WHITE;

    /**
     * Aqua 沒有 Metal 的 {@code FileChooser.*} 字串，詳細資料表頭、右鍵選單與大小單位會直接顯示原始 key。
     * 這裡補齊繁體中文，建立選檔面板的當下暫時放進 UIManager。
     */
    static String[][] fileChooserTexts() {
        return new String[][] {
                {"FileChooser.fileNameHeaderText", "名稱"},
                {"FileChooser.fileSizeHeaderText", "大小"},
                {"FileChooser.fileTypeHeaderText", "類型"},
                {"FileChooser.fileDateHeaderText", "修改日期"},
                {"FileChooser.fileAttrHeaderText", "屬性"},
                {"FileChooser.viewMenuLabelText", "檢視"},
                {"FileChooser.listViewActionLabelText", "清單"},
                {"FileChooser.detailsViewActionLabelText", "詳細資料"},
                {"FileChooser.refreshActionLabelText", "重新整理"},
                {"FileChooser.newFolderActionLabelText", "新建資料夾"},
                {"FileChooser.filesListAccessibleName", "檔案清單"},
                {"FileChooser.filesDetailsAccessibleName", "檔案詳細資料"},
                {"FileChooser.fileSizeKiloBytes", "{0} KB"},
                {"FileChooser.fileSizeMegaBytes", "{0} MB"},
                {"FileChooser.fileSizeGigaBytes", "{0} GB"},
                {"FileChooser.renameErrorTitleText", "重新命名檔案或資料夾時發生錯誤"},
                {"FileChooser.renameErrorText", "無法重新命名 {0}"},
                {"FileChooser.renameErrorFileExistsText", "無法重新命名 {0}：已有同名的檔案，請換一個名稱"},
        };
    }

    /** 把選檔面板的右鍵選單（含「檢視」子選單）先建出來並固定成淺底深字。 */
    static void prepareFileChooserPopupMenus(JFileChooser chooser) {
        for (Component component : flattenComponents(chooser)) {
            if (!(component instanceof JComponent)
                    || !component.getClass().getName().endsWith("FilePane")) {
                continue;
            }
            JPopupMenu popup = ((JComponent) component).getComponentPopupMenu();
            if (popup != null) {
                styleFileChooserPopupMenu(popup);
            }
        }
    }

    /**
     * 右鍵選單與子選單一律淺色底、深色字。換成 Basic UI 讓 Aqua 不再照全域深色主題畫，
     * 並在每次彈出前重新套色，避免之後被主題改回。
     */
    static void styleFileChooserPopupMenu(JPopupMenu popup) {
        if (popup == null) {
            return;
        }
        if (!(popup.getUI() instanceof BasicPopupMenuUI)) {
            popup.setUI(new BasicPopupMenuUI());
        }
        popup.setOpaque(true);
        popup.setBackground(FILE_CHOOSER_MENU_BG);
        popup.setForeground(FILE_CHOOSER_MENU_FG);
        popup.setBorder(javax.swing.BorderFactory.createLineBorder(new Color(160, 160, 160)));
        boolean hooked = Boolean.TRUE.equals(popup.getClientProperty("punch.fileChooserMenuStyled"));
        if (!hooked) {
            popup.putClientProperty("punch.fileChooserMenuStyled", Boolean.TRUE);
            popup.addPopupMenuListener(new PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                    paintFileChooserMenuColors(popup);
                }

                @Override
                public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                }

                @Override
                public void popupMenuCanceled(PopupMenuEvent e) {
                }
            });
        }
        for (Component child : popup.getComponents()) {
            styleFileChooserMenuComponent(child);
        }
    }

    private static void paintFileChooserMenuColors(JPopupMenu popup) {
        popup.setBackground(FILE_CHOOSER_MENU_BG);
        popup.setForeground(FILE_CHOOSER_MENU_FG);
        for (Component child : popup.getComponents()) {
            if (child instanceof JMenuItem) {
                JMenuItem item = (JMenuItem) child;
                item.setOpaque(true);
                item.setBackground(FILE_CHOOSER_MENU_BG);
                item.setForeground(FILE_CHOOSER_MENU_FG);
                if (item instanceof JMenu) {
                    paintFileChooserMenuColors(((JMenu) item).getPopupMenu());
                }
            } else if (child instanceof JSeparator) {
                child.setForeground(new Color(170, 170, 170));
            }
        }
    }

    private static void styleFileChooserMenuComponent(Component child) {
        if (child instanceof JMenu) {
            JMenu menu = (JMenu) child;
            menu.setUI(new BasicMenuUI());
            menu.setOpaque(true);
            menu.setBackground(FILE_CHOOSER_MENU_BG);
            menu.setForeground(FILE_CHOOSER_MENU_FG);
            styleFileChooserPopupMenu(menu.getPopupMenu());
        } else if (child instanceof JRadioButtonMenuItem) {
            JMenuItem item = (JMenuItem) child;
            item.setUI(new BasicRadioButtonMenuItemUI());
            colorFileChooserMenuItem(item);
        } else if (child instanceof JCheckBoxMenuItem) {
            JMenuItem item = (JMenuItem) child;
            item.setUI(new BasicCheckBoxMenuItemUI());
            colorFileChooserMenuItem(item);
        } else if (child instanceof JMenuItem) {
            JMenuItem item = (JMenuItem) child;
            item.setUI(new BasicMenuItemUI());
            colorFileChooserMenuItem(item);
        } else if (child instanceof JSeparator) {
            ((JSeparator) child).setUI(new BasicPopupMenuSeparatorUI());
            child.setForeground(new Color(170, 170, 170));
        }
    }

    private static void colorFileChooserMenuItem(JMenuItem item) {
        item.setOpaque(true);
        item.setBackground(FILE_CHOOSER_MENU_BG);
        item.setForeground(FILE_CHOOSER_MENU_FG);
    }

    /** 測試與診斷用：這個選單底下所有項目（含子選單）。 */
    static List<JMenuItem> fileChooserMenuItemsForTest(JPopupMenu popup) {
        List<JMenuItem> out = new ArrayList<>();
        for (MenuElement element : popup.getSubElements()) {
            Component c = element.getComponent();
            if (c instanceof JMenu) {
                out.add((JMenu) c);
                out.addAll(fileChooserMenuItemsForTest(((JMenu) c).getPopupMenu()));
            } else if (c instanceof JMenuItem) {
                out.add((JMenuItem) c);
            }
        }
        return out;
    }

    private static JFileChooser createWithLightDefaults() {
        Object[][] light = {
                {"Panel.background", new Color(240, 240, 240)},
                {"Label.foreground", Color.BLACK},
                {"CheckBox.foreground", Color.BLACK},
                {"Button.background", new Color(225, 225, 225)},
                {"Button.foreground", Color.BLACK},
                {"TextField.background", Color.WHITE},
                {"TextField.foreground", Color.BLACK},
                {"TextField.caretForeground", Color.BLACK},
                {"TextField.inactiveForeground", new Color(109, 109, 109)},
                {"ComboBox.background", Color.WHITE},
                {"ComboBox.foreground", Color.BLACK},
                {"ComboBox.selectionBackground", new Color(51, 153, 255)},
                {"ComboBox.selectionForeground", Color.WHITE},
                {"List.background", Color.WHITE},
                {"List.foreground", Color.BLACK},
                {"List.selectionBackground", new Color(51, 153, 255)},
                {"List.selectionForeground", Color.WHITE},
                {"Table.background", Color.WHITE},
                {"Table.foreground", Color.BLACK},
                {"Table.selectionBackground", new Color(51, 153, 255)},
                {"Table.selectionForeground", Color.WHITE},
                {"TableHeader.background", new Color(240, 240, 240)},
                {"TableHeader.foreground", Color.BLACK},
                {"ScrollPane.background", new Color(240, 240, 240)},
                {"Viewport.background", Color.WHITE},
                {"ToggleButton.foreground", Color.BLACK},
                {"ToolBar.foreground", Color.BLACK},
                {"PopupMenu.background", FILE_CHOOSER_MENU_BG},
                {"PopupMenu.foreground", FILE_CHOOSER_MENU_FG},
                {"Menu.background", FILE_CHOOSER_MENU_BG},
                {"Menu.foreground", FILE_CHOOSER_MENU_FG},
                {"Menu.selectionBackground", FILE_CHOOSER_MENU_SELECTION_BG},
                {"Menu.selectionForeground", FILE_CHOOSER_MENU_SELECTION_FG},
                {"MenuItem.background", FILE_CHOOSER_MENU_BG},
                {"MenuItem.foreground", FILE_CHOOSER_MENU_FG},
                {"MenuItem.selectionBackground", FILE_CHOOSER_MENU_SELECTION_BG},
                {"MenuItem.selectionForeground", FILE_CHOOSER_MENU_SELECTION_FG},
                {"MenuItem.acceleratorForeground", new Color(90, 90, 90)},
                {"MenuItem.acceleratorSelectionForeground", FILE_CHOOSER_MENU_SELECTION_FG},
                {"RadioButtonMenuItem.background", FILE_CHOOSER_MENU_BG},
                {"RadioButtonMenuItem.foreground", FILE_CHOOSER_MENU_FG},
                {"RadioButtonMenuItem.selectionBackground", FILE_CHOOSER_MENU_SELECTION_BG},
                {"RadioButtonMenuItem.selectionForeground", FILE_CHOOSER_MENU_SELECTION_FG},
                {"CheckBoxMenuItem.background", FILE_CHOOSER_MENU_BG},
                {"CheckBoxMenuItem.foreground", FILE_CHOOSER_MENU_FG},
                {"CheckBoxMenuItem.selectionBackground", FILE_CHOOSER_MENU_SELECTION_BG},
                {"CheckBoxMenuItem.selectionForeground", FILE_CHOOSER_MENU_SELECTION_FG},
                {"Separator.foreground", new Color(170, 170, 170)},
        };
        Object[] saved = new Object[light.length];
        for (int i = 0; i < light.length; i++) {
            String key = (String) light[i][0];
            saved[i] = UIManager.get(key);
            UIManager.put(key, light[i][1]);
        }
        Object[] savedMetalIcons = null;
        if (isMac()) {
            MetalLookAndFeel metal = new MetalLookAndFeel();
            javax.swing.UIDefaults metalDefaults = metal.getDefaults();
            savedMetalIcons = new Object[FILE_CHOOSER_METAL_ICON_KEYS.length];
            for (int i = 0; i < FILE_CHOOSER_METAL_ICON_KEYS.length; i++) {
                String key = FILE_CHOOSER_METAL_ICON_KEYS[i];
                savedMetalIcons[i] = UIManager.get(key);
                Object icon = metalDefaults.get(key);
                if (icon != null) {
                    UIManager.put(key, icon);
                }
            }
        }
        String[][] texts = fileChooserTexts();
        Object[] savedTexts = new Object[texts.length];
        for (int i = 0; i < texts.length; i++) {
            savedTexts[i] = UIManager.get(texts[i][0]);
            UIManager.put(texts[i][0], texts[i][1]);
        }
        try {
            JFileChooser chooser = isMac() ? new SwingFileChooser() : new JFileChooser();
            finishFileChooserUi(chooser);
            // 右鍵選單是點擊當下才建立；趁淺色預設還在時先建好並上色，之後不會被深色主題洗成空白。
            prepareFileChooserPopupMenus(chooser);
            return chooser;
        } finally {
            for (int i = 0; i < texts.length; i++) {
                UIManager.put(texts[i][0], savedTexts[i]);
            }
            for (int i = 0; i < light.length; i++) {
                UIManager.put((String) light[i][0], saved[i]);
            }
            if (savedMetalIcons != null) {
                for (int i = 0; i < FILE_CHOOSER_METAL_ICON_KEYS.length; i++) {
                    UIManager.put(FILE_CHOOSER_METAL_ICON_KEYS[i], savedMetalIcons[i]);
                }
            }
        }
    }

    private static void finishFileChooserUi(JFileChooser chooser) {
        applyFileChooserDetailsView(chooser);
        if (isMac()) {
            applyFileChooserToolbarTooltips(chooser);
            styleFileChooserDialogButtons(chooser);
        }
    }

    private static void applyFileChooserDetailsView(JFileChooser chooser) {
        Action details = chooser.getActionMap().get("viewTypeDetails");
        if (details != null && details.isEnabled()) {
            details.actionPerformed(new ActionEvent(chooser, ActionEvent.ACTION_PERFORMED, "viewTypeDetails"));
        }
    }

    private static void applyFileChooserToolbarTooltips(JFileChooser chooser) {
        List<JButton> buttons = new ArrayList<>();
        collectToolbarButtons(chooser, buttons);
        for (int i = 0; i < buttons.size() && i < FILE_CHOOSER_TOOLBAR_TIPS.length; i++) {
            buttons.get(i).setToolTipText(FILE_CHOOSER_TOOLBAR_TIPS[i]);
        }
    }

    private static void collectToolbarButtons(Component component, List<JButton> buttons) {
        if (component instanceof JToolBar) {
            for (Component child : ((JToolBar) component).getComponents()) {
                if (child instanceof JButton) {
                    buttons.add((JButton) child);
                }
            }
            return;
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                collectToolbarButtons(child, buttons);
            }
        }
    }

    private static void styleFileChooserDialogButtons(JFileChooser chooser) {
        Color lightButton = new Color(225, 225, 225);
        for (Component component : flattenComponents(chooser)) {
            if (!(component instanceof JButton)) {
                continue;
            }
            JButton button = (JButton) component;
            String label = button.getText() == null ? "" : button.getText();
            if (!isFileChooserApprovalLabel(label)) {
                continue;
            }
            button.setUI(new MetalButtonUI());
            button.setOpaque(true);
            button.setBackground(lightButton);
            button.setForeground(Color.BLACK);
        }
    }

    private static boolean isFileChooserApprovalLabel(String label) {
        return "開啟".equals(label) || "打開".equals(label) || "取消".equals(label)
                || "Open".equalsIgnoreCase(label) || "Cancel".equalsIgnoreCase(label);
    }

    static Integer fileChooserViewTypeForTest(JFileChooser chooser) {
        for (Component component : flattenComponents(chooser)) {
            if (!component.getClass().getName().endsWith("FilePane")) {
                continue;
            }
            try {
                Method method = component.getClass().getMethod("getViewType");
                Object value = method.invoke(component);
                if (value instanceof Integer) {
                    return (Integer) value;
                }
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }
        return null;
    }

    private static List<Component> flattenComponents(Component root) {
        List<Component> list = new ArrayList<>();
        list.add(root);
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                list.addAll(flattenComponents(child));
            }
        }
        return list;
    }

    /** JComponent.setUI 是 protected，只能從子類呼叫。 */
    private static final class SwingFileChooser extends JFileChooser {
        @Override
        public void updateUI() {
            setUI(new MetalFileChooserUI(this));
        }
    }

    static JPanel buildCopyablePanel(String message) {
        return buildCopyablePanel(message, message);
    }

    static JPanel buildCopyablePanel(String message, String copyText) {
        String text = message == null ? "" : message;
        String clipboardText = copyText == null ? "" : copyText;
        JTextArea area = new JTextArea(text);
        area.setFont(chinesePlain(13));
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        area.setCaretPosition(0);

        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        UiScrollSpeed.tune(scroll);
        int height = Math.min(280, Math.max(96, 24 + text.length() / 3));
        scroll.setPreferredSize(new Dimension(420, height));
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);

        JButton copyButton = new JButton("複製文字");
        copyButton.setFont(chinesePlain(12));
        copyButton.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(clipboardText), null);
            copyButton.setText("已複製");
        });

        JLabel hint = new JLabel("可直接選取文字，或按「複製文字」");
        hint.setFont(chinesePlain(11));
        hint.setForeground(new Color(100, 116, 139));

        JPanel south = new JPanel();
        south.setOpaque(false);
        south.setLayout(new BoxLayout(south, BoxLayout.X_AXIS));
        south.add(hint);
        south.add(Box.createHorizontalGlue());
        south.add(copyButton);

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setOpaque(false);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(south, BorderLayout.SOUTH);
        return panel;
    }

    /**
     * 純文字訊息。macOS Aqua 把 JOptionPane 的 HTML（CSS font-family）拿去畫時，
     * 會漏掉一部分英數，例如「IDE」「jar」和路徑裡的字母，版號也會整段空白。
     */
    static JTextArea messageBody(String message) {
        JTextArea area = new JTextArea(message == null ? "" : message);
        area.setFont(chinesePlain(13));
        area.setEditable(false);
        area.setOpaque(false);
        area.setFocusable(false);
        area.setRequestFocusEnabled(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(BorderFactory.createEmptyBorder());
        area.setSize(MESSAGE_WIDTH, Short.MAX_VALUE);
        int height = Math.max(area.getFontMetrics(area.getFont()).getHeight(), area.getPreferredSize().height);
        area.setPreferredSize(new Dimension(MESSAGE_WIDTH, height));
        return area;
    }

    private static void applyFontTree(Component component, Font font) {
        component.setFont(font);
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                applyFontTree(child, font);
            }
        }
    }

}
