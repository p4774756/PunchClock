package com.example.plugin;

import com.example.ClientUpdatePolicy;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * 從外掛資料夾載入外部外掛 jar（#1361）。
 *
 * <p>每顆 jar 先讀清單（{@link PluginDescriptor}）：id 不合法、外掛 API 太新、主程式太舊、
 * 同 id 已載入的 jar 都直接略過，不建立類別載入器。通過的 jar 用獨立的 {@link URLClassLoader}
 * （父載入器是主程式，所以外掛可以用主程式的 UI 元件）加 {@link ServiceLoader} 找出外掛類別，
 * 再交給 {@link PluginManager#register}。任何錯誤都只留一行提示，不跳視窗、不拖垮主程式。
 */
public final class ExternalPluginLoader {

    /** 開發時主程式版號是 pom 的 4.0.0；設這個系統屬性就不檢查最低主程式版本。 */
    public static final String IGNORE_MIN_CORE_PROPERTY = "syshelper.plugins.ignoreMinCore";

    /** 成功載入的外掛。 */
    public static final class Loaded {
        private final PluginDescriptor descriptor;
        private final SysHelperPlugin plugin;
        private final Path jar;

        Loaded(PluginDescriptor descriptor, SysHelperPlugin plugin, Path jar) {
            this.descriptor = descriptor;
            this.plugin = plugin;
            this.jar = jar;
        }

        public PluginDescriptor descriptor() {
            return descriptor;
        }

        public SysHelperPlugin plugin() {
            return plugin;
        }

        public Path jar() {
            return jar;
        }
    }

    /** 載入結果：成功的外掛與被略過的提示（白話，一顆 jar 一行）。 */
    public static final class Result {
        private final List<Loaded> loaded;
        private final List<String> skipped;

        Result(List<Loaded> loaded, List<String> skipped) {
            this.loaded = Collections.unmodifiableList(loaded);
            this.skipped = Collections.unmodifiableList(skipped);
        }

        public List<Loaded> loaded() {
            return loaded;
        }

        public List<String> skipped() {
            return skipped;
        }
    }

    private final Path dir;
    private final String coreVersion;
    private final int hostApiVersion;
    private final ClassLoader parent;
    private final Consumer<String> log;
    private final boolean ignoreMinCore;

    public ExternalPluginLoader(Path dir, String coreVersion, ClassLoader parent, Consumer<String> log) {
        this(dir, coreVersion, PluginManager.HOST_API_VERSION, parent, log,
                Boolean.getBoolean(IGNORE_MIN_CORE_PROPERTY));
    }

    ExternalPluginLoader(Path dir, String coreVersion, int hostApiVersion, ClassLoader parent,
                         Consumer<String> log, boolean ignoreMinCore) {
        this.dir = dir;
        this.coreVersion = coreVersion == null ? "" : coreVersion.trim();
        this.hostApiVersion = hostApiVersion;
        this.parent = parent == null ? ExternalPluginLoader.class.getClassLoader() : parent;
        this.log = Objects.requireNonNull(log, "log");
        this.ignoreMinCore = ignoreMinCore;
    }

    /** 外掛資料夾裡的 {@code *.jar}（依檔名排序；不含暫存檔）。資料夾不存在時回空清單。 */
    public static List<Path> listJars(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return List.of();
        }
        List<Path> jars = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".jar") && !name.startsWith(".");
                    })
                    .forEach(jars::add);
        } catch (IOException e) {
            return List.of();
        }
        jars.sort(Path::compareTo);
        return jars;
    }

    /** 是否載入該外掛 id；回 false 時略過 jar（例如自製外掛尚未核准）。 */
  public interface LoadGate {
        boolean allow(PluginDescriptor descriptor);
    }

    public Result loadAll(PluginManager manager) {
        return loadAll(manager, null);
    }

    /** 單一 jar 載入結果；失敗時 {@link #skipReason()} 有值。 */
    public static final class SingleLoadResult {
        private final Loaded loaded;
        private final String skipReason;

        private SingleLoadResult(Loaded loaded, String skipReason) {
            this.loaded = loaded;
            this.skipReason = skipReason;
        }

        public static SingleLoadResult ok(Loaded loaded) {
            return new SingleLoadResult(loaded, null);
        }

        public static SingleLoadResult skip(String reason) {
            return new SingleLoadResult(null, reason == null ? "" : reason);
        }

        public boolean success() {
            return loaded != null;
        }

        public Loaded loaded() {
            return loaded;
        }

        public String skipReason() {
            return skipReason;
        }
    }

    /** 已開啟類別載入器並建立實例、但尚未註冊到 {@link PluginManager} 的外掛（熱更新先驗證再停舊版用）。 */
    public static final class PreparedPlugin {
        private final PluginDescriptor descriptor;
        private final SysHelperPlugin plugin;
        private final Path jar;
        private final URLClassLoader loader;

        PreparedPlugin(PluginDescriptor descriptor, SysHelperPlugin plugin, Path jar, URLClassLoader loader) {
            this.descriptor = descriptor;
            this.plugin = plugin;
            this.jar = jar;
            this.loader = loader;
        }

        public PluginDescriptor descriptor() {
            return descriptor;
        }

        public SysHelperPlugin plugin() {
            return plugin;
        }

        public Path jar() {
            return jar;
        }

        public URLClassLoader loader() {
            return loader;
        }

        public void close() {
            closeQuietly(loader);
        }
    }

    /** 預先載入結果；失敗時 {@link #skipReason()} 有值，且不會留下開啟中的 {@link URLClassLoader}。 */
    public static final class PrepareResult {
        private final PreparedPlugin prepared;
        private final String skipReason;

        private PrepareResult(PreparedPlugin prepared, String skipReason) {
            this.prepared = prepared;
            this.skipReason = skipReason;
        }

        static PrepareResult ok(PreparedPlugin prepared) {
            return new PrepareResult(prepared, null);
        }

        static PrepareResult skip(String reason) {
            return new PrepareResult(null, reason == null ? "" : reason);
        }

        public boolean success() {
            return prepared != null;
        }

        public PreparedPlugin prepared() {
            return prepared;
        }

        public String skipReason() {
            return skipReason;
        }
    }

    /**
     * 預先驗證 jar、建立獨立 {@link URLClassLoader} 並實例化外掛，但不碰 {@link PluginManager}。
     * 熱更新時可先呼叫此方法確認新版可用，再停用並卸載舊版。
     */
    public PrepareResult prepareJar(Path jar, LoadGate gate) {
        if (jar == null || !Files.isRegularFile(jar)) {
            return PrepareResult.skip("找不到外掛 jar");
        }
        try {
            PluginDescriptor descriptor;
            try {
                descriptor = PluginDescriptor.read(jar);
            } catch (IOException e) {
                return PrepareResult.skip(e.getMessage() == null ? "無法讀取外掛清單" : e.getMessage());
            }
            if (gate != null && !gate.allow(descriptor)) {
                return PrepareResult.skip("尚未核准安裝");
            }
            String compat = incompatibility(descriptor);
            if (compat != null) {
                return PrepareResult.skip(compat);
            }
            URLClassLoader loader;
            try {
                loader = new URLClassLoader("plugin-" + descriptor.id(), new URL[]{jar.toUri().toURL()}, parent);
            } catch (IOException e) {
                return PrepareResult.skip("無法開啟 jar");
            }
            SysHelperPlugin plugin = null;
            try {
                Iterator<SysHelperPlugin> it = ServiceLoader.load(SysHelperPlugin.class, loader).iterator();
                while (it.hasNext()) {
                    SysHelperPlugin candidate = it.next();
                    // 父載入器（主程式）登記的服務不算這顆 jar 的。
                    if (candidate.getClass().getClassLoader() == loader) {
                        plugin = candidate;
                        break;
                    }
                }
            } catch (java.util.ServiceConfigurationError | RuntimeException | LinkageError e) {
                closeQuietly(loader);
                return PrepareResult.skip("外掛類別無法建立（" + e.getClass().getSimpleName() + "）");
            }
            if (plugin == null) {
                closeQuietly(loader);
                return PrepareResult.skip("jar 內沒有登記外掛類別");
            }
            if (!descriptor.id().equals(plugin.id())) {
                closeQuietly(loader);
                return PrepareResult.skip("清單 id（" + descriptor.id() + "）與外掛 id（" + plugin.id() + "）不一致");
            }
            if (plugin.apiVersion() < 1 || plugin.apiVersion() > hostApiVersion) {
                closeQuietly(loader);
                return PrepareResult.skip("需要外掛 API v" + plugin.apiVersion() + "，主程式為 v" + hostApiVersion + "，請更新主程式");
            }
            return PrepareResult.ok(new PreparedPlugin(descriptor, plugin, jar, loader));
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError && !(t instanceof StackOverflowError)) {
                throw (VirtualMachineError) t;
            }
            return PrepareResult.skip("載入失敗（" + t.getClass().getSimpleName() + "）");
        }
    }

    /** 把 {@link #prepareJar} 準備好的外掛註冊到 {@link PluginManager}，並記錄其類別載入器與 jar 路徑。 */
    public SingleLoadResult registerPrepared(PreparedPlugin prepared, PluginManager manager) {
        Objects.requireNonNull(prepared, "prepared");
        Objects.requireNonNull(manager, "manager");
        String id = prepared.descriptor().id();
        if (manager.find(id) != null) {
            prepared.close();
            return SingleLoadResult.skip("外掛 " + id + " 已載入，略過重複的 jar");
        }
        if (!manager.register(prepared.plugin())) {
            prepared.close();
            return SingleLoadResult.skip("外掛 " + id + " 無法註冊");
        }
        manager.setCategory(id, prepared.descriptor().category());
        manager.setClassLoader(id, prepared.loader());
        manager.setLoadedJar(id, prepared.jar());
        log.accept("[外掛] 已載入 " + prepared.descriptor().name() + " v" + prepared.descriptor().version());
        return SingleLoadResult.ok(new Loaded(prepared.descriptor(), prepared.plugin(), prepared.jar()));
    }

    /**
     * 載入單一 jar（安裝後立即生效用）。已載入同 id、閘門拒絕或載入失敗時不註冊；
     * 失敗時會關閉剛建立的 {@link URLClassLoader}。
     */
    public SingleLoadResult loadJar(Path jar, PluginManager manager, LoadGate gate) {
        Objects.requireNonNull(manager, "manager");
        PrepareResult prep = prepareJar(jar, gate);
        if (!prep.success()) {
            String fileName = jar == null ? "(null)" : jar.getFileName().toString();
            log.accept("[警告] [外掛] 略過 " + fileName + "：" + prep.skipReason());
            return SingleLoadResult.skip(prep.skipReason());
        }
        SingleLoadResult result = registerPrepared(prep.prepared(), manager);
        if (!result.success()) {
            log.accept("[警告] [外掛] 略過 " + jar.getFileName() + "：" + result.skipReason());
        }
        return result;
    }

    public Result loadAll(PluginManager manager, LoadGate gate) {
        Objects.requireNonNull(manager, "manager");
        List<Loaded> loaded = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        // 同 id 若有多個 jar（例如舊版尚未清掉），依版號與修改時間先挑最新版，避免字母序載到舊版。
        Map<String, Path> preferredById = new LinkedHashMap<>();
        Map<String, PluginDescriptor> preferredDesc = new LinkedHashMap<>();
        List<Path> allJars = listJars(dir);
        for (Path jar : allJars) {
            try {
                PluginDescriptor d = PluginDescriptor.read(jar);
                String id = d.id();
                Path existing = preferredById.get(id);
                if (existing == null || PluginFolder.isBetterCandidate(d, jar, preferredDesc.get(id), existing)) {
                    preferredById.put(id, jar);
                    preferredDesc.put(id, d);
                }
            } catch (IOException ignored) {
                // 讀不到清單的 jar 留給 loadOne 產生略過訊息
            }
        }
        for (Path jar : allJars) {
            String fileName = jar.getFileName().toString();
            try {
                PluginDescriptor d = PluginDescriptor.read(jar);
                Path winner = preferredById.get(d.id());
                if (winner != null && !winner.equals(jar)) {
                    String note = fileName + "：已有較新版 jar（" + winner.getFileName() + "），略過舊檔";
                    skipped.add(note);
                    log.accept("[警告] [外掛] 略過 " + note);
                    continue;
                }
            } catch (IOException ignored) {
                // 交給 loadOne 回報
            }
            String reason;
            try {
                reason = loadOne(jar, manager, loaded, gate);
            } catch (Throwable t) { // LinkageError 等：壞掉的 jar 不能拖垮主程式
                if (t instanceof VirtualMachineError && !(t instanceof StackOverflowError)) {
                    throw (VirtualMachineError) t;
                }
                reason = "載入失敗（" + t.getClass().getSimpleName() + "）";
            }
            if (reason != null) {
                String note = fileName + "：" + reason;
                skipped.add(note);
                log.accept("[警告] [外掛] 略過 " + note);
            }
        }
        return new Result(loaded, skipped);
    }

    /** @return null 表示成功；否則是略過原因 */
    private String loadOne(Path jar, PluginManager manager, List<Loaded> loaded, LoadGate gate) {
        PrepareResult prep = prepareJar(jar, gate);
        if (!prep.success()) {
            return prep.skipReason();
        }
        SingleLoadResult registered = registerPrepared(prep.prepared(), manager);
        if (!registered.success()) {
            return registered.skipReason();
        }
        loaded.add(registered.loaded());
        return null;
    }

    /** 清單層級的相容性檢查；相容回 null。 */
    String incompatibility(PluginDescriptor descriptor) {
        if (descriptor.apiVersion() < 1 || descriptor.apiVersion() > hostApiVersion) {
            return "需要外掛 API v" + descriptor.apiVersion() + "，主程式為 v" + hostApiVersion + "，請更新主程式";
        }
        if (!isCoreNewEnough(coreVersion, descriptor.minCoreVersion(), ignoreMinCore)) {
            return "需要主程式 v" + descriptor.minCoreVersion() + " 以上（目前 v" + coreVersion + "）";
        }
        return null;
    }

    static boolean isCoreNewEnough(String coreVersion, String minCoreVersion, boolean ignoreMinCore) {
        if (ignoreMinCore || minCoreVersion == null || minCoreVersion.isBlank()) {
            return true;
        }
        if (coreVersion == null || !PluginDescriptor.isValidVersion(coreVersion.trim())) {
            return true; // 開發版（dev）不擋
        }
        return ClientUpdatePolicy.compareSemver(coreVersion.trim(), minCoreVersion.trim()) >= 0;
    }

    private static void closeQuietly(URLClassLoader loader) {
        try {
            loader.close();
        } catch (IOException ignored) {
            // ignore
        }
    }
}
