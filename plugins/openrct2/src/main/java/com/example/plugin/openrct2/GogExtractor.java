package com.example.plugin.openrct2;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 呼叫本機 {@code innoextract} 從 GOG 版 RCT2 Windows 安裝檔（{@code .exe}）解出遊戲素材。
 */
public final class GogExtractor {

    public static final class ExtractionResult {
        private final Path rct2DataDir;
        private final String outputTail;

        public ExtractionResult(Path rct2DataDir, String outputTail) {
            this.rct2DataDir = rct2DataDir;
            this.outputTail = outputTail;
        }

        public Path rct2DataDir() {
            return rct2DataDir;
        }

        public String outputTail() {
            return outputTail;
        }
    }

    private GogExtractor() {
    }

    public static List<String> buildCommand(Path innoextractBin, Path installerExe, Path outputDir) {
        return List.of(
                innoextractBin.toString(),
                "--silent",
                "--output-dir", outputDir.toString(),
                installerExe.toString());
    }

    /** 找出解壓後含 {@code Data} 或 {@code ObjData} 的素材根目錄（GOG 安裝檔通常在 {@code app/} 底下）。 */
    public static Path resolveExtractedRct2DataDir(Path outputDir) {
        if (outputDir == null) {
            return null;
        }
        Path appDir = outputDir.resolve("app");
        if (looksLikeRct2Dir(appDir)) {
            return appDir;
        }
        if (looksLikeRct2Dir(outputDir)) {
            return outputDir;
        }
        return Files.isDirectory(appDir) ? appDir : outputDir;
    }

    static boolean looksLikeRct2Dir(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return false;
        }
        return Files.isDirectory(dir.resolve("Data"))
                || Files.isDirectory(dir.resolve("data"))
                || Files.isDirectory(dir.resolve("ObjData"))
                || Files.isDirectory(dir.resolve("objdata"));
    }

    public static ExtractionResult extract(Path innoextractBin, Path installerExe, Path outputDir)
            throws IOException, InterruptedException {
        if (innoextractBin == null || !Files.isRegularFile(innoextractBin)) {
            throw new IOException("找不到 innoextract 執行檔");
        }
        if (installerExe == null || !Files.isRegularFile(installerExe)) {
            throw new IOException("找不到 GOG 安裝檔：" + installerExe);
        }
        Files.createDirectories(outputDir);
        ProcessBuilder pb = new ProcessBuilder(buildCommand(innoextractBin, installerExe, outputDir));
        pb.redirectErrorStream(true);
        Process process = pb.start();
        StringBuilder tail = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (tail.length() > 800) {
                    tail.delete(0, tail.length() - 400);
                }
                if (tail.length() > 0) {
                    tail.append(' ');
                }
                tail.append(line.trim());
            }
        }
        int code = process.waitFor();
        if (code != 0) {
            throw new IOException("innoextract 解檔失敗（退出碼 " + code + "）：" + tail);
        }
        return new ExtractionResult(resolveExtractedRct2DataDir(outputDir), tail.toString());
    }

    public static String installHint(OpenRct2Paths.OsKind os) {
        switch (os) {
            case MAC:
                return "未偵測到 innoextract，請先安裝：brew install innoextract（或 MacPorts：sudo port install innoextract）";
            case WINDOWS:
                return "未偵測到 innoextract，請先下載並加入 PATH（或使用 winget / scoop install innoextract）";
            case LINUX:
            default:
                return "未偵測到 innoextract，請先安裝：sudo apt install innoextract（或對應發行版套件管理器）";
        }
    }
}
