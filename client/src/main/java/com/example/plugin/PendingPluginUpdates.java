package com.example.plugin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * #1606 待重啟套用的外掛更新（資料夾裡的 {@code *.jar.new}）怎麼說給使用者聽。
 * 純文字處理，沒有畫面；數量與清單永遠以磁碟上實際存在的待套用檔為準。
 */
public final class PendingPluginUpdates {

    private PendingPluginUpdates() {
    }

    private static String label(PluginFolder.StagedUpdate update) {
        return update.name + " v" + update.newVersion;
    }

    /** 下方提示：{@code 已下載 2 個外掛更新（Git 快捷 v1.6.0、PDF 標籤 v1.3.0），重新啟動 SysHelper 後套用。}；沒有待套用就是空字串。 */
    public static String summary(List<PluginFolder.StagedUpdate> pending) {
        if (pending == null || pending.isEmpty()) {
            return "";
        }
        StringBuilder labels = new StringBuilder();
        for (PluginFolder.StagedUpdate update : pending) {
            if (labels.length() > 0) {
                labels.append('、');
            }
            labels.append(label(update));
        }
        return "已下載 " + pending.size() + " 個外掛更新（" + labels + "），重新啟動 SysHelper 後套用。";
    }

    /** 頂端狀態列的短句：{@code 已下載 2 個外掛更新，重新啟動後套用}；沒有待套用就是空字串。 */
    public static String statusText(List<PluginFolder.StagedUpdate> pending) {
        if (pending == null || pending.isEmpty()) {
            return "";
        }
        return "已下載 " + pending.size() + " 個外掛更新，重新啟動後套用";
    }

    /** 每列的標示：{@code v1.5.0 → v1.6.0，重啟後套用}；原本沒有正式 jar 時只有 {@code v1.6.0，重啟後套用}。 */
    public static String rowText(PluginFolder.StagedUpdate update) {
        String to = "v" + update.newVersion;
        String from = update.oldVersion == null || update.oldVersion.isBlank() ? "" : "v" + update.oldVersion + " → ";
        return from + to + "，重啟後套用";
    }

    /** id → 每列標示。 */
    public static Map<String, String> rowTexts(List<PluginFolder.StagedUpdate> pending) {
        Map<String, String> out = new LinkedHashMap<>();
        if (pending != null) {
            for (PluginFolder.StagedUpdate update : pending) {
                out.put(update.id, rowText(update));
            }
        }
        return out;
    }
}
