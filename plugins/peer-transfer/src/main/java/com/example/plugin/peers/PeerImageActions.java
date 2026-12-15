package com.example.plugin.peers;

import com.example.ui.MacImageClipboard;
import com.example.ui.UiFonts;


import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Component;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * #1283 聊天室圖片縮圖的滑鼠行為：左鍵才開大圖預覽；右鍵（或 macOS 的 popup trigger）
 * 改跳「複製圖片／另存圖片…」選單，不會誤開預覽視窗。
 */
final class PeerImageActions {

    private PeerImageActions() {
    }

    /** 只有「純左鍵」的單擊才開預覽；右鍵與 popup trigger（含 macOS Ctrl+點擊）都不算。 */
    static boolean opensPreview(MouseEvent e) {
        return e != null && SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger()
                && !e.isControlDown() && e.getClickCount() == 1;
    }

    static boolean showsMenu(MouseEvent e) {
        return e != null && (e.isPopupTrigger() || SwingUtilities.isRightMouseButton(e));
    }

    /** 掛在縮圖上：左鍵開預覽、右鍵跳選單。 */
    static void attach(JComponent thumb, String encoded, Consumer<BufferedImage> viewer) {
        thumb.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeMenu(e);
            }

            private void maybeMenu(MouseEvent e) {
                if (showsMenu(e)) {
                    createMenu(encoded, thumb).show(e.getComponent(), e.getX(), e.getY());
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (viewer != null && opensPreview(e)) {
                    BufferedImage full = PeerImage.decode(encoded);
                    if (full != null) {
                        viewer.accept(full);
                    }
                }
            }
        });
    }

    static JPopupMenu createMenu(String encoded, Component parent) {
        JPopupMenu menu = ChatMenuStyle.popup();
        JMenuItem copy = ChatMenuStyle.item("複製圖片");
        copy.addActionListener(e -> copyImage(PeerImage.decode(encoded)));
        JMenuItem save = ChatMenuStyle.item("另存圖片…");
        save.addActionListener(e -> saveImage(PeerImage.decode(encoded), parent));
        menu.add(copy);
        menu.add(save);
        menu.putClientProperty("punchclock.copyImage", copy);
        menu.putClientProperty("punchclock.saveImage", save);
        return menu;
    }

    static boolean copyImage(BufferedImage image) {
        if (image == null) {
            return false;
        }
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("mac") && MacImageClipboard.copyPng(image)) {
            return true;
        }
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new ImageTransferable(image), null);
            return true;
        } catch (IllegalStateException | java.awt.HeadlessException ex) {
            return false;
        }
    }

    private static void saveImage(BufferedImage image, Component parent) {
        if (image == null) {
            return;
        }
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setDialogTitle("另存圖片");
        chooser.setFileFilter(new FileNameExtensionFilter("PNG 圖片", "png"));
        chooser.setSelectedFile(new File("image.png"));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        if (!target.getName().toLowerCase().endsWith(".png")) {
            target = new File(target.getParentFile(), target.getName() + ".png");
        }
        try {
            if (!ImageIO.write(image, "png", target)) {
                throw new IOException("no png writer");
            }
        } catch (IOException ex) {
            UiFonts.showMessage(parent, "存檔失敗：" + ex.getMessage(), "另存圖片", JOptionPane.WARNING_MESSAGE);
        }
    }

    private static final class ImageTransferable implements Transferable {
        private final Image image;

        ImageTransferable(Image image) {
            this.image = image;
        }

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
            return image;
        }
    }
}
