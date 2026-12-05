package com.example.plugin.peers;

import com.example.PeerFileRules;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.EnumSet;
import java.util.List;

/**
 * 傳檔挑選視窗（好友與傳檔外掛裡的 FileTransferDialog）與主程式之間交換的資料（#1368）：
 * 好友清單、挑好的結果，以及「哪些檔案不能傳」的規則（聊天視窗拖檔也用）。
 */
public final class TransferPick {

    private TransferPick() {
    }

    /** 不能加入清單時回傳原因，可以加入時回傳 null。 */
    public static String rejection(Path path) {
        if (path == null) {
            return "沒有檔案";
        }
        if (!Files.exists(path)) {
            return "找不到檔案";
        }
        try {
            if (Files.isDirectory(path)) {
                try {
                    long total = folderContentBytes(path);
                    if (total > PeerFileRules.MAX_BYTES) {
                        return "資料夾內容不可超過 " + PeerFileRules.MAX_SIZE_LABEL;
                    }
                } catch (IOException ex) {
                    return "無法讀取資料夾";
                }
                return null;
            }
            if (!Files.isRegularFile(path)) {
                return "無法傳送這個項目";
            }
            long size = Files.size(path);
            if (size <= 0) {
                return "檔案是空的";
            }
            if (size > PeerFileRules.MAX_BYTES) {
                return "檔案不可超過 " + PeerFileRules.MAX_SIZE_LABEL;
            }
            return null;
        } catch (IOException ex) {
            return "無法讀取檔案";
        }
    }

    /** 資料夾內一般檔案大小加總（不含符號連結）。 */
    public static long folderContentBytes(Path root) throws IOException {
        if (root == null || !Files.isDirectory(root)) {
            return 0L;
        }
        final long[] total = {0L};
        Files.walkFileTree(root.toAbsolutePath().normalize(), EnumSet.noneOf(FileVisitOption.class), 32,
                new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        if (file == null || Files.isSymbolicLink(file)
                                || attrs == null || !attrs.isRegularFile()) {
                            return FileVisitResult.CONTINUE;
                        }
                        total[0] += attrs.size();
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        return FileVisitResult.CONTINUE;
                    }
                });
        return total[0];
    }

    /** 呼叫端傳入的一位真實好友，不在這裡補假資料。 */
    public static final class Friend {
        public final String clientId;
        public final boolean online;
        public final String appVersion;
        public final String avatarEncoded;

        public Friend(String clientId, boolean online, String appVersion, String avatarEncoded) {
            this.clientId = clientId == null ? "" : clientId.trim();
            this.online = online;
            this.appVersion = appVersion == null ? "" : appVersion.trim();
            this.avatarEncoded = avatarEncoded == null ? "" : avatarEncoded.trim();
        }
    }

    /** 使用者按傳送後的結果。取消時不會產生。 */
    public static final class Result {
        private final List<String> clientIds;
        private final List<Path> files;
        private final String note;

        public Result(List<String> clientIds, List<Path> files, String note) {
            this.clientIds = List.copyOf(clientIds);
            this.files = List.copyOf(files);
            this.note = note == null ? "" : note;
        }

        /** 收件人，依勾選順序，至少一位。 */
        public List<String> clientIds() {
            return clientIds;
        }

        public List<Path> files() {
            return files;
        }

        /** 選填訊息。空白表示不要另傳訊息。 */
        public String note() {
            return note;
        }
    }
}
