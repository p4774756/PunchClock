package com.example.ui;

import com.example.PeerFileRules;

/** 設定頁「裝置 ID」套用按鈕的純邏輯（方便單元測試）。 */
public final class ClientIdApplyUi {

    private ClientIdApplyUi() {
    }

    /**
     * 套用按鈕是否應亮起：草稿為非空白，且經 {@link PeerFileRules#normalizeClientId} 後與目前已生效 ID 不同。
     */
    public static boolean isApplyEnabled(String draftText, String effectiveClientId) {
        String draft = PeerFileRules.normalizeClientId(draftText);
        if (draft.isEmpty()) {
            return false;
        }
        String effective = PeerFileRules.normalizeClientId(effectiveClientId);
        return !draft.equals(effective);
    }

    /** 「啟用連線」前須先有裝置 ID（草稿或目前已生效皆可）。 */
    public static boolean canEnableCloudConnection(String draftText) {
        return !ClientIdFieldSupport.effectiveDraft(draftText).isEmpty();
    }
}