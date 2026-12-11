package com.example.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;

/**
 * 外掛 jar 內的清單（{@value PluginApi#MANIFEST_PATH}，UTF-8）：id、名稱、版本、最低主程式版本、外掛 API 版本、選填的分類（#1728）。
 * 主程式先讀這份清單判斷相容性，不相容的 jar 不會載入任何類別（#1361）。
 */
public final class PluginDescriptor {

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final Pattern VERSION_PATTERN = Pattern.compile("\\d+\\.\\d+\\.\\d+");

    private final String id;
    private final String name;
    private final String version;
    private final String minCoreVersion;
    private final int apiVersion;
    /** #1728 清單宣告的分類代號（tools／social／games）；沒填或不認得就是空字串，分類改走 {@link #category()} 的預設。 */
    private final String declaredCategory;

    public PluginDescriptor(String id, String name, String version, String minCoreVersion, int apiVersion) {
        this(id, name, version, minCoreVersion, apiVersion, "");
    }

    public PluginDescriptor(String id, String name, String version, String minCoreVersion, int apiVersion,
                            String category) {
        PluginCategory parsed = PluginCategory.fromKey(category);
        this.declaredCategory = parsed == null ? "" : parsed.key();
        this.id = Objects.requireNonNull(id, "id");
        this.name = name == null || name.isBlank() ? id : name;
        this.version = Objects.requireNonNull(version, "version");
        this.minCoreVersion = minCoreVersion == null ? "" : minCoreVersion;
        this.apiVersion = apiVersion;
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String version() {
        return version;
    }

    public String minCoreVersion() {
        return minCoreVersion;
    }

    public int apiVersion() {
        return apiVersion;
    }

    /** 清單裡宣告的分類代號；沒宣告（或值不認得）回空字串。 */
    public String declaredCategory() {
        return declaredCategory;
    }

    /** #1728 外掛分類：清單有宣告就用，否則依已知既有外掛 id 的預設，其餘歸「工具」。 */
    public PluginCategory category() {
        return PluginCategory.resolve(declaredCategory, id);
    }

    public static boolean isValidId(String id) {
        return id != null && ID_PATTERN.matcher(id).matches();
    }

    public static boolean isValidVersion(String version) {
        return version != null && VERSION_PATTERN.matcher(version).matches();
    }

    /** 從 jar 讀清單；沒有清單或格式錯誤時丟 {@link IOException}（訊息已是白話）。 */
    public static PluginDescriptor read(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            ZipEntry entry = file.getEntry(PluginApi.MANIFEST_PATH);
            if (entry == null) {
                throw new IOException("缺少外掛清單");
            }
            try (InputStream in = file.getInputStream(entry)) {
                return parse(in);
            }
        } catch (java.util.zip.ZipException e) {
            throw new IOException("jar 檔損壞", e);
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("jar 檔損壞", e);
        }
    }

    public static PluginDescriptor parse(InputStream in) throws IOException {
        Properties props = new Properties();
        try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IllegalArgumentException e) {
            throw new IOException("外掛清單格式錯誤", e);
        }
        String id = trim(props.getProperty("id"));
        if (!isValidId(id)) {
            throw new IOException("外掛清單的 id 不合法：" + id);
        }
        String version = trim(props.getProperty("version"));
        if (!isValidVersion(version)) {
            throw new IOException("外掛清單的版本不合法：" + version);
        }
        String minCore = trim(props.getProperty("minCoreVersion"));
        if (!minCore.isEmpty() && !isValidVersion(minCore)) {
            throw new IOException("外掛清單的最低主程式版本不合法：" + minCore);
        }
        int api;
        try {
            api = Integer.parseInt(trim(props.getProperty("apiVersion", "1")));
        } catch (NumberFormatException e) {
            throw new IOException("外掛清單的 apiVersion 不合法", e);
        }
        return new PluginDescriptor(id, trim(props.getProperty("name")), version, minCore, api,
                trim(props.getProperty("category")));
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    public String toString() {
        return id + " v" + version;
    }
}
