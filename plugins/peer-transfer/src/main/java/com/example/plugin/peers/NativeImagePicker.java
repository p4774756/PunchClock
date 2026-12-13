package com.example.plugin.peers;

import com.example.ui.UiFonts;

import java.awt.Dialog;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.io.FilenameFilter;
import java.util.Locale;

/**
 * 選圖片（大頭照）改走系統原生選檔視窗（{@link FileDialog}）：
 * macOS Finder、Windows 檔案總管本身就有縮圖預覽，也不會再出現 Swing 選檔面板的
 * {@code FileChooser.fileNameHeaderText} 表頭 key。
 */
final class NativeImagePicker {

    /** 可選的圖片副檔名（小寫、不含點）。 */
    static final String[] EXTENSIONS = {"jpg", "jpeg", "png", "gif", "webp"};

    /** 測試可換掉真正的原生視窗。 */
    interface Opener {
        /** 顯示視窗並回傳選到的檔案；取消回傳 null。 */
        File open(Window owner, String title, File startDirectory, FilenameFilter filter);
    }

    private static Opener opener = NativeImagePicker::openNative;

    private NativeImagePicker() {
    }

    static boolean accepts(String fileName) {
        if (fileName == null) {
            return false;
        }
        String name = fileName.toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return false;
        }
        String ext = name.substring(dot + 1);
        for (String allowed : EXTENSIONS) {
            if (allowed.equals(ext)) {
                return true;
            }
        }
        return false;
    }

    static FilenameFilter filter() {
        return (dir, name) -> accepts(name);
    }

    static void setOpenerForTests(Opener replacement) {
        opener = replacement == null ? NativeImagePicker::openNative : replacement;
    }

    /** 取消、或沒有圖形環境（無頭模式）時回傳 null。 */
    static File pick(Window owner, String title, File startDirectory) {
        return opener.open(owner, title, startDirectory, filter());
    }

    private static File openNative(Window owner, String title, File startDirectory, FilenameFilter filter) {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        FileDialog dialog = create(owner, title, startDirectory, filter);
        dialog.setVisible(true);
        String file = dialog.getFile();
        String dir = dialog.getDirectory();
        if (file == null || dir == null) {
            return null;
        }
        File picked = new File(dir, file);
        UiFonts.setRememberedOpenDirectory(dir);
        return picked;
    }

    /** 建立原生選檔視窗（尚未顯示）；owner 不是 Frame／Dialog 時掛在無 owner 的視窗上。 */
    static FileDialog create(Window owner, String title, File startDirectory, FilenameFilter filter) {
        FileDialog dialog;
        if (owner instanceof Frame) {
            dialog = new FileDialog((Frame) owner, title, FileDialog.LOAD);
        } else if (owner instanceof Dialog) {
            dialog = new FileDialog((Dialog) owner, title, FileDialog.LOAD);
        } else {
            dialog = new FileDialog((Frame) null, title, FileDialog.LOAD);
        }
        dialog.setFilenameFilter(filter);
        dialog.setMultipleMode(false);
        if (startDirectory != null && startDirectory.isDirectory()) {
            dialog.setDirectory(startDirectory.getAbsolutePath());
        }
        return dialog;
    }
}
