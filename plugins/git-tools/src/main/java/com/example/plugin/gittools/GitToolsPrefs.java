package com.example.plugin.gittools;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.prefs.Preferences;

/**
 * Git 快捷外掛自己的小設定（#1569、#1571）：左側清單寬度、每個專案的建置指令歷史、mvn 路徑等。
 * 正式版存在 java.util.prefs（本機，不上傳）；測試用記憶體版本，不會寫到本機設定。
 */
public abstract class GitToolsPrefs {

    static final String LEFT_WIDTH = "leftWidth";
    /** 「分支」分頁是否顯示遠端分支（預設不顯示）。 */
    static final String SHOW_REMOTE = "showRemoteBranches";
    /** #1630 狀態與操作分頁：提交區（上下分隔線以下）的高度。 */
    static final String COMMIT_HEIGHT = "commitHeight";

    public abstract String get(String key, String def);

    public abstract void put(String key, String value);

    public int getInt(String key, int def) {
        String v = get(key, null);
        if (v == null) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public void putInt(String key, int value) {
        put(key, Integer.toString(value));
    }

    /** 正式版：和專案清單同一個 prefs 節點。 */
    public static GitToolsPrefs system() {
        return new GitToolsPrefs() {
            private Preferences node() {
                return Preferences.userRoot().node("com/example/punchclock/gittools");
            }

            @Override
            public String get(String key, String def) {
                return node().get(key, def);
            }

            @Override
            public void put(String key, String value) {
                String v = value;
                if (v != null && v.length() > Preferences.MAX_VALUE_LENGTH) {
                    v = v.substring(0, Preferences.MAX_VALUE_LENGTH);
                }
                if (v == null) {
                    node().remove(key);
                } else {
                    node().put(key, v);
                }
            }
        };
    }

    /** 測試與預設建構子用：只存在記憶體。 */
    public static GitToolsPrefs memory() {
        return memory(new ConcurrentHashMap<>());
    }

    public static GitToolsPrefs memory(Map<String, String> map) {
        return new GitToolsPrefs() {
            @Override
            public String get(String key, String def) {
                String v = map.get(key);
                return v == null ? def : v;
            }

            @Override
            public void put(String key, String value) {
                if (value == null) {
                    map.remove(key);
                } else {
                    map.put(key, value);
                }
            }
        };
    }
}
