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

    private static boolean isUsableFile(Path p) {
        return p != null && Files.isRegularFile(p);
    }
}
