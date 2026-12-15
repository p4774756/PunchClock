package com.example.plugin.gittools;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 尋找 git 執行檔（#1903）。
 * 從 Finder／Dock 啟動的 App 拿到的 PATH 比終端機短，直接執行 "git" 可能找不到（error=2）。
 * 順序：使用者指定的路徑 → "git"（PATH）→ 常見安裝位置；找到後記住。
 */
public final class GitLocator {

    /** 外掛設定鍵：使用者指定的 git 執行檔；空＝自動尋找。 */
    public static final String GIT_PATH_KEY = "gitPath";
    /** 找不到 git 時給使用者看的訊息。 */
    public static final String NOT_FOUND_MESSAGE = "找不到 git，請安裝 git 或在設定中指定 git 路徑";

    private static volatile String configured = "";
    private static volatile String cached;
    /** 測試用：取代常見位置清單；null＝用真正的清單。 */
    static volatile List<String> candidatesOverride;

    private GitLocator() {
    }

    /** 設定使用者指定的 git 路徑（空或 null＝自動尋找）。 */
    public static void setConfiguredPath(String path) {
        String p = path == null ? "" : path.trim();
        if (!p.equals(configured)) {
            configured = p;
            cached = null;
        }
    }

    public static String configuredPath() {
        return configured;
    }

    static void clearCache() {
        cached = null;
    }

    /** 目前要用的 git 執行檔（可能仍是 "git"，代表還沒找到其他位置）。 */
    public static String current() {
        String c = configured;
        if (!c.isEmpty()) {
            return c;
        }
        String k = cached;
        return k != null ? k : "git";
    }

    /**
     * 以 failed 這個執行檔啟動失敗後呼叫：找出下一個可以試的 git。
     * 回傳 null 表示沒有其他可用的 git。
     */
    static synchronized String fallbackAfterFailure(String failed) {
        if (!configured.isEmpty()) {
            return null; // 使用者指定的路徑不能用，不偷偷換別的
        }
        String k = cached;
        if (k != null && !k.equals(failed) && isExecutableFile(k)) {
            return k;
        }
        cached = null;
        String found = search(failed);
        if (found != null) {
            cached = found;
        }
        return found;
    }

    /** 在 PATH 與常見位置尋找 git；skip 是剛剛失敗的那個。 */
    static String search(String skip) {
        for (String c : pathCandidates()) {
            if (!c.equals(skip) && isExecutableFile(c)) {
                return c;
            }
        }
        for (String c : commonCandidates()) {
            if (!c.equals(skip) && isExecutableFile(c)) {
                return c;
            }
        }
        return null;
    }

    static List<String> pathCandidates() {
        List<String> out = new ArrayList<>();
        String path = System.getenv("PATH");
        if (path == null) {
            return out;
        }
        String exe = isWindows() ? "git.exe" : "git";
        for (String dir : path.split(File.pathSeparator)) {
            if (!dir.trim().isEmpty()) {
                out.add(Paths.get(dir.trim()).resolve(exe).toString());
            }
        }
        return out;
    }

    static List<String> commonCandidates() {
        List<String> o = candidatesOverride;
        if (o != null) {
            return o;
        }
        List<String> out = new ArrayList<>();
        String home = System.getProperty("user.home", "");
        if (isWindows()) {
            Map<String, String> env = System.getenv();
            for (String key : new String[] {"ProgramFiles", "ProgramFiles(x86)", "ProgramW6432"}) {
                String pf = env.get(key);
                if (pf != null && !pf.isEmpty()) {
                    out.add(pf + "\\Git\\cmd\\git.exe");
                    out.add(pf + "\\Git\\bin\\git.exe");
                }
            }
            out.add("C:\\Program Files\\Git\\cmd\\git.exe");
            out.add("C:\\Program Files\\Git\\bin\\git.exe");
            String local = env.get("LOCALAPPDATA");
            if (local != null && !local.isEmpty()) {
                out.add(local + "\\Programs\\Git\\cmd\\git.exe");
            }
        } else {
            out.add("/usr/bin/git");
            out.add("/usr/local/bin/git");
            out.add("/opt/homebrew/bin/git");
            out.add("/opt/local/bin/git");
            if (!home.isEmpty()) {
                out.add(home + "/.local/bin/git");
            }
        }
        return out;
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    static boolean isExecutableFile(String p) {
        try {
            Path path = Paths.get(p);
            return Files.isRegularFile(path) && (isWindows() || Files.isExecutable(path));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 檢查使用者指定的路徑是否可用；回傳 null 表示可用，否則是錯誤說明。空字串＝自動尋找，可用。
     */
    public static String validateConfigured(String p) {
        if (p == null || p.trim().isEmpty()) {
            return null;
        }
        Path path;
        try {
            path = Paths.get(p.trim());
        } catch (RuntimeException e) {
            return "路徑格式不正確";
        }
        if (Files.isDirectory(path)) {
            return "這是資料夾，請指定 git 執行檔本身";
        }
        if (!Files.isRegularFile(path)) {
            return "找不到這個檔案";
        }
        if (!isWindows() && !Files.isExecutable(path)) {
            return "這個檔案不能執行";
        }
        return null;
    }
}
