package com.example.plugin;

import com.example.model.CheckInTask;
import com.example.service.ClientUpdateInstaller;
import com.example.service.UpdateIdlePolicy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** 外掛移除或更新後，安全地重新啟動主程式。 */
public final class PluginRelaunch {

    public static final String BUSY_HINT = "目前有任務執行中或即將開始，請稍後再試";

    private PluginRelaunch() {
    }

  public static boolean canRelaunchNow(List<CheckInTask> tasks, LocalDateTime now, BooleanSupplier extraBusy) {
        if (!UpdateIdlePolicy.isIdle(tasks, now)) {
            return false;
        }
        return extraBusy == null || !extraBusy.getAsBoolean();
    }

    /**
     * 以目前安裝的 jar 重新啟動（沿用 {@link ClientUpdateInstaller#relaunch}）。
     *
     * @return null 表示已排定重啟；否則為無法重啟的原因
     */
    public static String scheduleRelaunch() throws IOException {
        Path target = ClientUpdateInstaller.installTarget();
        Path source = target;
        // #1492 安裝版還沒更新過時，使用者資料夾沒有 jar：用安裝目錄內建的 jar 重開（啟動器會挑內建版）。
        if ((source == null || !Files.isRegularFile(source)) && ClientUpdateInstaller.isPackagedInstall()) {
            source = ClientUpdateInstaller.bundledJar();
        }
        if (target == null || source == null || !Files.isRegularFile(source)) {
            return "僅支援以 jar 啟動時重新啟動";
        }
        Path dir = ClientUpdateInstaller.updateDir();
        Files.createDirectories(dir);
        Path staging = dir.resolve("relaunch-staging.jar");
        Files.copy(source, staging, StandardCopyOption.REPLACE_EXISTING);
        ClientUpdateInstaller.relaunch(staging, target);
        return null;
    }

    public static String tryRelaunch(List<CheckInTask> tasks, LocalDateTime now, BooleanSupplier extraBusy)
            throws IOException {
        Objects.requireNonNull(tasks, "tasks");
        Objects.requireNonNull(now, "now");
        if (!canRelaunchNow(tasks, now, extraBusy)) {
            return BUSY_HINT;
        }
        return scheduleRelaunch();
    }
}