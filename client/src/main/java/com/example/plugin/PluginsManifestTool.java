package com.example.plugin;

import com.example.BuildInfo;
import com.example.ClientUpdatePolicy;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/**
 * 發版用：產生 Release 附的 {@code plugins.json}（#1361）。
 *
 * <pre>
 * java -cp client/target/SysHelper-core.jar com.example.plugin.PluginsManifestTool \
 *   plugins.json https://github.com/p4774756/PunchClock/releases/download/v4.5.0/ \
 *   client/target/SysHelper-core.jar plugins/a/target/syshelper-plugin-a.jar ...
 * </pre>
 *
 * <p>#1543 外掛獨立發版：固定的 {@code plugins} Release 用 {@code merge} 合併清單，
 * 保留其他外掛、只換這次建出的外掛，core 區段照抄最新主程式 Release 的清單。
 * <pre>
 * java -cp SysHelper-core.jar com.example.plugin.PluginsManifestTool merge \
 *   out.json base.json|- core.json https://github.com/p4774756/PunchClock/releases/download/plugins/ \
 *   strict|keep syshelper-plugin-a-1.2.0.jar ...
 * </pre>
 * strict：版號比清單舊、或版號相同但內容不同時失敗（外掛發版用）。
 * keep：遇到這兩種情況保留清單原本的項目（主程式發版順手同步用）。
 */
public final class PluginsManifestTool {

    private PluginsManifestTool() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "merge".equals(args[0])) {
            mergeMain(args);
            return;
        }
        if (args.length < 3) {
            System.err.println("usage: PluginsManifestTool <out.json> <base-url> <core.jar> [plugin.jar...]");
            System.exit(2);
        }
        List<Path> plugins = new ArrayList<>();
        for (int i = 3; i < args.length; i++) {
            plugins.add(Path.of(args[i]));
        }
        String json = build(args[1], Path.of(args[2]), plugins);
        Files.writeString(Path.of(args[0]), json, StandardCharsets.UTF_8);
        System.out.println(json);
    }

    private static void mergeMain(String[] args) throws Exception {
        if (args.length < 6 || !("strict".equals(args[5]) || "keep".equals(args[5]))) {
            System.err.println("usage: PluginsManifestTool merge <out.json> <base.json|-> <core.json> <base-url>"
                    + " <strict|keep> [plugin.jar...]");
            System.exit(2);
        }
        String baseJson = "-".equals(args[2]) || !Files.exists(Path.of(args[2]))
                ? "" : Files.readString(Path.of(args[2]), StandardCharsets.UTF_8);
        String coreJson = Files.readString(Path.of(args[3]), StandardCharsets.UTF_8);
        List<Path> plugins = new ArrayList<>();
        for (int i = 6; i < args.length; i++) {
            plugins.add(Path.of(args[i]));
        }
        String notesDir = System.getProperty("syshelper.notes.dir", "");
        // 已下架外掛清單（scripts/plugins-retired.txt）：合併時從線上清單移除，之後的發版不會再把它們加回來。
        String retiredFile = System.getProperty("syshelper.retired.file", "");
        Set<String> retired = retiredFile.isBlank() ? Set.of()
                : parseRetired(Files.readString(Path.of(retiredFile), StandardCharsets.UTF_8));
        String json = merge(baseJson, coreJson, args[4], "strict".equals(args[5]), plugins,
                notesDir.isBlank() ? null : Path.of(notesDir), retired);
        Files.writeString(Path.of(args[1]), json, StandardCharsets.UTF_8);
        System.out.println(json);
    }

    /**
     * #1543 合併清單：core 取自 {@code coreJson}（最新主程式 Release 的 plugins.json），
     * 外掛從 {@code baseJson}（固定 Release 目前的清單，可為空）開始，再放入這次的 jar。
     */
    static String merge(String baseJson, String coreJson, String baseUrl, boolean strict, List<Path> pluginJars)
            throws IOException {
        return merge(baseJson, coreJson, baseUrl, strict, pluginJars, null);
    }

    /** 單一外掛更新說明的長度上限（字元）；清單檔有大小上限，說明不能撐大它。 */
    static final int MAX_NOTES_CHARS = 600;

    /**
     * #1602 每個外掛各自保留自己最新版的說明：{@code plugins.json} 的外掛項目多一個選填的
     * {@code notes}（繁中條列，換行分隔）。舊版 App 只讀已知欄位，多出來的 {@code notes} 不影響。
     *
     * <p>{@code notesDir} 裡的 {@code <id>@<版號>.md} 會寫進清單中該 id、該版號的項目（覆寫）；
     * 沒有對應檔的項目：被新 jar 換掉的不帶舊說明，原樣保留的項目保留自己的 {@code notes}。
     * 因此外掛發版只動自己那一項，主程式發版（keep）不動任何外掛說明。
     */
    static String merge(String baseJson, String coreJson, String baseUrl, boolean strict, List<Path> pluginJars,
                        Path notesDir) throws IOException {
        return merge(baseJson, coreJson, baseUrl, strict, pluginJars, notesDir, Set.of());
    }

    /**
     * 解析已下架外掛清單：一行一個外掛 id，空行與 {@code #} 開頭的註解忽略（行內 {@code #} 之後也是註解）。
     */
    static Set<String> parseRetired(String text) {
        Set<String> ids = new LinkedHashSet<>();
        if (text == null) {
            return ids;
        }
        for (String line : text.replace("\r\n", "\n").split("\n")) {
            int hash = line.indexOf('#');
            String id = (hash >= 0 ? line.substring(0, hash) : line).trim();
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }
        return ids;
    }

    /**
     * 同上，另外把 {@code retiredIds} 列的外掛從清單移除（外掛已下架，例如桌面穴位外掛改由網站提供）。
     * 只移除清單裡原本的項目；已安裝這個外掛的使用者不受影響（更新流程只看清單裡有的外掛，只是不再有更新）。
     */
    static String merge(String baseJson, String coreJson, String baseUrl, boolean strict, List<Path> pluginJars,
                        Path notesDir, Set<String> retiredIds) throws IOException {
        String base = checkedBase(baseUrl);
        JsonObject coreRoot = object(coreJson, "core 清單");
        if (!coreRoot.has("core") || !coreRoot.get("core").isJsonObject()
                || text(coreRoot.getAsJsonObject("core"), "version").isEmpty()) {
            throw new IOException("core 清單缺少 core.version");
        }
        Map<String, JsonObject> entries = new LinkedHashMap<>();
        if (baseJson != null && !baseJson.isBlank()) {
            JsonObject baseRoot = object(baseJson, "外掛清單");
            if (baseRoot.has("plugins") && baseRoot.get("plugins").isJsonArray()) {
                for (JsonElement el : baseRoot.getAsJsonArray("plugins")) {
                    if (el != null && el.isJsonObject()) {
                        String id = text(el.getAsJsonObject(), "id");
                        if (PluginDescriptor.isValidId(id)) {
                            entries.put(id, el.getAsJsonObject());
                        }
                    }
                }
            }
        }
        if (retiredIds != null) {
            entries.keySet().removeAll(retiredIds);
        }
        List<String> seen = new ArrayList<>();
        for (Path jar : pluginJars) {
            JsonObject fresh = entry(base, jar);
            String id = text(fresh, "id");
            if (seen.contains(id)) {
                throw new IOException("重複的外掛 id：" + id);
            }
            seen.add(id);
            JsonObject old = entries.get(id);
            if (old == null) {
                entries.put(id, fresh);
                continue;
            }
            String newVersion = text(fresh, "version");
            String oldVersion = text(old, "version");
            int cmp = PluginDescriptor.isValidVersion(oldVersion)
                    ? ClientUpdatePolicy.compareSemver(newVersion, oldVersion) : 1;
            if (cmp > 0) {
                entries.put(id, fresh);
            } else if (cmp < 0) {
                if (strict) {
                    throw new IOException("外掛 " + id + " 版號 " + newVersion + " 比清單上的 " + oldVersion
                            + " 舊");
                }
            } else if (!text(fresh, "sha256").equalsIgnoreCase(text(old, "sha256")) && strict) {
                throw new IOException("外掛 " + id + " 版號 " + newVersion
                        + " 沒變但內容不同，請把 syshelper.plugin.version 往上加");
            }
        }
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.add("core", coreRoot.getAsJsonObject("core").deepCopy());
        JsonArray array = new JsonArray();
        for (JsonObject entry : entries.values()) {
            applyNotes(entry, notesDir);
            array.add(entry);
        }
        root.add("plugins", array);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root) + "\n";
    }

    private static void applyNotes(JsonObject entry, Path notesDir) throws IOException {
        if (entry.has("notes") && entry.get("notes").isJsonPrimitive()) {
            String kept = clipNotes(text(entry, "notes"));
            if (kept.isEmpty()) {
                entry.remove("notes");
            } else {
                entry.addProperty("notes", kept);
            }
        } else {
            entry.remove("notes");
        }
        if (notesDir == null) {
            return;
        }
        Path file = notesDir.resolve(text(entry, "id") + "@" + text(entry, "version") + ".md");
        if (!Files.isRegularFile(file)) {
            return;
        }
        String notes = clipNotes(Files.readString(file, StandardCharsets.UTF_8));
        if (notes.isEmpty()) {
            return;
        }
        entry.addProperty("notes", notes);
    }

    /** 整理說明：統一換行、去掉前後空白與空行，超過上限就在行尾截斷。 */
    static String clipNotes(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (String line : raw.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            String t = line.stripTrailing();
            if (t.isBlank()) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(t.strip());
        }
        String text = out.toString();
        if (text.length() <= MAX_NOTES_CHARS) {
            return text;
        }
        String cut = text.substring(0, MAX_NOTES_CHARS);
        int nl = cut.lastIndexOf('\n');
        return (nl > 0 ? cut.substring(0, nl) : cut).strip();
    }

    private static String checkedBase(String baseUrl) throws IOException {
        String base = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
        if (!ClientUpdatePolicy.isAllowedClientUpdateUrl(base + "x")) {
            throw new IOException("base-url 必須是 GitHub Release 下載位址：" + baseUrl);
        }
        return base;
    }

    private static JsonObject object(String json, String label) throws IOException {
        try {
            JsonElement el = JsonParser.parseString(json == null ? "" : json);
            if (el != null && el.isJsonObject()) {
                return el.getAsJsonObject();
            }
        } catch (RuntimeException ignored) {
            // 落到下面
        }
        throw new IOException(label + "格式不對");
    }

    private static String text(JsonObject obj, String key) {
        try {
            return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static JsonObject entry(String base, Path jar) throws IOException {
        PluginDescriptor d = PluginDescriptor.read(jar);
        String file = jar.getFileName().toString();
        JsonObject p = new JsonObject();
        p.addProperty("id", d.id());
        p.addProperty("name", d.name());
        p.addProperty("version", d.version());
        p.addProperty("minCoreVersion", d.minCoreVersion());
        p.addProperty("apiVersion", d.apiVersion());
        p.addProperty("category", d.category().key());
        p.addProperty("file", file);
        p.addProperty("url", base + file);
        p.addProperty("sha256", ClientUpdatePolicy.sha256(jar));
        p.addProperty("size", Files.size(jar));
        return p;
    }

    static String build(String baseUrl, Path coreJar, List<Path> pluginJars) throws IOException {
        String base = checkedBase(baseUrl);
        Properties version = coreVersion(coreJar);
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        JsonObject core = new JsonObject();
        core.addProperty("version", version.getProperty("version", ""));
        core.addProperty("sourceDigest", BuildInfo.normalizeDigest(version.getProperty("sourceDigest")));
        core.addProperty("file", coreJar.getFileName().toString());
        core.addProperty("sha256", ClientUpdatePolicy.sha256(coreJar));
        core.addProperty("size", Files.size(coreJar));
        root.add("core", core);
        JsonArray array = new JsonArray();
        List<String> seen = new ArrayList<>();
        for (Path jar : pluginJars) {
            PluginDescriptor d = PluginDescriptor.read(jar);
            if (seen.contains(d.id())) {
                throw new IOException("重複的外掛 id：" + d.id());
            }
            seen.add(d.id());
            array.add(entry(base, jar));
        }
        root.add("plugins", array);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root) + "\n";
    }

    private static Properties coreVersion(Path coreJar) throws IOException {
        Properties props = new Properties();
        try (JarFile jar = new JarFile(coreJar.toFile())) {
            ZipEntry entry = jar.getEntry("version.properties");
            if (entry == null) {
                throw new IOException("主程式 jar 缺少 version.properties");
            }
            try (InputStream in = jar.getInputStream(entry)) {
                props.load(in);
            }
        }
        return props;
    }
}
