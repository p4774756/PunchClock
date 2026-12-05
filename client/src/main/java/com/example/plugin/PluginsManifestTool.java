package com.example.plugin;

import com.example.BuildInfo;
import com.example.ClientUpdatePolicy;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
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
 */
public final class PluginsManifestTool {

    private PluginsManifestTool() {
    }

    public static void main(String[] args) throws Exception {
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

    static String build(String baseUrl, Path coreJar, List<Path> pluginJars) throws IOException {
        String base = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
        if (!ClientUpdatePolicy.isAllowedClientUpdateUrl(base + "x")) {
            throw new IOException("base-url 必須是 GitHub Release 下載位址：" + baseUrl);
        }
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
            String file = jar.getFileName().toString();
            JsonObject p = new JsonObject();
            p.addProperty("id", d.id());
            p.addProperty("name", d.name());
            p.addProperty("version", d.version());
            p.addProperty("minCoreVersion", d.minCoreVersion());
            p.addProperty("apiVersion", d.apiVersion());
            p.addProperty("file", file);
            p.addProperty("url", base + file);
            p.addProperty("sha256", ClientUpdatePolicy.sha256(jar));
            p.addProperty("size", Files.size(jar));
            array.add(p);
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
