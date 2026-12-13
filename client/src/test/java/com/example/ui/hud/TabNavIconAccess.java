package com.example.ui.hud;

/** #1809 測試用：讀 TabNavIcon 目前主題的輪廓色。 */
public final class TabNavIconAccess {
    private TabNavIconAccess() {
    }

    public static int outline() {
        return TabNavIcon.colorAt('k');
    }
}
