package com.example.plugin.shatteredpd;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/** 讀 GitHub「最新 Release」的附檔清單，並依遊戲給的檔名規則挑出這個平台要下載的那一個。 */
final class GithubReleases {

    /** 一個 Release：tag 與附檔。 */
    static final class Release {
        final String tag;
        final List<ReleaseAsset> assets;

        Release(String tag, List<ReleaseAsset> assets) {
            this.tag = tag == null ? "" : tag;
            this.assets = Collections.unmodifiableList(new ArrayList<>(assets));
        }
    }

    /** 挑好的下載：版本、檔名、網址。 */
    static final class Pick {
        final String tag;
        final ReleaseAsset asset;

        Pick(String tag, ReleaseAsset asset) {
            this.tag = tag;
            this.asset = asset;
        }
    }

    private GithubReleases() {
    }

    static String latestApiUrl(String repo) {
        return "https://api.github.com/repos/" + repo + "/releases/latest";
    }

    static String latestDownloadUrl(String repo, String assetName) {
        return "https://github.com/" + repo + "/releases/latest/download/" + assetName;
    }

    static Release parse(String json) throws IOException {
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            String tag = o.has("tag_name") && !o.get("tag_name").isJsonNull() ? o.get("tag_name").getAsString() : "";
            List<ReleaseAsset> out = new ArrayList<>();
            JsonElement a = o.get("assets");
            if (a != null && a.isJsonArray()) {
                for (JsonElement e : (JsonArray) a) {
                    JsonObject x = e.getAsJsonObject();
                    out.add(new ReleaseAsset(str(x, "name"), str(x, "browser_download_url"),
                            x.has("size") ? x.get("size").getAsLong() : -1, str(x, "digest")));
                }
            }
            return new Release(tag, out);
        } catch (RuntimeException e) {
            throw new IOException("GitHub 回應格式不正確", e);
        }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    /** 依 {@code patterns} 的先後挑第一個符合的附檔；都沒有回傳 null。 */
    static ReleaseAsset pickAsset(List<ReleaseAsset> assets, List<String> patterns) {
        for (String p : patterns) {
            Pattern re = Pattern.compile(p, Pattern.CASE_INSENSITIVE);
            for (ReleaseAsset a : assets) {
                if (re.matcher(a.name).matches()) {
                    return a;
                }
            }
        }
        return null;
    }

    /**
     * 找這款遊戲在這個平台要下載的檔案：先問 GitHub API；API 失敗（例如被限流、公司網路擋 API）時改用固定檔名的
     * {@code releases/latest/download/} 網址。平台不支援時丟出說明。
     */
    static Pick resolve(NativeGameDescriptor game, Platform platform, Net net) throws IOException {
        return resolve(game, platform, net, CancelToken.NONE);
    }

    /** 同上，可取消（#1724）：取消後不再改試備援網址，直接丟 {@link CancelToken.Cancelled}。 */
    static Pick resolve(NativeGameDescriptor game, Platform platform, Net net, CancelToken cancel) throws IOException {
        cancel.throwIfCancelled();
        List<String> patterns = game.assetPatterns(platform);
        if (patterns.isEmpty()) {
            throw new IOException(game.engineName() + " 沒有 " + platform.label + " 版本");
        }
        IOException apiError;
        try {
            Release r = parse(net.text(latestApiUrl(game.releaseRepo()), cancel));
            ReleaseAsset a = pickAsset(r.assets, patterns);
            if (a != null && !a.url.isEmpty()) {
                return new Pick(r.tag, a);
            }
            apiError = new IOException("最新版 " + r.tag + " 沒有 " + platform.label + " 的檔案");
        } catch (CancelToken.Cancelled e) {
            throw e;
        } catch (IOException e) {
            if (cancel.isCancelled()) {
                throw cancel.translate(e);
            }
            apiError = e;
        }
        cancel.throwIfCancelled();
        String fallback = game.fallbackAssetName(platform);
        if (fallback == null) {
            throw apiError;
        }
        if (fallback.startsWith("https://")) {
            // 固定版本的完整網址（檔名含版本號、latest/download 對不到時用，#1700）
            String name = fallback.substring(fallback.lastIndexOf('/') + 1);
            return new Pick(tagOf(fallback), new ReleaseAsset(name, fallback, -1, game.fallbackDigest(platform)));
        }
        return new Pick("latest", new ReleaseAsset(fallback, latestDownloadUrl(game.releaseRepo(), fallback), -1));
    }

    /** {@code .../releases/download/<tag>/<檔名>} 裡的 tag；對不到回傳 latest。 */
    static String tagOf(String url) {
        String marker = "/releases/download/";
        int i = url.indexOf(marker);
        if (i < 0) {
            return "latest";
        }
        String rest = url.substring(i + marker.length());
        int slash = rest.indexOf('/');
        return slash <= 0 ? "latest" : rest.substring(0, slash);
    }
}
