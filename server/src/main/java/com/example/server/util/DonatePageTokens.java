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

    /** 水族箱首頁右下角的像素咖啡杯按鈕（#1309）；沒設定贊助網址時整個不輸出。 */
    public static final String HOME_LINK_LABEL = "請我喝咖啡";

    public static String homeLink(String url, boolean configured) {
        if (!configured || url == null || url.isEmpty()) {
            return "";
        }
        return "<a class=\"aq-icon aq-donate\" href=\"" + HtmlEscape.escape(url) + "\""
                + " target=\"_blank\" rel=\"noopener noreferrer\""
                + " aria-label=\"" + HOME_LINK_LABEL + "（另開贊助頁）\" title=\"" + HOME_LINK_LABEL + "\""
                + " data-aquarium-donate>"
                + "<svg viewBox=\"0 0 17 17\" width=\"17\" height=\"17\" shape-rendering=\"crispEdges\""
                + " aria-hidden=\"true\" focusable=\"false\">"
                + "<path class=\"aq-icon-shadow\" transform=\"translate(1 1)\" d=\"" + CUP_PATH + "\"/>"
                + "<path class=\"aq-icon-face\" d=\"" + CUP_PATH + "\"/>"
                + "<path class=\"aq-donate-steam\" d=\"" + STEAM_PATH + "\"/>"
                + "</svg>"
                + "<span class=\"aq-donate-text\">" + HOME_LINK_LABEL + "</span>"
                + "</a>";
    }

    /** 17×17 像素咖啡杯（杯身＋把手＋杯碟），跟其他角落圖示同一套畫法。 */
    private static final String CUP_PATH =
            "M3 7h9v1h-9zM3 8h9v3h-9zM4 11h7v1h-7zM5 12h5v1h-5zM12 8h2v1h-2zM13 9h1v1h-1zM12 10h2v1h-2z"
            + "M2 14h12v1h-12z";
    /** 杯上兩縷熱氣。 */
    private static final String STEAM_PATH = "M5 3h1v1h-1zM6 4h1v1h-1zM5 5h1v1h-1zM8 2h1v1h-1zM9 3h1v1h-1zM8 4h1v1h-1z";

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