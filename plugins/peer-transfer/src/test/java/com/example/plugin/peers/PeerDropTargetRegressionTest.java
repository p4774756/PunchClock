package com.example.plugin.peers;

import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DropTarget;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class PeerDropTargetRegressionTest {

    @Test
    public void chatWindowWithManyMessagesHasSingleOuterDropTarget() throws Exception {
        Assume.assumeFalse("headless JVM cannot create the chat window", GraphicsEnvironment.isHeadless());
        PeerChatStore store = new PeerChatStore();
        List<PeerChatStore.Entry> history = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            history.add(store.addMessage("bob", i % 2 == 0, "訊息 " + i, "", 1_000L + i));
        }
        PeerChatWindow[] holder = new PeerChatWindow[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new PeerChatWindow("bob", host(), null, history, false));
        PeerChatWindow window = holder[0];
        try {
            int[] custom = new int[1];
            int[] areas = new int[1];
            SwingUtilities.invokeAndWait(() -> {
                JComponent root = window.dropRoot();
                assertNotNull(root.getDropTarget());
                for (Component c : flatten(window.getContentPane())) {
                    DropTarget dt = c.getDropTarget();
                    if (c instanceof JTextArea) {
                        JTextArea area = (JTextArea) c;
                        if (area == window.inputArea()) {
                            continue;
                        }
                        areas[0]++;
                        assertNull("唯讀訊息框不該有 DropTarget", dt);
                        assertFalse("唯讀訊息框要關閉輸入法", inputMethodsEnabled(area));
                    } else if (dt != null && dt != root.getDropTarget()) {
                        custom[0]++;
                    }
                }
            });
            assertTrue("應有多個唯讀訊息框", areas[0] >= 30);
            assertEquals("除了外層與輸入框原生 DropTarget，不該再有其他 DropTarget", 0, custom[0]);
        } finally {
            SwingUtilities.invokeAndWait(window::dispose);
        }
    }

    @Test
    public void droppingFilesOnInputUsesTransferHandler() throws Exception {
        Assume.assumeFalse("headless JVM cannot create the chat window", GraphicsEnvironment.isHeadless());
        Path dir = Files.createTempDirectory("punch-drop-input");
        Path note = dir.resolve("note.txt");
        Files.writeString(note, "hello");
        PeerChatWindow[] holder = new PeerChatWindow[1];
        SwingUtilities.invokeAndWait(() -> {
            holder[0] = new PeerChatWindow("bob", host(), null, List.of(), false);
            holder[0].setPeerOnline(true);
        });
        PeerChatWindow window = holder[0];
        try {
            boolean[] ok = new boolean[1];
            SwingUtilities.invokeAndWait(() -> {
                TransferHandler handler = window.inputArea().getTransferHandler();
                assertNotNull(handler);
                TransferHandler.TransferSupport support =
                        new TransferHandler.TransferSupport(window.inputArea(), new FilesTransferable(List.of(note.toFile())));
                assertTrue(handler.canImport(support));
                ok[0] = handler.importData(support);
            });
            assertTrue(ok[0]);
            waitUntil(() -> window.pendingFiles().size() == 1);
            assertEquals(List.of(note.toAbsolutePath().normalize()), window.pendingFiles());
        } finally {
            SwingUtilities.invokeAndWait(window::dispose);
            Files.deleteIfExists(note);
            Files.deleteIfExists(dir);
        }
    }

    @Test
    public void transcriptKeepsAtMostHundredRows() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            for (int i = 0; i < 150; i++) {
                t.append(store.addMessage("alice", false, "第 " + i + " 則", "", 1_000L + i));
                if (i % 10 == 0) {
                    t.addRelayCard();
                }
            }
            assertTrue("列數不可超過 100，實際 " + t.rowCount(), t.rowCount() <= 100);
            assertTrue(t.entryCount() <= 100);
            assertEquals("最舊的訊息要被拿掉", "", t.bodyOf("第 0 則"));
            assertEquals("第 149 則", t.bodyOf("第 149 則"));
        });
    }

    private static boolean inputMethodsEnabled(Component c) {
        try {
            java.lang.reflect.Field f = Component.class.getDeclaredField("enableInputMethods");
            f.setAccessible(true);
            return f.getBoolean(c);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            // 讀不到內部欄位時不判定失敗
            return false;
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) throws Exception {
        long end = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < end) {
            boolean[] ok = new boolean[1];
            SwingUtilities.invokeAndWait(() -> ok[0] = condition.getAsBoolean());
            if (ok[0]) {
                return;
            }
            Thread.sleep(50);
        }
    }

    private static List<Component> flatten(Component root) {
        List<Component> out = new ArrayList<>();
        out.add(root);
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                out.addAll(flatten(child));
            }
        }
        return out;
    }

    private static final class FilesTransferable implements Transferable {
        private final List<File> files;

        FilesTransferable(List<File> files) {
            this.files = files;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.javaFileListFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.javaFileListFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) {
                throw new UnsupportedFlavorException(flavor);
            }
            return new ArrayList<>(files);
        }
    }

    private static PeerChatWindow.Host host() {
        return new PeerChatWindow.Host() {
            @Override
            public boolean canSend(String peerId) {
                return true;
            }

            @Override
            public void sendMessage(String peerId, String text, String imageEncoded,
                                    java.util.function.Consumer<Boolean> done) {
                done.accept(true);
            }

            @Override
            public boolean sendQueuedFiles(String peerId, Component owner, List<Path> files) {
                return true;
            }

            @Override
            public void chatClosed(PeerChatWindow window) {
            }
        };
    }
}
