package com.example.service;

import java.io.File;
import java.nio.file.Path;
import java.util.Optional;

/**
 * 私房相簿「選擇…」資料夾選擇器的純邏輯：起始目錄與套用結果，不開啟真正的對話框。
 * 不負責建立或寫入任何資料夾。
 */
public final class PrivateAlbumFolderPicker {

    private PrivateAlbumFolderPicker() {
    }

    /**
     * 選擇器應從這個目錄開始：目前欄位路徑，空白則為預設 {@code ~/.sklbaby/album/}。
     * 目錄不存在時仍回傳該路徑，由檔案選擇器自行往上層找既有目錄，不會建立資料夾。
     */
    public static File startDirectory(String configuredPath) {
        Path resolved = PrivateAlbumPaths.resolveDirectory(configuredPath);
        return resolved.toFile();
    }

    /**
     * 使用者按確定且選到檔案／資料夾時，回傳要寫進「相簿資料夾」欄位的絕對路徑；
     * 取消、或沒有選到項目時回傳 empty，呼叫端不得改動既有設定。
     * 若選到的是檔案，改用其所在目錄。
     */
    public static Optional<String> approvedPath(boolean approved, File selected) {
        if (!approved || selected == null) {
            return Optional.empty();
        }
        File directory = selected.isFile() ? selected.getParentFile() : selected;
        if (directory == null) {
            return Optional.empty();
        }
        return Optional.of(directory.getAbsolutePath());
    }
}
