package com.example;

import com.example.service.HomeIllustrationLibrary;
import com.example.ui.HomeIllustrationGalleryPanel;
import com.example.ui.hud.AnimeShell;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * #1368 首頁插圖：設定頁的伺服器圖庫（勾選下載／取消刪除）＋首頁輪播。
 * 所有網路與檔案動作都在單一背景執行緒；不跳視窗、不出聲，狀態只顯示在設定頁與日誌。
 */
final class AppHomeIllustrationUi {

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final HomeIllustrationLibrary library;
    private final Supplier<String> serverBase;
    private final Supplier<Boolean> trustAllSsl;
    private final Consumer<String> log;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "home-illustrations");
        t.setDaemon(true);
        return t;
    });
    private HomeIllustrationGalleryPanel panel;
    private AnimeShell shell;
    private boolean rotateRandom;
    private boolean galleryLoaded;
    /** 測試可替換。 */
    HomeIllustrationLibrary.Fetcher fetcherOverride;

    AppHomeIllustrationUi(HomeIllustrationLibrary library, Supplier<String> serverBase,
            Supplier<Boolean> trustAllSsl, Consumer<String> log) {
        this.library = library;
        this.serverBase = serverBase;
        this.trustAllSsl = trustAllSsl;
        this.log = log == null ? s -> { } : log;
    }

    HomeIllustrationLibrary library() {
        return library;
    }

    /** 綁定設定頁的圖庫面板；第一次顯示時才連伺服器（{@link #refreshGallery()}）。 */
    void bindPanel(HomeIllustrationGalleryPanel galleryPanel) {
        panel = galleryPanel;
        if (panel == null) {
            return;
        }
        panel.setOnRefresh(this::refreshGallery);
        panel.setOnToggle(this::onToggle);
        panel.addHierarchyListener(e -> {
            if (!galleryLoaded && panel.isShowing()) {
                galleryLoaded = true;
                refreshGallery();
            }
        });
        showLocal();
    }

    /** #1621 lastId 是設定檔記住的上次那張；不在圖庫時首頁顯示第一張。 */
    void bindShell(AnimeShell homeShell, String lastId, boolean random) {
        shell = homeShell;
        rotateRandom = random;
        if (shell != null) {
            shell.setPreferredHomeIllustration(lastId);
        }
        pushToShell();
    }

    /** 讀回設定檔後套用：上次那張與「換圖」是否隨機（不再有定時自動換圖，#1621）。 */
    void applyDisplay(String lastId, boolean random) {
        rotateRandom = random;
        if (shell != null) {
            shell.setPreferredHomeIllustration(lastId);
        }
        pushToShell();
    }

    /** 舊版升級：以前內建的四張標成要下載，在背景安靜補下載（只做一次；失敗下次啟動再試）。 */
    void startupSync(boolean existingUser) {
        library.migrateFromBuiltIn(existingUser);
        if (library.pending().isEmpty()) {
            return;
        }
        String base = base();
        HomeIllustrationLibrary.Fetcher fetcher = fetcher();
        worker.submit(() -> {
            int n = library.downloadPending(base, fetcher, log);
            if (n > 0) {
                SwingUtilities.invokeLater(() -> {
                    pushToShell();
                    showLocal();
                });
            }
        });
    }

    void refreshGallery() {
        if (panel == null) {
            return;
        }
        panel.setBusy(true);
        panel.setStatus("讀取圖庫中…");
        String base = base();
        HomeIllustrationLibrary.Fetcher fetcher = fetcher();
        worker.submit(() -> {
            List<HomeIllustrationLibrary.Entry> entries;
            String status;
            try {
                entries = library.fetchManifest(base, fetcher);
                status = "圖庫 " + entries.size() + " 張・已下載 " + library.downloaded().size()
                        + " 張・" + LocalTime.now().format(HM) + " 更新";
            } catch (IOException | RuntimeException e) {
                entries = library.cachedManifest();
                status = "暫時連不到圖庫，顯示上次的清單";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            List<HomeIllustrationLibrary.Entry> shown = merged(entries);
            String finalStatus = status;
            SwingUtilities.invokeLater(() -> {
                panel.showEntries(shown, downloadedIds());
                panel.setStatus(finalStatus);
                panel.setBusy(false);
            });
            loadThumbnails(shown, fetcher);
        });
    }

    private void onToggle(HomeIllustrationLibrary.Entry entry, boolean on) {
        panel.setBusy(true);
        panel.setStatus((on ? "下載中：" : "移除中：") + entry.title);
        HomeIllustrationLibrary.Fetcher fetcher = on ? fetcher() : null;
        worker.submit(() -> {
            String status;
            boolean ok = true;
            try {
                if (on) {
                    library.download(entry, fetcher);
                    status = "已下載「" + entry.title + "」";
                } else {
                    library.delete(entry.id);
                    status = "已從本機移除「" + entry.title + "」";
                }
            } catch (IOException | RuntimeException e) {
                ok = false;
                status = (on ? "下載失敗：" : "移除失敗：") + e.getMessage();
                log.accept("[首頁插圖] " + status);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            boolean success = ok;
            String finalStatus = status;
            SwingUtilities.invokeLater(() -> {
                if (!success) {
                    panel.setChecked(entry.id, !on);
                }
                panel.setStatus(finalStatus);
                panel.setBusy(false);
                pushToShell();
            });
        });
    }

    private void showLocal() {
        if (panel == null) {
            return;
        }
        List<HomeIllustrationLibrary.Entry> shown = merged(library.cachedManifest());
        panel.showEntries(shown, downloadedIds());
        worker.submit(() -> loadThumbnails(shown, null));
    }

    /** 伺服器清單＋本機有、伺服器已刪的那幾張（仍可取消勾選刪掉）。 */
    private List<HomeIllustrationLibrary.Entry> merged(List<HomeIllustrationLibrary.Entry> server) {
        Map<String, HomeIllustrationLibrary.Entry> byId = new LinkedHashMap<>();
        for (HomeIllustrationLibrary.Entry e : server) {
            byId.put(e.id, e);
        }
        for (HomeIllustrationLibrary.Entry e : library.downloaded()) {
            byId.putIfAbsent(e.id, e);
        }
        return new ArrayList<>(byId.values());
    }

    private Set<String> downloadedIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (HomeIllustrationLibrary.Entry e : library.downloaded()) {
            ids.add(e.id);
        }
        return ids;
    }

    /** fetcher 為 null 時只用本機快取（不連網）。 */
    private void loadThumbnails(List<HomeIllustrationLibrary.Entry> entries, HomeIllustrationLibrary.Fetcher fetcher) {
        for (HomeIllustrationLibrary.Entry e : entries) {
            BufferedImage img = null;
            try {
                byte[] data = library.thumbnail(e, fetcher);
                if (data != null) {
                    img = ImageIO.read(new ByteArrayInputStream(data));
                }
                if (img == null && library.isDownloaded(e.id)) {
                    img = ImageIO.read(library.imageFile(e.id).toFile());
                }
            } catch (IOException | RuntimeException ignored) {
                // 縮圖拿不到就留「…」
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
            BufferedImage finalImg = img;
            if (finalImg != null) {
                SwingUtilities.invokeLater(() -> panel.setThumbnail(e.id, finalImg));
            }
        }
    }

    private void pushToShell() {
        if (shell != null) {
            shell.configureHomeIllustrations(library, rotateRandom);
        }
    }

    private String base() {
        String url = serverBase.get();
        if (url != null) {
            String t = url.trim().toLowerCase();
            if (t.startsWith("http://") || t.startsWith("https://")) {
                return url.trim();
            }
        }
        return HomeIllustrationLibrary.OFFICIAL_SERVER;
    }

    private HomeIllustrationLibrary.Fetcher fetcher() {
        if (fetcherOverride != null) {
            return fetcherOverride;
        }
        HttpClient client = com.example.service.CloudHttp.buildHttpClient(
                Boolean.TRUE.equals(trustAllSsl.get()));
        return HomeIllustrationLibrary.httpFetcher(client);
    }
}
