package com.example.plugin.openrct2;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * OpenRCT2 執行檔、資料目錄、{@code config.ini} 與啟動命令解析工具。
 * 所有作業系統與路徑皆可由呼叫端注入，方便單元測試而不碰觸真實使用者目錄。
 */
public final class OpenRct2Paths {

    public enum OsKind {
        MAC,
        LINUX,
        WINDOWS
    }

    private OpenRct2Paths() {
    }

    public static OsKind currentOs() {
        return detectOs(System.getProperty("os.name", ""));
    }

    static OsKind detectOs(String osName) {
        String lower = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (lower.contains("mac") || lower.contains("darwin")) {
            return OsKind.MAC;
        }
        if (lower.contains("win")) {
            return OsKind.WINDOWS;
        }
        return OsKind.LINUX;
    }

    public static Path defaultUserDataDir() {
        return defaultUserDataDir(currentOs(), Paths.get(System.getProperty("user.home", ".")));
    }

    public static Path defaultUserDataDir(OsKind os, Path userHome) {
        switch (os) {
            case MAC:
                return userHome.resolve("Library").resolve("Application Support").resolve("OpenRCT2");
            case WINDOWS:
                return userHome.resolve("Documents").resolve("OpenRCT2");
            case LINUX:
            default:
                return userHome.resolve(".config").resolve("OpenRCT2");
        }
    }

    public static Path saveDir(Path userDataDir) {
        return userDataDir.resolve("save");
    }

    public static Path pluginDir(Path userDataDir) {
        return userDataDir.resolve("plugin");
    }

    public static Path configIni(Path userDataDir) {
        return userDataDir.resolve("config.ini");
    }

    public static Optional<Path> detectExecutable() {
        return detectExecutable(currentOs(), Paths.get(System.getProperty("user.home", ".")), System.getenv());
    }

    public static Optional<Path> detectExecutable(OsKind os, Path userHome, Map<String, String> env,
                                                  Path... extraCandidates) {
        Set<Path> candidates = new LinkedHashSet<>();
        if (extraCandidates != null) {
            for (Path p : extraCandidates) {
                if (p != null) {
                    candidates.add(p);
                }
            }
        }
        switch (os) {
            case MAC:
                candidates.add(Paths.get("/Applications/OpenRCT2.app/Contents/MacOS/OpenRCT2"));
                if (userHome != null) {
                    candidates.add(userHome.resolve("Applications/OpenRCT2.app/Contents/MacOS/OpenRCT2"));
                }
                candidates.add(Paths.get("/opt/homebrew/bin/openrct2"));
                candidates.add(Paths.get("/usr/local/bin/openrct2"));
                candidates.add(Paths.get("/opt/local/bin/openrct2"));
                break;
            case WINDOWS:
                addEnvSubpath(candidates, env, "ProgramFiles", "OpenRCT2", "openrct2.exe");
                addEnvSubpath(candidates, env, "ProgramFiles(x86)", "OpenRCT2", "openrct2.exe");
                addEnvSubpath(candidates, env, "LOCALAPPDATA", "Programs", "OpenRCT2", "openrct2.exe");
                candidates.add(Paths.get("C:\\Program Files\\OpenRCT2\\openrct2.exe"));
                candidates.add(Paths.get("C:\\Program Files (x86)\\OpenRCT2\\openrct2.exe"));
                break;
            case LINUX:
            default:
                candidates.add(Paths.get("/usr/bin/openrct2"));
                candidates.add(Paths.get("/usr/local/bin/openrct2"));
                candidates.add(Paths.get("/snap/bin/openrct2"));
                break;
        }
        addPathEntries(candidates, env, os == OsKind.WINDOWS ? "openrct2.exe" : "openrct2",
                os == OsKind.WINDOWS ? ";" : ":");
        for (Path candidate : candidates) {
            if (isUsableFile(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    public static Optional<Path> detectInnoextract() {
        return detectInnoextract(currentOs(), System.getenv());
    }

    public static Optional<Path> detectInnoextract(OsKind os, Map<String, String> env, Path... extraCandidates) {
        Set<Path> candidates = new LinkedHashSet<>();
        if (extraCandidates != null) {
            for (Path p : extraCandidates) {
                if (p != null) {
                    candidates.add(p);
                }
            }
        }
        addPathEntries(candidates, env, os == OsKind.WINDOWS ? "innoextract.exe" : "innoextract",
                os == OsKind.WINDOWS ? ";" : ":");
        if (os == OsKind.MAC) {
            candidates.add(Paths.get("/opt/homebrew/bin/innoextract"));
            candidates.add(Paths.get("/usr/local/bin/innoextract"));
            candidates.add(Paths.get("/opt/local/bin/innoextract"));
        } else if (os == OsKind.LINUX) {
            candidates.add(Paths.get("/usr/bin/innoextract"));
            candidates.add(Paths.get("/usr/local/bin/innoextract"));
        }
        for (Path candidate : candidates) {
            if (isUsableFile(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /**
     * 組合 OpenRCT2 啟動參數：可選指定使用者資料目錄、RCT2 原版素材路徑與要直接載入的存檔。
     */
    public static List<String> buildLaunchCommand(Path executable, Path userDataDir,
                                                  Path rct2DataPath, Path saveFile) {
        if (executable == null) {
            throw new IllegalArgumentException("尚未設定 OpenRCT2 執行檔路徑");
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(executable.toString());
        if (userDataDir != null && !userDataDir.toString().isBlank()) {
            cmd.add("--user-data-path=" + userDataDir);
        }
        if (rct2DataPath != null && !rct2DataPath.toString().isBlank()) {
            cmd.add("--rct2-data-path=" + rct2DataPath);
        }
        if (saveFile != null && !saveFile.toString().isBlank()) {
            cmd.add(saveFile.toString());
        }
        return cmd;
    }

    /**
     * 將 {@code game_path} 安全寫入 OpenRCT2 {@code config.ini} 的 {@code [general]} 區段，保留其餘設定不變。
     */
    public static void applyRct2DataPathToConfigIni(Path configIni, Path rct2DataPath) throws IOException {
        if (configIni == null || rct2DataPath == null) {
            throw new IllegalArgumentException("config.ini 與素材路徑皆不可為空");
        }
        Path parent = configIni.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        String escaped = rct2DataPath.toAbsolutePath().normalize().toString().replace("\\", "\\\\").replace("\"", "\\\"");
        String settingLine = "game_path = \"" + escaped + "\"";

        List<String> lines = Files.isRegularFile(configIni)
                ? new ArrayList<>(Files.readAllLines(configIni, StandardCharsets.UTF_8))
                : new ArrayList<>();

        int generalHeaderIdx = -1;
        int generalEndIdx = lines.size();
        int existingGamePathIdx = -1;

        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (generalHeaderIdx >= 0) {
                    generalEndIdx = i;
                    break;
                }
                if ("[general]".equalsIgnoreCase(trimmed)) {
                    generalHeaderIdx = i;
                }
            } else if (generalHeaderIdx >= 0) {
                int eq = trimmed.indexOf('=');
                if (eq > 0 && "game_path".equalsIgnoreCase(trimmed.substring(0, eq).trim())) {
                    existingGamePathIdx = i;
                }
            }
        }

        if (existingGamePathIdx >= 0) {
            lines.set(existingGamePathIdx, settingLine);
        } else if (generalHeaderIdx >= 0) {
            lines.add(generalEndIdx, settingLine);
        } else {
            if (!lines.isEmpty() && !lines.get(lines.size() - 1).isBlank()) {
                lines.add("");
            }
            lines.add("[general]");
            lines.add(settingLine);
        }

        String content = String.join(System.lineSeparator(), lines) + System.lineSeparator();
        Path tmp = Files.createTempFile(parent != null ? parent : Paths.get("."), "config.", ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, configIni, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, configIni, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void addEnvSubpath(Set<Path> out, Map<String, String> env, String key, String... sub) {
        if (env == null) {
            return;
        }
        String base = env.get(key);
        if (base == null || base.isBlank()) {
            return;
        }
        Path p = Paths.get(base);
        for (String s : sub) {
            p = p.resolve(s);
        }
        out.add(p);
    }

    private static void addPathEntries(Set<Path> out, Map<String, String> env, String binaryName, String separator) {
        if (env == null) {
            return;
        }
        String pathVar = env.get("PATH");
        if (pathVar == null || pathVar.isBlank()) {
            pathVar = env.get("Path");
        }
        if (pathVar == null || pathVar.isBlank()) {
            return;
        }
        for (String entry : pathVar.split(java.util.regex.Pattern.quote(separator))) {
            String trimmed = entry.trim();
            if (!trimmed.isEmpty()) {
                try {
                    out.add(Paths.get(trimmed).resolve(binaryName));
                } catch (Exception ignored) {
                    // 忽略異常 PATH 片段
                }
            }
        }
    }


    /** 執行檔檢查結果（#1973）。{@code launchPath} 是實際要啟動的檔案（.app 會解析到裡面的執行檔）。 */
    public static final class ExecutableCheck {
        private final boolean ready;
        private final Path launchPath;
        private final String message;

        ExecutableCheck(boolean ready, Path launchPath, String message) {
            this.ready = ready;
            this.launchPath = launchPath;
            this.message = message == null ? "" : message;
        }

        public boolean ready() {
            return ready;
        }

        public Path launchPath() {
            return launchPath;
        }

        /** 不可用時的繁體中文原因；可用時為空字串。 */
        public String message() {
            return message;
        }
    }

    private static final Set<String> MAC_REJECTED_EXT = Set.of("exe", "bat", "cmd", "msi", "dmg", "zip", "pkg");
    private static final Set<String> LINUX_REJECTED_EXT = Set.of("exe", "bat", "cmd", "msi");
    private static final Set<String> WINDOWS_ACCEPTED_EXT = Set.of("exe", "com");

    public static ExecutableCheck checkExecutable(Path path) {
        return checkExecutable(path, currentOs());
    }

    /**
     * 依作業系統檢查使用者指定的 OpenRCT2 執行檔（#1973）。
     * macOS 拒絕 Windows 執行檔與安裝／壓縮檔，接受 .app 或可執行的二進位檔；
     * Linux 拒絕 .exe 等，需為可執行的一般檔案；Windows 接受 .exe／.com。
     */
    public static ExecutableCheck checkExecutable(Path path, OsKind os) {
        if (path == null || path.toString().isBlank()) {
            return new ExecutableCheck(false, null, "尚未指定 OpenRCT2 執行檔");
        }
        if (!Files.exists(path)) {
            return new ExecutableCheck(false, null, "找不到指定的路徑：" + path);
        }
        String name = fileName(path);
        String ext = extension(name);
        switch (os) {
            case MAC:
                return checkMac(path, name, ext);
            case WINDOWS:
                return checkWindows(path, ext);
            case LINUX:
            default:
                return checkLinux(path, ext);
        }
    }

    private static ExecutableCheck checkMac(Path path, String name, String ext) {
        if (Files.isDirectory(path)) {
            if (name.toLowerCase(Locale.ROOT).endsWith(".app")) {
                Path bin = appBundleExecutable(path);
                if (bin == null) {
                    return new ExecutableCheck(false, null,
                            "這個 .app 裡找不到可執行的 Contents/MacOS/OpenRCT2，請確認是完整的 OpenRCT2 應用程式");
                }
                return new ExecutableCheck(true, bin, "");
            }
            return new ExecutableCheck(false, null,
                    "這是資料夾，不是 OpenRCT2 執行檔。請選擇 OpenRCT2.app，或選擇應用程式內的 Contents/MacOS/OpenRCT2");
        }
        if (!Files.isRegularFile(path)) {
            return new ExecutableCheck(false, null, "這不是一般檔案，無法作為 OpenRCT2 執行檔");
        }
        if (MAC_REJECTED_EXT.contains(ext)) {
            String what = ext.equals("exe") || ext.equals("bat") || ext.equals("cmd") || ext.equals("msi")
                    ? "這是 Windows 用的檔案（." + ext + "），無法在 macOS 上執行"
                    : "這是安裝或壓縮檔（." + ext + "），不是 OpenRCT2 程式本身";
            return new ExecutableCheck(false, null,
                    what + "。請選擇 OpenRCT2.app，或選擇應用程式內的 Contents/MacOS/OpenRCT2");
        }
        if (!Files.isExecutable(path)) {
            return new ExecutableCheck(false, null, "這個檔案沒有執行權限，無法作為 OpenRCT2 執行檔");
        }
        return new ExecutableCheck(true, path, "");
    }

    private static ExecutableCheck checkLinux(Path path, String ext) {
        if (Files.isDirectory(path)) {
            return new ExecutableCheck(false, null, "這是資料夾，不是 OpenRCT2 執行檔");
        }
        if (!Files.isRegularFile(path)) {
            return new ExecutableCheck(false, null, "這不是一般檔案，無法作為 OpenRCT2 執行檔");
        }
        if (LINUX_REJECTED_EXT.contains(ext)) {
            return new ExecutableCheck(false, null,
                    "這是 Windows 用的檔案（." + ext + "），無法在 Linux 上執行。請選擇 Linux 版的 openrct2 執行檔");
        }
        if (!Files.isExecutable(path)) {
            return new ExecutableCheck(false, null, "這個檔案沒有執行權限，無法作為 OpenRCT2 執行檔");
        }
        return new ExecutableCheck(true, path, "");
    }

    private static ExecutableCheck checkWindows(Path path, String ext) {
        if (Files.isDirectory(path)) {
            return new ExecutableCheck(false, null, "這是資料夾，不是 OpenRCT2 執行檔。請選擇 openrct2.exe");
        }
        if (!Files.isRegularFile(path)) {
            return new ExecutableCheck(false, null, "這不是一般檔案，無法作為 OpenRCT2 執行檔");
        }
        if (!WINDOWS_ACCEPTED_EXT.contains(ext)) {
            return new ExecutableCheck(false, null, "這不是 Windows 執行檔，請選擇 openrct2.exe");
        }
        return new ExecutableCheck(true, path, "");
    }

    /** .app 內的執行檔：優先 Contents/MacOS/OpenRCT2，否則取 Contents/MacOS 裡第一個可執行的一般檔案。 */
    static Path appBundleExecutable(Path app) {
        Path macOs = app.resolve("Contents").resolve("MacOS");
        Path preferred = macOs.resolve("OpenRCT2");
        if (isExecutableRegularFile(preferred)) {
            return preferred;
        }
        if (!Files.isDirectory(macOs)) {
            return null;
        }
        try (java.util.stream.Stream<Path> stream = Files.list(macOs)) {
            return stream.sorted().filter(OpenRct2Paths::isExecutableRegularFile).findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean isExecutableRegularFile(Path p) {
        return Files.isRegularFile(p) && Files.isExecutable(p);
    }

    private static String fileName(Path p) {
        Path n = p.getFileName();
        return n == null ? "" : n.toString();
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean isUsableFile(Path p) {
        return p != null && Files.isRegularFile(p);
    }
}
