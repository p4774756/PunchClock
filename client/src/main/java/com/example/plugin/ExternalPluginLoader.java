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
import java.util.List;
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

    /**
     * 載入單一 jar（安裝後立即生效用）。已載入同 id、閘門拒絕或載入失敗時不註冊；
     * 失敗時會關閉剛建立的 {@link URLClassLoader}。
     */
    public SingleLoadResult loadJar(Path jar, PluginManager manager, LoadGate gate) {
        Objects.requireNonNull(manager, "manager");
        if (jar == null || !Files.isRegularFile(jar)) {
            return SingleLoadResult.skip("找不到外掛 jar");
        }
        List<Loaded> loaded = new ArrayList<>();
        try {
            String reason = loadOne(jar, manager, loaded, gate);
            if (reason != null) {
                String fileName = jar.getFileName().toString();
                String note = fileName + "：" + reason;
                log.accept("[警告] [外掛] 略過 " + note);
                return SingleLoadResult.skip(reason);
            }
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError && !(t instanceof StackOverflowError)) {
                throw (VirtualMachineError) t;
            }
            String fileName = jar.getFileName().toString();
            String reason = "載入失敗（" + t.getClass().getSimpleName() + "）";
            log.accept("[警告] [外掛] 略過 " + fileName + "：" + reason);
            return SingleLoadResult.skip(reason);
        }
        return SingleLoadResult.ok(loaded.get(0));
    }

    public Result loadAll(PluginManager manager, LoadGate gate) {
        Objects.requireNonNull(manager, "manager");
        List<Loaded> loaded = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (Path jar : listJars(dir)) {
            String fileName = jar.getFileName().toString();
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
        PluginDescriptor descriptor;
        try {
            descriptor = PluginDescriptor.read(jar);
        } catch (IOException e) {
            return e.getMessage() == null ? "無法讀取外掛清單" : e.getMessage();
        }
        if (gate != null && !gate.allow(descriptor)) {
            return "尚未核准安裝";
        }
        String compat = incompatibility(descriptor);
        if (compat != null) {
            return compat;
        }
        if (manager.find(descriptor.id()) != null) {
            return "外掛 " + descriptor.id() + " 已載入，略過重複的 jar";
        }
        URLClassLoader loader;
        try {
            loader = new URLClassLoader("plugin-" + descriptor.id(), new URL[]{jar.toUri().toURL()}, parent);
        } catch (IOException e) {
            return "無法開啟 jar";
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
            return "外掛類別無法建立（" + e.getClass().getSimpleName() + "）";
        }
        if (plugin == null) {
            closeQuietly(loader);
            return "jar 內沒有登記外掛類別";
        }
        if (!descriptor.id().equals(plugin.id())) {
            closeQuietly(loader);
            return "清單 id（" + descriptor.id() + "）與外掛 id（" + plugin.id() + "）不一致";
        }
        if (!manager.register(plugin)) {
            closeQuietly(loader);
            return "外掛 " + descriptor.id() + " 無法註冊";
        }
        manager.setCategory(descriptor.id(), descriptor.category());
        loaded.add(new Loaded(descriptor, plugin, jar));
        log.accept("[外掛] 已載入 " + descriptor.name() + " v" + descriptor.version());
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
