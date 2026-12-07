package com.example.plugin.gittools;

/** 「建立分支」對話框的結果（#1503）。 */
final class NewBranchRequest {

    final String name;
    /** 起點（分支、標籤、commit）；null 代表目前位置 HEAD。 */
    final String start;
    final boolean switchAfter;

    NewBranchRequest(String name, String start, boolean switchAfter) {
        this.name = name;
        this.start = start == null || start.isBlank() || start.trim().equals("HEAD") ? null : start.trim();
        this.switchAfter = switchAfter;
    }
}
