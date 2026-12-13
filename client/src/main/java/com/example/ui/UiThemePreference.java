package com.example.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * #1809 啟動時先讀設定檔裡的外觀主題（{@code uiTheme}），不載入任何 Swing 元件類別。
 * 沒有設定檔、沒有這欄或讀不到時一律用預設（BBS 深黑）；只有明確存成 classic 才是經典灰底。
 */
public final class UiThemePreference {

    private UiThemePreference() {
    }

    public static Path defaultConfigPath() {
        return Paths.get(System.getProperty("user.home", "."), ".punchclock", "config.json");
    }

    public static UiTheme.Mode read(Path config) {
        try {
            if (config == null || !Files.isRegularFile(config)) {
                return UiTheme.Mode.defaultMode();
            }
            String json = Files.readString(config);
            if (json == null || json.isBlank()) {
                return UiTheme.Mode.defaultMode();
            }
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return UiTheme.Mode.defaultMode();
            }
            JsonObject obj = root.getAsJsonObject();
            JsonElement v = obj.get("uiTheme");
            if (v == null || !v.isJsonPrimitive()) {
                return UiTheme.Mode.defaultMode();
            }
            return UiTheme.Mode.fromId(v.getAsString());
        } catch (Exception e) {
            return UiTheme.Mode.defaultMode();
        }
    }
}
