package com.example;

/** 測試用：讓 service 套件的測試讀到 package-private 的判斷。 */
public final class AppClientUpdateUiAccess {
    private AppClientUpdateUiAccess() {
    }

    public static boolean shouldCheckGithub(boolean cloudEnabled, boolean heartbeatActive) {
        return AppClientUpdateUi.shouldCheckGithubDirectly(cloudEnabled, heartbeatActive);
    }
}
