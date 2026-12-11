package com.example.plugin.classicgames;

/** 遊戲資料檢查結果：能不能啟動、狀態列要顯示什麼、用哪種模式（例如完整版／試玩版）。 */
final class DataCheck {
    final boolean ok;
    final String message;
    /** 模式代號，由各遊戲自己定義（例如 {@code full}、{@code spawn}）；不 ok 時為空字串。 */
    final String variant;

    private DataCheck(boolean ok, String message, String variant) {
        this.ok = ok;
        this.message = message == null ? "" : message;
        this.variant = variant == null ? "" : variant;
    }

    static DataCheck ok(String variant, String message) {
        return new DataCheck(true, message, variant);
    }

    static DataCheck fail(String message) {
        return new DataCheck(false, message, "");
    }

    @Override
    public String toString() {
        return (ok ? "OK " + variant + " " : "FAIL ") + message;
    }
}
