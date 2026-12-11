package com.example.plugin.diablo1;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 下載可合法免費取得的遊戲資料：網址依序嘗試，大小與 sha256 都對才留下。已經下載過且正確就不重抓。 */
final class FreeDataDownloader {

    private FreeDataDownloader() {
    }

    static Path target(Path gameHome, FreeData data) {
        return gameHome.resolve("data").resolve(data.fileName);
    }

    static boolean valid(Path file, FreeData data) throws IOException {
        return Files.isRegularFile(file) && Files.size(file) == data.size
                && data.sha256.equalsIgnoreCase(SaveBundle.sha256(file));
    }

    static Path download(Path gameHome, FreeData data, Net net, Net.Progress progress) throws IOException {
        return download(gameHome, data, net, progress, DownloadCancel.NONE);
    }

    /**
     * 可取消的下載（#1736）：取消時刪掉 {@code .download} 暫存檔並丟 {@link DownloadCancel.Cancelled}，
     * 不會再改試下一個備援網址。
     */
    static Path download(Path gameHome, FreeData data, Net net, Net.Progress progress, DownloadCancel cancel)
            throws IOException {
        Path target = target(gameHome, data);
        if (valid(target, data)) {
            return target;
        }
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(data.fileName + ".download");
        IOException last = null;
        for (String url : data.urls) {
            cancel.check();
            try {
                net.download(url, tmp, progress, cancel);
                cancel.check();
                if (!valid(tmp, data)) {
                    throw new IOException("下載的檔案內容不符（大小或校驗碼不對）");
                }
                Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return target;
            } catch (IOException e) {
                if (cancel.isCancelled() || e instanceof DownloadCancel.Cancelled) {
                    throw e instanceof DownloadCancel.Cancelled ? e : new DownloadCancel.Cancelled();
                }
                last = e;
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
        throw last == null ? new IOException("沒有可用的下載網址") : last;
    }
}
