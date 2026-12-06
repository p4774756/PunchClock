package com.example.server.util;

import com.example.DonateLink;
import com.google.gson.Gson;

import java.util.LinkedHashMap;
import java.util.Map;

/** 把贊助連結帶進 HTML 模板。 */
public final class DonatePageTokens {

    private static final Gson GSON = new Gson();

    private DonatePageTokens() {
    }

    /** #1464 個人介紹首頁的「請我喝咖啡」文字連結；沒設定贊助網址時整個不輸出。 */
    public static final String HOME_LINK_LABEL = "請我喝咖啡";

    public static String homeLink(String url, boolean configured) {
        if (!configured || url == null || url.isEmpty()) {
            return "";
        }
        return "<a class=\"home-donate\" href=\"" + HtmlEscape.escape(url) + "\""
                + " target=\"_blank\" rel=\"noopener noreferrer\""
                + " aria-label=\"" + HOME_LINK_LABEL + "（另開贊助頁）\" title=\"" + HOME_LINK_LABEL + "\""
                + " data-home-donate>" + HOME_LINK_LABEL + "</a>";
    }

    public static String apply(String html) {
        String url = DonateLink.resolve();
        boolean configured = DonateLink.isConfigured(url);
        Map<String, Object> script = new LinkedHashMap<>();
        script.put("url", url);
        script.put("configured", configured);
        return html
                .replace("{{DONATE_HOME_LINK}}", homeLink(url, configured))
                .replace("{{DONATE_URL}}", HtmlEscape.escape(url))
                .replace("{{DONATE_CONFIGURED}}", configured ? "true" : "false")
                .replace("{{DONATE_SCRIPT}}", GSON.toJson(script));
    }
}