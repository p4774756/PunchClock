package com.example.ui;

import javax.imageio.ImageIO;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

/**
 * macOS 圖片剪貼簿。JDK 的 imageFlavor 會把同一份 TIFF 同時標成 public.png／public.jpeg，
 * 其他 App 依標籤當 PNG 解析就報「格式不支援」。這裡改用 ImageIO 編真正的 PNG，
 * 再交給系統 osascript 以 «class PNGf» 寫入。
 *
 * <p>在 EDT 上呼叫時不會等 osascript（最多 5 秒），改丟到背景執行緒；osascript 失敗時由背景改寫 Java 剪貼簿。
 * 不在 EDT 上呼叫時維持原本同步行為，失敗回 false 讓呼叫端自己改走 Java 剪貼簿。</p>
 */
public final class MacImageClipboard {

    private static final long TIMEOUT_MS = 5000;

    private static final Executor BACKGROUND = command -> {
        Thread thread = new Thread(command, "mac-image-clipboard");
        thread.setDaemon(true);
        thread.start();
    };

    private static volatile Executor backgroundForTests;

    private MacImageClipboard() {
    }

    /**
     * @return 寫入成功；失敗時呼叫端改走 Java 剪貼簿。在 EDT 上呼叫時只代表已排入背景處理（回 true），
     *         結果稍後才出來，失敗會自動改寫 Java 剪貼簿。
     */
    public static boolean copyPng(BufferedImage image) {
        if (image == null) {
            return false;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            BufferedImage rgb = image;
            Executor executor = backgroundForTests != null ? backgroundForTests : BACKGROUND;
            executor.execute(() -> {
                if (!writeWithOsascript(rgb)) {
                    fallbackToJavaClipboard(rgb);
                }
            });
            return true;
        }
        return writeWithOsascript(image);
    }

    static void setBackgroundExecutorForTests(Executor executor) {
        backgroundForTests = executor;
    }

    private static boolean writeWithOsascript(BufferedImage image) {
        Path png = null;
        try {
            png = Files.createTempFile("punchclock-clip-", ".png");
            if (!ImageIO.write(image, "png", png.toFile())) {
                return false;
            }
            Process process = new ProcessBuilder(command(png))
                    .redirectErrorStream(true)
                    .start();
            process.getOutputStream().close();
            if (!process.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException ex) {
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (png != null) {
                try {
                    Files.deleteIfExists(png);
                } catch (IOException ignored) {
                    // 暫存檔留在系統 temp，下次開機清掉即可。
                }
            }
        }
    }

    /** osascript 失敗時的備援：與呼叫端原本的 Java 剪貼簿寫法相同。 */
    private static void fallbackToJavaClipboard(BufferedImage image) {
        try {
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
                    return image;
                }
            }, null);
        } catch (RuntimeException ignored) {
            // 剪貼簿被其他程式佔用等情況，放棄即可。
        }
    }

    /** 路徑走 argv 傳入，不拼進 AppleScript 字串，避免引號問題。 */
    static List<String> command(Path png) {
        return Arrays.asList(
                "osascript",
                "-e", "on run argv",
                "-e", "set the clipboard to (read (POSIX file (item 1 of argv)) as «class PNGf»)",
                "-e", "end run",
                png.toAbsolutePath().toString());
    }
}
