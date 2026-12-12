package com.example.plugin.shatteredpd;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 一款「開源原生引擎＋使用者自備遊戲資料」的遊戲（#1701）。#1781 由紅色警戒外掛複製，這裡只有 {@link ShatteredPdGame}，
 * 仍保留這層介面：下載、解壓、macOS 去隔離、啟動、停止、雲端存檔由外掛共用流程處理，測試也能換成假遊戲。
 */
interface NativeGameDescriptor {

    /** 選擇資料時要選檔案還是資料夾。 */
    enum DataKind { FILE, DIRECTORY }

    /** 穩定代號（設定鍵用，小寫英數與 -）。 */
    String id();

    /** 遊戲名稱，例如「重裝武力」。 */
    String title();

    /** 引擎名稱，例如「SeriousSamClassic」。 */
    String engineName();

    /** 一行說明（畫面上方副標）。 */
    String summary();

    /** {@code ~/.punchclock/classic-games/} 底下這款遊戲的資料夾名，例如 {@code serioussam}。 */
    String homeDirName();

    /** 引擎官方 GitHub 專案 {@code owner/repo}。 */
    String releaseRepo();

    /** 依偏好順序列出這個平台可用的發行檔檔名規則（regex，不分大小寫，比對整個檔名）；空清單 = 此平台不支援。 */
    List<String> assetPatterns(Platform platform);

    /**
     * GitHub API 抓不到（例如被限流）時，改用 {@code releases/latest/download/<檔名>} 直接下載的固定檔名；沒有則回傳 null。
     * 檔名含版本號的專案可以直接回傳固定版本的完整 {@code https://} 網址。
     */
    String fallbackAssetName(Platform platform);

    /** 備援網址的官方校驗碼（例如 {@code sha256:…}）；沒有回傳 null。 */
    default String fallbackDigest(Platform platform) {
        return null;
    }

    /**
     * 不用解壓、直接放進引擎資料夾的發行檔（#1781，例如單一 JAR）：認得就裝進 {@code staging} 並回傳 true；
     * 不認得回傳 false，交給一般的解壓流程。
     */
    default boolean installRaw(Path file, Path staging) throws IOException {
        return false;
    }

    /** 啟動時的工作資料夾；預設是執行檔所在資料夾。 */
    default Path workingDir(LaunchContext ctx) {
        return ctx.executable == null ? null : ctx.executable.toAbsolutePath().getParent();
    }

    /** 已安裝的引擎執行檔；還沒安裝回傳 null。 */
    Path findExecutable(Path engineDir, Platform platform);

    DataKind dataKind();

    /** 選擇資料按鈕文字，例如「選擇遊戲資料夾…」。 */
    String dataButtonText();

    /** 還沒選資料時顯示的文字。 */
    String dataEmptyText();

    /** 檢查使用者選的資料能不能啟動（不連網、不改檔，可在事件緒呼叫）。 */
    DataCheck checkData(Path data);

    /** 自動判斷版本時用的代號（{@link #variantChoices()} 的第一個選項）。 */
    String VARIANT_AUTO = "auto";

    /**
     * 使用者可以手動指定的版本（#1700，例如《重裝武力》第一次／第二次遭遇），每個元素是 {@code {代號, 顯示文字}}，
     * 第一個固定是 {@link #VARIANT_AUTO}。空清單代表不需要選，畫面上不顯示版本選單。
     */
    default List<String[]> variantChoices() {
        return Collections.emptyList();
    }

    /** 依使用者指定的版本檢查資料（{@code preferredVariant} 為 {@link #VARIANT_AUTO} 或空字串時自動判斷）。 */
    default DataCheck checkData(Path data, String preferredVariant) {
        return checkData(data);
    }

    /**
     * 啟動前的環境檢查（例如 macOS 缺動態函式庫）。回傳要在狀態列顯示的問題，空清單代表可以啟動。
     * 可能會執行外部指令，不要在事件緒呼叫。
     */
    default List<String> preflight(LaunchContext ctx, CommandRunner runner) {
        return Collections.emptyList();
    }

    /** 啟動前準備（例如依視窗化／靜音改寫引擎設定檔）。 */
    default void prepare(LaunchContext ctx) throws IOException {
    }

    /** 啟動指令（第一個元素是執行檔）。 */
    List<String> command(LaunchContext ctx);

    /**
     * 啟動時要額外設定的環境變數（例如 macOS 引擎的函式庫搜尋路徑）。{@code inherited} 是目前行程的環境，
     * 要保留原值時自己合併。預設沒有。
     */
    default Map<String, String> environment(LaunchContext ctx, Map<String, String> inherited) {
        return Collections.emptyMap();
    }

    /** 存檔資料夾（雲端存檔只同步這裡面 {@link #isSaveFile} 認得的檔案）。 */
    Path saveDir(Path gameHome);

    /** 依版本決定存檔資料夾；版本不同存檔位置不同的遊戲覆寫這個。 */
    default Path saveDir(Path gameHome, String variant) {
        return saveDir(gameHome);
    }

    /** 存檔資料夾內的相對路徑（{@code /} 分隔）是不是要同步的存檔。 */
    boolean isSaveFile(String relativePath);

    /** 雲端存檔用的代號（純英數 . _ -）。 */
    String cloudSlot();

    /** 依版本決定雲端代號；還不知道版本、無法決定時回傳 null（畫面提示先選好遊戲資料）。 */
    default String cloudSlot(String variant) {
        return cloudSlot();
    }

    /**
     * 重新下載／匯入引擎時要從舊引擎搬到新引擎的東西（引擎資料夾內的相對路徑，{@code /} 分隔），
     * 例如存檔就放在引擎資料夾裡的遊戲。預設沒有。
     */
    default List<String> preservedPaths(Path engineDir) {
        return Collections.emptyList();
    }

    /** 有沒有「視窗化／靜音」選項（引擎沒有對應設定的遊戲回傳 false，畫面上就不顯示）。 */
    default boolean hasWindowOptions() {
        return true;
    }

    /**
     * 這台電腦雖然有對應的發行檔但跑不動時的說明（例如作業系統版本太舊）；null = 沒問題。
     * 有說明時不自動下載引擎（已匯入的引擎仍可啟動）。{@code osVersion} 是 {@code os.version}。
     */
    default String platformNote(Platform platform, String osVersion) {
        return null;
    }
}
