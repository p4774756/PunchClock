package com.example.plugin.bbs;

import com.example.plugin.PluginSettings;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 站台書籤（#1656）。內建「自家 BBS 站」與 PTT（不能刪），自訂站台存在外掛設定（原子寫入）。
 */
final class SiteStore {

    static final String KEY_SITES = "sites";
    static final String KEY_LAST = "lastSite";
    static final String SELF_ID = "self";
    static final String PTT_ID = "ptt";
    static final String OFFICIAL_SERVER = "https://ping-pong-server-jbot.onrender.com";
    static final String PTT_URL = "wss://ws.ptt.cc/bbs";
    static final int MAX_SITES = 30;

    private final PluginSettings settings;
    private final String selfUrl;
    private final List<Site> custom = new ArrayList<>();

    SiteStore(PluginSettings settings, String cloudServerUrl) {
        this.settings = settings;
        this.selfUrl = selfBbsUrl(cloudServerUrl);
        load();
    }

    /**
     * 自家站的 BBS 位址：雲端伺服器是公開的 https 網址就用它（換成 wss://…/ws/bbs），
     * 否則（沒設定、http、本機或內網中繼）用官方站。
     */
    static String selfBbsUrl(String cloudServerUrl) {
        String base = OFFICIAL_SERVER;
        if (cloudServerUrl != null) {
            String c = cloudServerUrl.trim();
            try {
                URI u = new URI(c);
                String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
                if ("https".equalsIgnoreCase(u.getScheme()) && !host.isEmpty() && !isLocal(host)) {
                    base = "https://" + u.getRawAuthority();
                }
            } catch (Exception ignored) {
                // 用官方站
            }
        }
        return "wss://" + base.substring("https://".length()) + "/ws/bbs";
    }

    private static boolean isLocal(String host) {
        return host.equals("localhost") || host.startsWith("127.") || host.startsWith("10.")
                || host.startsWith("192.168.") || host.matches("172\\.(1[6-9]|2\\d|3[01])\\..*") || host.endsWith(".local")
                || host.equals("::1") || host.equals("[::1]");
    }

    synchronized List<Site> all() {
        List<Site> out = new ArrayList<>();
        out.add(new Site(SELF_ID, "自家 BBS 站", selfUrl, AnsiParser.Encoding.UTF8, true));
        out.add(new Site(PTT_ID, "PTT", PTT_URL, AnsiParser.Encoding.BIG5, true));
        out.addAll(custom);
        return Collections.unmodifiableList(out);
    }

    synchronized Site find(String id) {
        for (Site s : all()) {
            if (s.id.equals(id)) {
                return s;
            }
        }
        return null;
    }

    synchronized Site add(String name, String url, AnsiParser.Encoding enc) throws IOException {
        String err = Site.validate(name, url);
        if (err != null) {
            throw new IllegalArgumentException(err);
        }
        if (custom.size() >= MAX_SITES) {
            throw new IllegalArgumentException("自訂站台最多 " + MAX_SITES + " 個");
        }
        Site s = new Site(UUID.randomUUID().toString(), name.trim(), url.trim(), enc, false);
        custom.add(s);
        try {
            save();
        } catch (IOException e) {
            custom.remove(s);
            throw e;
        }
        return s;
    }

    synchronized Site update(String id, String name, String url, AnsiParser.Encoding enc) throws IOException {
        String err = Site.validate(name, url);
        if (err != null) {
            throw new IllegalArgumentException(err);
        }
        for (int i = 0; i < custom.size(); i++) {
            if (custom.get(i).id.equals(id)) {
                Site before = custom.get(i);
                Site s = new Site(id, name.trim(), url.trim(), enc, false);
                custom.set(i, s);
                try {
                    save();
                } catch (IOException e) {
                    custom.set(i, before);
                    throw e;
                }
                return s;
            }
        }
        throw new IllegalArgumentException("內建站台不能修改");
    }

    synchronized boolean remove(String id) throws IOException {
        for (int i = 0; i < custom.size(); i++) {
            if (custom.get(i).id.equals(id)) {
                Site before = custom.remove(i);
                try {
                    save();
                } catch (IOException e) {
                    custom.add(i, before);
                    throw e;
                }
                return true;
            }
        }
        return false;
    }

    String lastSiteId() {
        return settings == null ? SELF_ID : settings.getString(KEY_LAST, SELF_ID);
    }

    void rememberLast(String id) {
        if (settings == null) {
            return;
        }
        try {
            settings.putString(KEY_LAST, id);
        } catch (IOException ignored) {
            // 記不住上次站台不影響使用
        }
    }

    private void load() {
        custom.clear();
        if (settings == null) {
            return;
        }
        String json = settings.getString(KEY_SITES, null);
        if (json == null || json.isEmpty()) {
            return;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonArray()) {
                return;
            }
            for (JsonElement el : root.getAsJsonArray()) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject o = el.getAsJsonObject();
                String id = str(o, "id");
                String name = str(o, "name");
                String url = str(o, "url");
                if (id == null || Site.validate(name, url) != null || SELF_ID.equals(id) || PTT_ID.equals(id)) {
                    continue;
                }
                custom.add(new Site(id, name.trim(), url.trim(), AnsiParser.Encoding.parse(str(o, "encoding")), false));
            }
        } catch (RuntimeException e) {
            custom.clear();
        }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private void save() throws IOException {
        if (settings == null) {
            return;
        }
        JsonArray arr = new JsonArray();
        for (Site s : custom) {
            JsonObject o = new JsonObject();
            o.addProperty("id", s.id);
            o.addProperty("name", s.name);
            o.addProperty("url", s.url);
            o.addProperty("encoding", s.encoding.label);
            arr.add(o);
        }
        settings.putString(KEY_SITES, new Gson().toJson(arr));
    }
}
