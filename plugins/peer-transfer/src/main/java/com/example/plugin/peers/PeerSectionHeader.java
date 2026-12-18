package com.example.plugin.peers;

/**
 * 好友列表的分組標題列（「★ 常用聯絡人（N）」／「其他好友（M）」）。
 *
 * <p>放在表格第 0 欄的值；不是好友，不能選取、沒有星號。
 */
final class PeerSectionHeader {

    /** 星號好友那一段。 */
    final boolean starred;
    /** 這一段的好友數。 */
    final int count;

    PeerSectionHeader(boolean starred, int count) {
        this.starred = starred;
        this.count = count;
    }

    String label() {
        return starred ? "★ 常用聯絡人（" + count + "）" : "其他好友（" + count + "）";
    }

    @Override
    public String toString() {
        return label();
    }
}
