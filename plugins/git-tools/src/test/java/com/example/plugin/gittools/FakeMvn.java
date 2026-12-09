package com.example.plugin.gittools;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 測試用的假 mvn（跨平台，#1600／#1603）：由啟動腳本用目前測試 JVM 的 java 執行。
 * 印出參數與幾種等級的行，依參數決定 exit code；參數含 sleep 時另開一個子程序一直等，
 * 並把子程序 pid 寫到環境變數 FAKE_MVN_CHILD_PID 指定的檔案，測試就能確認整個程序樹有沒有結束。
 */
public final class FakeMvn {

    private FakeMvn() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && "--child".equals(args[0])) {
            Thread.sleep(300_000);
            return;
        }
        String joined = String.join(" ", args);
        out("[INFO] Scanning for projects... 參數：" + joined);
        out("[INFO] 目錄：" + new File(System.getProperty("user.dir")).getName());
        if (joined.contains("sleep")) {
            out("[INFO] 長時間建置中…");
            boolean win = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
            String java = Paths.get(System.getProperty("java.home"), "bin", win ? "java.exe" : "java").toString();
            Process child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                    FakeMvn.class.getName(), "--child").start();
            String pidFile = System.getenv("FAKE_MVN_CHILD_PID");
            if (pidFile != null && !pidFile.isEmpty()) {
                // 先寫暫存檔再改名，測試不會讀到寫一半的內容
                Path target = Paths.get(pidFile);
                Path part = target.resolveSibling(target.getFileName() + ".part");
                Files.write(part, Long.toString(child.pid()).getBytes(StandardCharsets.US_ASCII));
                Files.move(part, target);
            }
            child.waitFor();
        }
        out("[WARNING] Using platform encoding 測試警告");
        if (joined.contains("fail")) {
            out("[ERROR] Failed to execute goal: 編譯失敗");
            out("[INFO] BUILD FAILURE");
            System.exit(1);
        }
        out("[INFO] ------------------------------------------------------------------------");
        out("[INFO] BUILD SUCCESS");
        out("[INFO] JAVA_HOME=" + System.getenv().getOrDefault("JAVA_HOME", ""));
    }

    private static void out(String line) throws Exception {
        System.out.write((line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
        System.out.flush();
    }
}
