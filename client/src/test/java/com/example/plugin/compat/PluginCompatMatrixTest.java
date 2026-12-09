package com.example.plugin.compat;

import com.example.plugin.ExternalPluginLoader;
import com.example.plugin.PluginApi;
import com.example.plugin.PluginBackground;
import com.example.plugin.PluginContext;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.PluginHostServices;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginTheme;
import com.example.plugin.PluginThemeHub;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Window;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * #1619 外掛與主程式的相容矩陣。只在 CI 的 plugin compat job（或手動）跑：
 *
 * <pre>
 * mvn -pl plugins/... -am package -DskipTests        # 先打包所有外掛
 * mvn -pl client -am test -Dtest=PluginCompatMatrixTest -Dsurefire.failIfNoSpecifiedTests=false \
 *     -Dcompat.plugins.dir=/path/to/jars \
 *     -Dcompat.oldCores=4.4.30=/path/v4.4.30/SysHelper-core.jar,4.4.38=/path/v4.4.38/SysHelper-core.jar
 * </pre>
 *
 * <ul>
 *   <li>目前主程式：每個外掛（API v2、v3、v5）都要載得進來、建得出分頁、啟動、停止都不丟例外，
 *       而且用到的主程式 API 都找得到。</li>
 *   <li>舊版主程式：外掛要求的 API 比主程式新就要被略過、原因寫清楚；支援的照常載入、啟動、停止，
 *       靜態檢查也要過（外掛沒升 apiVersion 卻用了新 API 會在這裡抓到）。</li>
 * </ul>
 */
public class PluginCompatMatrixTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final PluginTheme THEME = new PluginTheme(new Color(192, 192, 192), Color.BLACK, Color.WHITE,
            new Color(0, 0, 128), Color.WHITE, new Color(64, 64, 64));

    private static final String CURRENT_CORE = "dev";

    private static Path pluginsDir() {
        String dir = System.getProperty("compat.plugins.dir", "").trim();
        Assume.assumeTrue("沒有指定 -Dcompat.plugins.dir，略過相容矩陣", !dir.isEmpty());
        return Paths.get(dir);
    }

    private Path copyJars(Path from) throws Exception {
        Path dir = tmp.newFolder("plugins-" + System.nanoTime()).toPath();
        List<Path> jars = ExternalPluginLoader.listJars(from);
        assertFalse("compat.plugins.dir 裡沒有外掛 jar：" + from, jars.isEmpty());
        for (Path j : jars) {
            Files.copy(j, dir.resolve(j.getFileName()));
        }
        return dir;
    }

    private static Map<String, PluginDescriptor> descriptors(Path dir) throws Exception {
        Map<String, PluginDescriptor> out = new LinkedHashMap<>();
        for (Path j : ExternalPluginLoader.listJars(dir)) {
            out.put(j.getFileName().toString(), PluginDescriptor.read(j));
        }
        return out;
    }

    /**
     * peer-transfer 的分頁要靠主程式的好友連線（CoreServices.peerHost，App 開啟連線後才登記）；
     * 這裡沒有 App，它照設計回傳 null，主程式就不開分頁，不算相容性問題。
     */
    private static final String PEER_PANEL_NEEDS_APP = "peer-transfer 建立分頁失敗，已略過：java.lang.IllegalStateException: createPanel 回傳 null";

    private static List<String> failures(List<String> logs) {
        return logs.stream().filter(l -> l.contains("失敗") || l.contains("Exception") || l.contains("Error"))
                .filter(l -> !l.contains(PEER_PANEL_NEEDS_APP))
                .collect(Collectors.toList());
    }

    // ---------------------------------------------------------------- 目前主程式

    @Test
    public void currentCoreLoadsStartsAndStopsEveryPlugin() throws Exception {
        Path dir = copyJars(pluginsDir());
        Map<String, PluginDescriptor> desc = descriptors(dir);
        List<String> logs = new CopyOnWriteArrayList<>();
        PluginHostServices services = new PluginHostServices(tmp.newFolder("data").toPath(),
                new PluginBackground("compat", 2, logs::add), new PluginThemeHub(THEME, logs::add), logs::add);
        try {
            PluginManager manager = new PluginManager(logs::add);
            manager.setHostServices(services);
            // 測試建置的版本號是 pom 的 4.0.0（發版時才蓋上真正版號），所以用「dev」代表「這份原始碼的主程式」：
            // 外掛的 minCoreVersion 只會指向這份原始碼或更舊的版本。apiVersion 照樣檢查。
            ExternalPluginLoader.Result result = new ExternalPluginLoader(dir, CURRENT_CORE,
                    PluginCompatMatrixTest.class.getClassLoader(), logs::add).loadAll(manager);
            assertEquals("目前主程式不該略過任何外掛：" + result.skipped(), List.of(), result.skipped());
            assertEquals(desc.size(), result.loaded().size());
            TreeSet<Integer> apis = desc.values().stream().map(PluginDescriptor::apiVersion)
                    .collect(Collectors.toCollection(TreeSet::new));
            System.out.println("[compat] 目前主程式（這份原始碼，API v" + PluginApi.VERSION
                    + "）載入 " + result.loaded().size() + " 個外掛，API 版本 " + apis);
            assertTrue("外掛 apiVersion 不可超過主程式：" + apis, apis.last() <= PluginApi.VERSION);

            PluginContext base = new BaseContext();
            SwingUtilities.invokeAndWait(() -> {
                manager.createTabs(base);
                manager.startAll(base);
            });
            Thread.sleep(300);
            SwingUtilities.invokeAndWait(manager::stopAll);
            assertEquals("建立分頁／啟動／停止不該有錯誤", List.of(), failures(logs));

            List<String> problems = new ArrayList<>();
            for (Path j : ExternalPluginLoader.listJars(dir)) {
                for (String m : PluginApiReferences.missing(j, PluginCompatMatrixTest.class.getClassLoader())) {
                    problems.add(j.getFileName() + "：" + m);
                }
            }
            assertEquals("外掛用到目前主程式沒有的 API", List.of(), problems);
        } finally {
            services.shutdown();
        }
    }

    private static final class BaseContext implements PluginContext {
        @Override
        public Window owner() {
            return null;
        }

        @Override
        public void log(String message) {
        }

        @Override
        public void showTab(String tabId) {
        }

        @Override
        public void showCloudSettings() {
        }

        @Override
        public String cloudServerUrl() {
            return "";
        }
    }

    // ---------------------------------------------------------------- 舊版主程式

    @Test
    public void releasedCoresSkipNewerPluginsWithClearReasonAndRunTheRest() throws Exception {
        Path plugins = pluginsDir();
        String spec = System.getProperty("compat.oldCores", "").trim();
        Assume.assumeTrue("沒有指定 -Dcompat.oldCores，略過舊版主程式", !spec.isEmpty());
        List<String> errors = new ArrayList<>();
        for (String item : spec.split(",")) {
            item = item.trim();
            if (item.isEmpty()) {
                continue;
            }
            int eq = item.indexOf('=');
            if (eq <= 0) {
                fail("compat.oldCores 格式是 版本=jar路徑：" + item);
            }
            String version = item.substring(0, eq).trim().replaceFirst("^v", "");
            Path jar = Paths.get(item.substring(eq + 1).trim());
            assertTrue("找不到舊版主程式 " + jar, Files.isRegularFile(jar));
            errors.addAll(checkOldCore(version, jar, copyJars(plugins)));
        }
        assertEquals("舊版主程式相容性問題", List.of(), errors);
    }

    private List<String> checkOldCore(String version, Path coreJar, Path dir) throws Exception {
        List<String> errors = new ArrayList<>();
        Map<String, PluginDescriptor> desc = descriptors(dir);
        List<String> logs = new CopyOnWriteArrayList<>();
        Consumer<String> log = logs::add;
        try (URLClassLoader core = new URLClassLoader("core-" + version, new URL[]{coreJar.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            int hostApi = core.loadClass("com.example.plugin.PluginApi").getField("VERSION").getInt(null);
            Class<?> managerType = core.loadClass("com.example.plugin.PluginManager");
            Object manager = managerType.getConstructor(Consumer.class).newInstance(log);
            Object services = hostServices(core, managerType, manager, log);
            try {
                Class<?> loaderType = core.loadClass("com.example.plugin.ExternalPluginLoader");
                Object loader = loaderType.getConstructor(Path.class, String.class, ClassLoader.class, Consumer.class)
                        .newInstance(dir, version, core, log);
                Object result = loaderType.getMethod("loadAll", managerType).invoke(loader, manager);
                @SuppressWarnings("unchecked")
                List<String> skipped = (List<String>) result.getClass().getMethod("skipped").invoke(result);
                List<?> loaded = (List<?>) result.getClass().getMethod("loaded").invoke(result);
                System.out.println("[compat] 主程式 v" + version + "（API v" + hostApi + "）載入 " + loaded.size()
                        + " 個，略過：" + skipped);

                int expectLoaded = 0;
                for (Map.Entry<String, PluginDescriptor> e : desc.entrySet()) {
                    String file = e.getKey();
                    PluginDescriptor d = e.getValue();
                    String note = skipped.stream().filter(s -> s.startsWith(file + "：")).findFirst().orElse(null);
                    String where = "v" + version + " / " + d.id() + "（API v" + d.apiVersion() + "）";
                    if (d.apiVersion() > hostApi) {
                        String want = "需要外掛 API v" + d.apiVersion() + "，主程式為 v" + hostApi + "，請更新主程式";
                        if (note == null || !note.contains(want)) {
                            errors.add(where + " 應該被略過並寫「" + want + "」，實際：" + note);
                        }
                    } else if (!coreNewEnough(version, d.minCoreVersion())) {
                        if (note == null || !note.contains("需要主程式 v" + d.minCoreVersion())) {
                            errors.add(where + " 需要主程式 v" + d.minCoreVersion() + "，應該被略過，實際：" + note);
                        }
                    } else {
                        expectLoaded++;
                        if (note != null) {
                            errors.add(where + " 應該能載入，卻被略過：" + note);
                            continue;
                        }
                        for (String m : PluginApiReferences.missing(dir.resolve(file), core)) {
                            errors.add(where + " 用到這版主程式沒有的 API：" + m);
                        }
                    }
                }
                if (loaded.size() != expectLoaded) {
                    errors.add("v" + version + " 應載入 " + expectLoaded + " 個，實際 " + loaded.size());
                }

                Class<?> ctxType = core.loadClass("com.example.plugin.PluginContext");
                Object ctx = Proxy.newProxyInstance(core, new Class<?>[]{ctxType}, baseHandler());
                Method createTabs = managerType.getMethod("createTabs", ctxType);
                Method startAll = managerType.getMethod("startAll", ctxType);
                Method stopAll = managerType.getMethod("stopAll");
                List<Throwable> thrown = new ArrayList<>();
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        createTabs.invoke(manager, ctx);
                        startAll.invoke(manager, ctx);
                    } catch (ReflectiveOperationException ex) {
                        thrown.add(ex.getCause() == null ? ex : ex.getCause());
                    }
                });
                Thread.sleep(300);
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        stopAll.invoke(manager);
                    } catch (ReflectiveOperationException ex) {
                        thrown.add(ex.getCause() == null ? ex : ex.getCause());
                    }
                });
                for (Throwable t : thrown) {
                    errors.add("v" + version + " 啟動／停止丟出 " + t);
                }
                for (String f : failures(logs)) {
                    errors.add("v" + version + " 日誌：" + f);
                }
            } finally {
                if (services != null) {
                    services.getClass().getMethod("shutdown").invoke(services);
                }
            }
        }
        return errors;
    }

    /** 舊版主程式若有 v5 服務（PluginHostServices）就照 App 的方式接上；沒有就不接。 */
    private Object hostServices(ClassLoader core, Class<?> managerType, Object manager, Consumer<String> log)
            throws Exception {
        Class<?> servicesType;
        try {
            servicesType = core.loadClass("com.example.plugin.PluginHostServices");
        } catch (ClassNotFoundException e) {
            return null;
        }
        Class<?> bgType = core.loadClass("com.example.plugin.PluginBackground");
        Class<?> hubType = core.loadClass("com.example.plugin.PluginThemeHub");
        Class<?> themeType = core.loadClass("com.example.plugin.PluginTheme");
        Constructor<?> themeCtor = themeType.getConstructor(Color.class, Color.class, Color.class, Color.class,
                Color.class, Color.class);
        Object theme = themeCtor.newInstance(new Color(192, 192, 192), Color.BLACK, Color.WHITE,
                new Color(0, 0, 128), Color.WHITE, new Color(64, 64, 64));
        Object bg = bgType.getConstructor(String.class, int.class, Consumer.class).newInstance("compat-old", 2, log);
        Object hub = hubType.getConstructor(themeType, Consumer.class).newInstance(theme, log);
        Object services = servicesType.getConstructor(Path.class, bgType, hubType, Consumer.class)
                .newInstance(tmp.newFolder("old-data-" + System.nanoTime()).toPath(), bg, hub, log);
        managerType.getMethod("setHostServices", servicesType).invoke(manager, services);
        return services;
    }

    /** 舊版 PluginContext 的代理：抽象方法給無害的值，預設方法照介面本身的實作。 */
    private static InvocationHandler baseHandler() {
        return (proxy, method, args) -> {
            switch (method.getName()) {
                case "owner":
                    return null;
                case "log":
                case "showTab":
                case "showCloudSettings":
                    return null;
                case "cloudServerUrl":
                    return "";
                case "toString":
                    return "compat-context";
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                default:
                    break;
            }
            if (method.isDefault()) {
                Class<?> owner = method.getDeclaringClass();
                return MethodHandles.privateLookupIn(owner, MethodHandles.lookup())
                        .unreflectSpecial(method, owner).bindTo(proxy).invokeWithArguments(args == null ? new Object[0] : args);
            }
            throw new UnsupportedOperationException(method.getName());
        };
    }

    static boolean coreNewEnough(String core, String min) {
        if (min == null || min.isBlank()) {
            return true;
        }
        int[] a = parse(core);
        int[] b = parse(min);
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) {
                return a[i] > b[i];
            }
        }
        return true;
    }

    private static int[] parse(String v) {
        String[] parts = v.trim().replaceFirst("^v", "").split("[.-]");
        int[] out = new int[3];
        for (int i = 0; i < 3 && i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    @Test
    public void versionCompareMatchesTheLoader() {
        assertTrue(coreNewEnough("4.4.36", "4.4.36"));
        assertTrue(coreNewEnough("4.4.38", "4.4.36"));
        assertFalse(coreNewEnough("4.4.30", "4.4.36"));
        assertTrue(coreNewEnough("4.5.0", "4.4.36"));
        assertTrue(coreNewEnough("4.4.30", ""));
    }
}
