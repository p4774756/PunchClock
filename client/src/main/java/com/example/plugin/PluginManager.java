package com.example.plugin;

import javax.swing.JComponent;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * 外掛註冊、排序、相容性檢查與生命週期管理。
 *
 * <p>核心分頁（排程、好友與傳檔）由主程式直接 {@link #register}；
 * 工具類外掛是 {@code ~/.punchclock/plugins/*.jar}，由 {@link ExternalPluginLoader} 載入後註冊（#1361）。
 */
public final class PluginManager {

    /** 目前主程式提供的外掛 API 版本。外掛的 {@link SysHelperPlugin#apiVersion()} 必須在 1 到這個值之間。 */
    public static final int HOST_API_VERSION = PluginApi.VERSION;

    private final Consumer<String> log;
    private final Map<String, SysHelperPlugin> registered = new LinkedHashMap<>();
    private final List<SysHelperPlugin> started = new ArrayList<>();
    private final java.util.Set<String> failedPanels = new java.util.HashSet<>();
    /** 已建立的分頁：執行中載入外掛後重排分頁時沿用，不重複呼叫 createPanel。 */
    private final Map<String, JComponent> createdPanels = new LinkedHashMap<>();
    private final Set<String> disabled = new TreeSet<>();
    private final Map<String, PluginCategory> categories = new java.util.HashMap<>();
    private List<SysHelperPlugin> ordered = Collections.emptyList();
    /** #1581 外掛 API v5 的共用服務；沒設定（測試）時外掛直接拿到主程式給的 context。 */
    private PluginHostServices services;
    private final Map<String, ScopedPluginContext> scoped = new LinkedHashMap<>();
    private final Map<String, URLClassLoader> classLoaders = new LinkedHashMap<>();
    private final Map<String, Path> loadedJars = new LinkedHashMap<>();

    public PluginManager(Consumer<String> log) {
        this.log = Objects.requireNonNull(log, "log");
    }

    /** #1581 啟用外掛 API v5 服務：之後每個外掛拿到自己的 {@link ScopedPluginContext}。 */
    public void setHostServices(PluginHostServices services) {
        this.services = services;
    }

    /** 給這個外掛的 context：有 v5 服務時每個外掛一份（同一外掛永遠同一份），否則原樣傳回。 */
    PluginContext contextFor(PluginContext base, SysHelperPlugin plugin) {
        if (services == null || base == null) {
            return base;
        }
        ScopedPluginContext c = scoped.get(plugin.id());
        if (c == null) {
            c = new ScopedPluginContext(base, plugin.id(), services);
            scoped.put(plugin.id(), c);
        }
        return c;
    }

    /**
     * 註冊一個外掛。id 重複或 API 版本不相容時略過並寫日誌。
     *
     * @return 是否成功註冊
     */
    public boolean register(SysHelperPlugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        String id = plugin.id();
        if (id == null || id.isBlank()) {
            log.accept("[警告] [外掛] 略過沒有 id 的外掛：" + plugin.getClass().getName());
            return false;
        }
        if (plugin.apiVersion() < 1 || plugin.apiVersion() > HOST_API_VERSION) {
            log.accept("[警告] [外掛] 略過 " + id + "：需要外掛 API v" + plugin.apiVersion()
                    + "，主程式為 v" + HOST_API_VERSION);
            return false;
        }
        if (registered.containsKey(id)) {
            log.accept("[警告] [外掛] 略過重複的外掛 id：" + id);
            return false;
        }
        registered.put(id, plugin);
        ordered = sortedByTabOrder();
        return true;
    }

    /**
     * 用 {@link ServiceLoader} 從指定載入器找外掛並逐一 {@link #register}（測試用；
     * 正式的外部 jar 載入走 {@link ExternalPluginLoader}，會先檢查清單）。
     *
     * @return 成功註冊的外掛數
     */
    public int discover(ClassLoader loader) {
        int count = 0;
        java.util.Iterator<SysHelperPlugin> it = ServiceLoader.load(SysHelperPlugin.class, loader).iterator();
        while (true) {
            try {
                if (!it.hasNext()) {
                    break;
                }
                if (register(it.next())) {
                    count++;
                }
            } catch (java.util.ServiceConfigurationError | RuntimeException e) {
                log.accept("[警告] [外掛] 無法載入外掛：" + e);
            }
        }
        return count;
    }

    /** 依 {@link SysHelperPlugin#tabOrder()} 排序的外掛（相同值保留註冊順序）。 */
    public List<SysHelperPlugin> plugins() {
        return ordered;
    }

    /** #1728 外掛清單宣告的分類（載入 jar 時記下）；沒記錄的外掛走 id 預設。 */
    public void setCategory(String id, PluginCategory category) {
        if (id != null && category != null) {
            categories.put(id, category);
        }
    }

    /** #1728 外掛所屬分類：jar 清單宣告的，否則依已知外掛 id 的預設，其餘歸「工具」。 */
    public PluginCategory categoryOf(String id) {
        PluginCategory known = id == null ? null : categories.get(id);
        return known != null ? known : PluginCategory.fallbackForId(id);
    }

    public SysHelperPlugin find(String id) {
        return registered.get(id);
    }

    /** 記錄外部外掛的 {@link URLClassLoader}，卸載或熱更新時關閉以釋放 jar 鎖定。 */
    public void setClassLoader(String id, URLClassLoader loader) {
        if (id == null) {
            return;
        }
        if (loader == null) {
            classLoaders.remove(id);
        } else {
            classLoaders.put(id, loader);
        }
    }

    public URLClassLoader classLoaderOf(String id) {
        return id == null ? null : classLoaders.get(id);
    }

    /** 記錄外部外掛目前載入的 jar 路徑（熱更新失敗回退與清理舊檔用）。 */
    public void setLoadedJar(String id, Path jar) {
        if (id == null) {
            return;
        }
        if (jar == null) {
            loadedJars.remove(id);
        } else {
            loadedJars.put(id, jar);
        }
    }

    public Path loadedJarOf(String id) {
        return id == null ? null : loadedJars.get(id);
    }

    public boolean isStarted(String id) {
        SysHelperPlugin plugin = find(id);
        return plugin != null && started.contains(plugin);
    }

    public boolean hasFailedPanel(String id) {
        return id != null && failedPanels.contains(id);
    }

    /**
     * 卸載單一外掛（熱更新用）：呼叫 {@link SysHelperPlugin#onStop()}、關閉它的 {@link ScopedPluginContext}、
     * 丟棄舊分頁快取、移出註冊表並關閉它的 {@link URLClassLoader}。保留使用者的停用（隱藏分頁）偏好。
     *
     * @return 有找到並卸載回 {@code true}
     */
    public boolean unload(String id) {
        if (id == null) {
            return false;
        }
        SysHelperPlugin plugin = registered.remove(id);
        if (plugin == null) {
            return false;
        }
        ordered = sortedByTabOrder();
        if (started.remove(plugin)) {
            try {
                plugin.onStop();
            } catch (RuntimeException | LinkageError e) {
                log.accept("[錯誤] [外掛] " + id + " 停止失敗：" + e);
            }
        }
        ScopedPluginContext c = scoped.remove(id);
        if (c != null) {
            c.close();
        }
        createdPanels.remove(id);
        failedPanels.remove(id);
        categories.remove(id);
        loadedJars.remove(id);
        URLClassLoader loader = classLoaders.remove(id);
        if (loader != null) {
            try {
                loader.close();
            } catch (IOException e) {
                log.accept("[警告] [外掛] 無法關閉 " + id + " 的類別載入器：" + e.getMessage());
            }
        }
        return true;
    }

    /**
     * 呼叫每個外掛的 {@link SysHelperPlugin#createPanel} 取得分頁。
     * 非核心外掛建立失敗會被略過；核心外掛（{@link SysHelperPlugin#essential()}）則丟出例外。
     */
    public List<PluginTabs.Entry> createTabs(PluginContext context) {
        List<PluginTabs.Entry> tabs = new ArrayList<>();
        for (SysHelperPlugin plugin : ordered) {
            if (!hasTab(plugin)) {
                continue;
            }
            if (failedPanels.contains(plugin.id())) {
                continue;
            }
            try {
                JComponent panel = createdPanels.get(plugin.id());
                if (panel == null) {
                    panel = plugin.createPanel(contextFor(context, plugin));
                    if (panel == null) {
                        throw new IllegalStateException("createPanel 回傳 null");
                    }
                    createdPanels.put(plugin.id(), panel);
                }
                tabs.add(new PluginTabs.Entry(plugin.id(), plugin.displayName(), plugin.tooltip(),
                        plugin.tabOrder(), plugin.fillsHeight(), panel));
            } catch (RuntimeException | LinkageError e) {
                if (plugin.essential()) {
                    throw e;
                }
                failedPanels.add(plugin.id());
                log.accept("[錯誤] [外掛] " + plugin.id() + " 建立分頁失敗，已略過：" + e);
            }
        }
        return tabs;
    }

    /**
     * 使用者是否讓這個外掛顯示。沒登記過的 id（含首頁、日誌、設定等核心分頁）一律回傳 {@code true}。
     *
     * <p>「停用」只代表隱藏分頁入口：外掛仍會建立分頁、照常 {@link #startAll}／{@link #stopAll}，
     * 背景功能（排程、傳檔）不會中斷，所以開關可以隨時來回切換，不會有重複啟動或停止的問題。
     */
    public boolean isEnabled(String id) {
        return id == null || !disabled.contains(id);
    }

    /**
     * 啟用或停用已登記的外掛。可重複呼叫；狀態沒變就回傳 {@code false}。
     * 沒登記的 id（含核心分頁）一律略過，不會被停用。
     *
     * @return 狀態是否真的改變
     */
    public boolean setEnabled(String id, boolean enabled) {
        if (id == null || !registered.containsKey(id)) {
            return false;
        }
        return enabled ? disabled.remove(id) : disabled.add(id);
    }

    /**
     * 把 id 從停用清單拿掉，即使它還沒登記（剛下載、尚未載入的外掛）；{@link #setEnabled} 對沒登記的 id 不動作。
     *
     * @return 清單是否真的改變
     */
    public boolean forgetDisabled(String id) {
        return id != null && disabled.remove(id);
    }

    /**
     * 整批取代停用清單（啟動時從設定檔載入）。核心分頁 id 與空白會被濾掉；
     * 目前沒登記的 id 仍保留，之後外掛回來時維持使用者原本的選擇。
     */
    public void setDisabledIds(Collection<String> ids) {
        disabled.clear();
        if (ids == null) {
            return;
        }
        for (String id : ids) {
            if (id == null) {
                continue;
            }
            String trimmed = id.trim();
            if (trimmed.isEmpty() || isCoreTabId(trimmed)) {
                continue;
            }
            disabled.add(trimmed);
        }
    }

    /** 目前被停用的外掛 id（排序後的唯讀複本），用來寫入設定檔。 */
    public Set<String> disabledIds() {
        return Collections.unmodifiableSet(new TreeSet<>(disabled));
    }

    private static boolean isCoreTabId(String id) {
        return PluginTabs.SETTINGS_ID.equals(id) || PluginTabs.LOG_ID.equals(id);
    }

    /** 啟動單一外掛（執行中安裝後立即生效）；已啟動或分頁建立失敗過就略過。 */
    public void startIfNeeded(PluginContext context, String id) {
        if (context == null || id == null) {
            return;
        }
        SysHelperPlugin plugin = find(id);
        if (plugin == null || started.contains(plugin) || failedPanels.contains(id)) {
            return;
        }
        try {
            plugin.onStart(contextFor(context, plugin));
            started.add(plugin);
        } catch (RuntimeException | LinkageError e) {
            if (plugin.essential()) {
                throw e;
            }
            log.accept("[錯誤] [外掛] " + id + " 啟動失敗，已略過：" + e);
        }
    }

    /** 依序啟動外掛。非核心外掛失敗只記錄；核心外掛失敗則往外丟。 */
    public void startAll(PluginContext context) {
        for (SysHelperPlugin plugin : ordered) {
            if (started.contains(plugin) || failedPanels.contains(plugin.id())) {
                continue;
            }
            try {
                plugin.onStart(contextFor(context, plugin));
                started.add(plugin);
            } catch (RuntimeException | LinkageError e) {
                if (plugin.essential()) {
                    throw e;
                }
                log.accept("[錯誤] [外掛] " + plugin.id() + " 啟動失敗，已略過：" + e);
            }
        }
    }

    /** 以啟動的相反順序停止外掛；單一外掛停止失敗不會影響其他外掛。 */
    public void stopAll() {
        List<SysHelperPlugin> toStop = new ArrayList<>(started);
        Collections.reverse(toStop);
        started.clear();
        for (SysHelperPlugin plugin : toStop) {
            try {
                plugin.onStop();
            } catch (RuntimeException | LinkageError e) {
                log.accept("[錯誤] [外掛] " + plugin.id() + " 停止失敗：" + e);
            }
            ScopedPluginContext c = scoped.get(plugin.id());
            if (c != null) {
                c.close();
            }
        }
    }

    /** 舊外掛（API v1、v2）一律有分頁；呼叫不存在的預設方法前先看 API 版本。 */
    public static boolean hasTab(SysHelperPlugin plugin) {
        try {
            return plugin.hasTab();
        } catch (AbstractMethodError | NoSuchMethodError e) {
            return true;
        }
    }

    private List<SysHelperPlugin> sortedByTabOrder() {
        List<SysHelperPlugin> list = new ArrayList<>(registered.values());
        list.sort(Comparator.comparingInt(SysHelperPlugin::tabOrder)); // stable
        return Collections.unmodifiableList(list);
    }
}
