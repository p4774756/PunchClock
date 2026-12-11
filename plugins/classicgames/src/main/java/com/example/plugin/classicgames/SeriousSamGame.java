package com.example.plugin.classicgames;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 《重裝武力》（Serious Sam Classic，第一次遭遇 TFE／第二次遭遇 TSE）：開源引擎 SeriousSamClassic
 * （https://github.com/tx00100xt/SeriousSamClassic），需要使用者自己的原版遊戲資料（放著 .gro 的資料夾，例如 Steam／GOG 安裝資料夾）。
 *
 * <p>做法（#1700）：
 * <ul>
 *   <li>引擎解在 {@code ~/.punchclock/classic-games/serioussam/engine/}，裡面有 {@code SamTFE/}、{@code SamTSE/} 兩套。</li>
 *   <li>使用者的 .gro 不複製也不連結，用引擎原生的 {@code +cdpath <資料夾>} 讓引擎直接讀（引擎會載入那裡的 *.gro）。</li>
 *   <li>macOS 加 {@code +portable}，存檔、設定跟 Windows 一樣寫在引擎的 {@code SamTFE/SaveGame} 等資料夾；
 *       重新下載引擎時用 {@link #preservedPaths} 把存檔搬到新版。</li>
 *   <li>視窗化／靜音用 {@code +script} 在開視窗前執行一小段設定（不改使用者的遊戲資料）。</li>
 *   <li>雲端存檔只同步 {@code SaveGame/}，不會碰 .gro。</li>
 * </ul>
 */
final class SeriousSamGame implements NativeGameDescriptor {

    static final String ID = "serioussam";
    static final String REPO = "tx00100xt/SeriousSamClassic";
    static final String VERSION = "1.10.7";
    static final String MAC_ASSET = "SeriousSamClassic-" + VERSION + "-macos-amd64-bin.tar.xz";
    static final String WIN64_ASSET = "SeriousSamClassic-" + VERSION + "-win64-bin.7z";
    static final String WIN32_ASSET = "SeriousSamClassic-" + VERSION + "-win32-bin.7z";

    static final String TFE = "tfe";
    static final String TSE = "tse";
    static final String TFE_DIR = "SamTFE";
    static final String TSE_DIR = "SamTSE";

    /** 第一次遭遇一定要有的檔案（1_00_music.gro 也是引擎判斷資料在哪裡用的測試檔）。 */
    static final List<String> TFE_REQUIRED = List.of("1_00c.gro", "1_00_music.gro");
    static final List<String> TFE_OPTIONAL = List.of("1_00_ExtraTools.gro", "1_00c_Logo.gro", "1_00c_scripts.gro",
            "1_04_patch.gro");
    /** 第二次遭遇一定要有的檔案（SE1_00_Levels.gro 是引擎的測試檔）。 */
    static final List<String> TSE_REQUIRED = List.of("SE1_00.gro", "SE1_00_Levels.gro");
    static final List<String> TSE_OPTIONAL = List.of("SE1_00_Extra.gro", "SE1_00_ExtraTools.gro", "SE1_00_Logo.gro",
            "SE1_00_Music.gro", "1_04_patch.gro", "1_07_tools.gro");

    /** 開視窗前執行的設定檔（放在引擎的 Scripts 底下，引擎用遊戲內路徑讀）。 */
    static final String LAUNCH_SCRIPT = "SysHelperLaunch.ini";
    /** 上次用靜音啟動的記號：下次不靜音時把音量調回來。 */
    static final String MUTED_MARKER = ".muted-by-syshelper";

    /** macOS 版引擎需要的 Homebrew 函式庫：檔名 → 顯示名稱。 */
    static final Map<String, String> MAC_LIBS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("libSDL2-2.0.0.dylib", "SDL2");
        m.put("libogg.0.dylib", "libogg");
        m.put("libvorbisfile.3.dylib", "libvorbis");
        MAC_LIBS = Collections.unmodifiableMap(m);
    }

    static final String BREW_HINT = "brew install sdl2 libogg libvorbis";

    /** macOS 找函式庫的位置（Intel Homebrew、Apple 晶片 Homebrew、各套件的 opt 資料夾）。 */
    static final List<Path> DEFAULT_LIB_DIRS = List.of(Paths.get("/usr/local/lib"),
            Paths.get("/usr/local/opt/sdl2/lib"), Paths.get("/usr/local/opt/libogg/lib"),
            Paths.get("/usr/local/opt/libvorbis/lib"), Paths.get("/opt/homebrew/lib"));

    private final List<Path> libDirs;

    SeriousSamGame() {
        this(DEFAULT_LIB_DIRS);
    }

    SeriousSamGame(List<Path> libDirs) {
        this.libDirs = libDirs;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String title() {
        return "重裝武力";
    }

    @Override
    public String engineName() {
        return "SeriousSamClassic";
    }

    @Override
    public String summary() {
        return "開源引擎，支援第一次與第二次遭遇，需要原版遊戲資料夾（.gro）";
    }

    @Override
    public String homeDirName() {
        return "serioussam";
    }

    @Override
    public String releaseRepo() {
        return REPO;
    }

    @Override
    public List<String> assetPatterns(Platform platform) {
        switch (platform) {
            case MAC_X64:
                return List.of("SeriousSamClassic-[0-9.]+-macos-amd64-bin\\.tar\\.xz");
            case WINDOWS_X64:
                // 一般 OpenGL 版；另外的 directx9 版不用
                return List.of("SeriousSamClassic-[0-9.]+-win64-bin\\.7z");
            case WINDOWS_X86:
                return List.of("SeriousSamClassic-[0-9.]+-win32-bin\\.7z");
            default:
                return Collections.emptyList();
        }
    }

    /** 檔名含版本號，API 抓不到時直接用已驗證過的固定版本網址。 */
    @Override
    public String fallbackAssetName(Platform platform) {
        String base = "https://github.com/" + REPO + "/releases/download/" + VERSION + "/";
        switch (platform) {
            case MAC_X64:
                return base + MAC_ASSET;
            case WINDOWS_X64:
                return base + WIN64_ASSET;
            case WINDOWS_X86:
                return base + WIN32_ASSET;
            default:
                return null;
        }
    }

    static String exeName(Platform platform) {
        return platform.isWindows() ? "SeriousSam.exe" : "SeriousSam";
    }

    /** 引擎裡 {@code SamTFE}／{@code SamTSE} 資料夾（最多往下找兩層，例如 {@code x64/SamTFE}）；沒有回傳 null。 */
    static Path gameRoot(Path engineDir, String variant) {
        String want = TSE.equals(variant) ? TSE_DIR : TFE_DIR;
        if (engineDir == null || !Files.isDirectory(engineDir)) {
            return null;
        }
        Path direct = engineDir.resolve(want);
        if (Files.isDirectory(direct.resolve("Bin"))) {
            return direct;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(engineDir)) {
            for (Path p : ds) {
                Path c = p.resolve(want);
                if (Files.isDirectory(p) && Files.isDirectory(c.resolve("Bin"))) {
                    return c;
                }
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    static Path variantExecutable(Path engineDir, Platform platform, String variant) {
        Path root = gameRoot(engineDir, variant);
        if (root == null) {
            return null;
        }
        Path exe = root.resolve("Bin").resolve(exeName(platform));
        return Files.isRegularFile(exe) ? exe : null;
    }

    /** 兩套（TFE＋TSE）都在才算裝好；回傳第一次遭遇的執行檔。 */
    @Override
    public Path findExecutable(Path engineDir, Platform platform) {
        Path tfe = variantExecutable(engineDir, platform, TFE);
        Path tse = variantExecutable(engineDir, platform, TSE);
        return tfe != null && tse != null ? tfe : null;
    }

    @Override
    public DataKind dataKind() {
        return DataKind.DIRECTORY;
    }

    @Override
    public String dataButtonText() {
        return "選擇遊戲資料夾…";
    }

    @Override
    public String dataEmptyText() {
        return "尚未選擇遊戲資料夾（放著 .gro 檔的資料夾）";
    }

    @Override
    public List<String[]> variantChoices() {
        return List.of(new String[] {VARIANT_AUTO, "自動判斷"},
                new String[] {TFE, "第一次遭遇（TFE）"},
                new String[] {TSE, "第二次遭遇（TSE）"});
    }

    static String variantLabel(String variant) {
        return TSE.equals(variant) ? "第二次遭遇" : "第一次遭遇";
    }

    @Override
    public DataCheck checkData(Path data) {
        return checkData(data, VARIANT_AUTO);
    }

    @Override
    public DataCheck checkData(Path data, String preferredVariant) {
        if (data == null) {
            return DataCheck.fail(dataEmptyText());
        }
        if (!Files.isDirectory(data)) {
            return DataCheck.fail("請選擇資料夾（放著 .gro 檔的那一層），目前選的不是資料夾");
        }
        Map<String, Path> files = listFiles(data);
        boolean hasTfe = files.containsKey(TFE_REQUIRED.get(0).toLowerCase(Locale.ROOT))
                || files.containsKey(TFE_REQUIRED.get(1).toLowerCase(Locale.ROOT));
        boolean hasTse = files.containsKey(TSE_REQUIRED.get(0).toLowerCase(Locale.ROOT))
                || files.containsKey(TSE_REQUIRED.get(1).toLowerCase(Locale.ROOT));
        String pref = preferredVariant == null ? VARIANT_AUTO : preferredVariant;
        String variant;
        if (TFE.equals(pref) || TSE.equals(pref)) {
            variant = pref;
        } else if (hasTfe && hasTse) {
            return DataCheck.fail("這個資料夾同時有第一次與第二次遭遇的檔案，請在「版本」選要玩哪一個");
        } else if (hasTfe) {
            variant = TFE;
        } else if (hasTse) {
            variant = TSE;
        } else {
            boolean anyGro = files.keySet().stream().anyMatch(n -> n.endsWith(".gro"));
            return DataCheck.fail(anyGro ? "資料夾裡的 .gro 不是第一次或第二次遭遇的原版資料"
                    : "這個資料夾沒有 .gro 檔，請選原版遊戲的安裝資料夾（例如 Steam 的 Serious Sam Classic 資料夾）");
        }
        List<String> required = TSE.equals(variant) ? TSE_REQUIRED : TFE_REQUIRED;
        List<String> optional = TSE.equals(variant) ? TSE_OPTIONAL : TFE_OPTIONAL;
        List<String> missing = new ArrayList<>();
        for (String r : required) {
            Path f = files.get(r.toLowerCase(Locale.ROOT));
            if (f == null) {
                missing.add(r);
            } else if (!isZip(f)) {
                return DataCheck.fail(r + " 不是有效的 .gro 檔（可能沒有下載完整）");
            }
        }
        if (!missing.isEmpty()) {
            return DataCheck.fail("缺少" + variantLabel(variant) + "的 " + String.join("、", missing)
                    + (TFE.equals(pref) || TSE.equals(pref) ? "（或把「版本」改回自動判斷）" : ""));
        }
        int extra = 0;
        for (String o : optional) {
            if (files.containsKey(o.toLowerCase(Locale.ROOT))) {
                extra++;
            }
        }
        String msg = variantLabel(variant) + "資料（" + (required.size() + extra) + " 個 .gro）";
        return DataCheck.ok(variant, msg);
    }

    /** 資料夾第一層的檔案：小寫檔名 → 路徑。 */
    private static Map<String, Path> listFiles(Path dir) {
        Map<String, Path> out = new LinkedHashMap<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (Files.isRegularFile(p)) {
                    out.put(p.getFileName().toString().toLowerCase(Locale.ROOT), p);
                }
            }
        } catch (IOException ignored) {
            // 讀不到就當作沒有檔案
        }
        return out;
    }

    /** .gro 其實是 ZIP：檢查開頭的 {@code PK}。 */
    static boolean isZip(Path f) {
        try (InputStream in = Files.newInputStream(f)) {
            byte[] b = in.readNBytes(4);
            return b.length == 4 && b[0] == 'P' && b[1] == 'K' && (b[2] == 3 || b[2] == 5) && (b[3] == 4 || b[3] == 6);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * macOS：引擎連結 Homebrew 的 SDL2，音樂要 libogg／libvorbis。先用 {@code otool -L} 看執行檔與 libEngine 實際要哪些
     * 非系統函式庫，再到常見位置找；otool 不在（沒裝 Xcode 指令列工具）時直接檢查這三個。缺的話擋下並提示 brew 指令。
     */
    @Override
    public List<String> preflight(LaunchContext ctx, CommandRunner runner) {
        if (!ctx.platform.isMac()) {
            return Collections.emptyList();
        }
        Path exe = executableFor(ctx);
        Set<String> missing = new LinkedHashSet<>();
        if (exe != null) {
            for (Path bin : new Path[] {exe, exe.resolveSibling("libEngine.dylib")}) {
                if (!Files.isRegularFile(bin)) {
                    continue;
                }
                for (String dep : linkedLibraries(bin, runner)) {
                    if (!libraryPresent(dep)) {
                        missing.add(libName(dep));
                    }
                }
            }
        }
        for (Map.Entry<String, String> e : MAC_LIBS.entrySet()) {
            if (findLibrary(e.getKey()) == null) {
                missing.add(e.getValue());
            }
        }
        if (missing.isEmpty()) {
            return Collections.emptyList();
        }
        return List.of("缺少 macOS 函式庫 " + String.join("、", missing) + "，請先在「終端機」執行：" + BREW_HINT);
    }

    /** {@code otool -L} 列出的非系統、非 @rpath 函式庫（絕對路徑）；otool 不能用時回傳空清單。 */
    static List<String> linkedLibraries(Path bin, CommandRunner runner) {
        List<String> out = new ArrayList<>();
        try {
            CommandRunner.Result r = runner.run(List.of("otool", "-L", bin.toString()), 30);
            if (!r.ok()) {
                return out;
            }
            String[] lines = r.output.split("\\R");
            for (int i = 1; i < lines.length; i++) { // 第一行是檔名
                String t = lines[i].trim();
                int paren = t.indexOf(" (");
                String path = paren > 0 ? t.substring(0, paren).trim() : t;
                if (path.startsWith("/") && !path.startsWith("/usr/lib/") && !path.startsWith("/System/")) {
                    out.add(path);
                }
            }
        } catch (IOException e) {
            return out;
        }
        return out;
    }

    private boolean libraryPresent(String path) {
        return Files.isRegularFile(Paths.get(path)) || findLibrary(Paths.get(path).getFileName().toString()) != null;
    }

    Path findLibrary(String fileName) {
        for (Path d : libDirs) {
            Path p = d.resolve(fileName);
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }

    private static String libName(String path) {
        String n = Paths.get(path).getFileName().toString();
        String friendly = MAC_LIBS.get(n);
        if (friendly != null) {
            return friendly;
        }
        String l = n.toLowerCase(Locale.ROOT);
        if (l.contains("sdl2")) {
            return "SDL2";
        }
        if (l.contains("vorbis")) {
            return "libvorbis";
        }
        if (l.contains("ogg")) {
            return "libogg";
        }
        return n;
    }

    static Path engineDirOf(Path gameHome) {
        return gameHome.resolve(EngineInstaller.ENGINE_DIR);
    }

    private static String variantOf(LaunchContext ctx) {
        return TSE.equals(ctx.dataCheck.variant) ? TSE : TFE;
    }

    static Path executableFor(LaunchContext ctx) {
        return variantExecutable(engineDirOf(ctx.gameHome), ctx.platform, variantOf(ctx));
    }

    /** 寫好開視窗前要執行的設定（視窗化／靜音），並建立存檔資料夾。 */
    @Override
    public void prepare(LaunchContext ctx) throws IOException {
        Path root = gameRoot(engineDirOf(ctx.gameHome), variantOf(ctx));
        if (root == null) {
            throw new IOException("引擎裡找不到 " + variantLabel(variantOf(ctx)) + "，請重新下載引擎");
        }
        Files.createDirectories(root.resolve("SaveGame"));
        Path marker = root.resolve(MUTED_MARKER);
        StringBuilder sb = new StringBuilder();
        sb.append("// SysHelper 經典遊戲：每次啟動前自動產生\n");
        sb.append("sam_bFullScreen = ").append(ctx.windowed ? "0" : "1").append(";\n");
        if (ctx.muted) {
            sb.append("snd_fSoundVolume = 0.0;\n");
            sb.append("snd_fMusicVolume = 0.0;\n");
            Files.write(marker, new byte[0]);
        } else if (Files.exists(marker)) {
            // 上次是被這裡靜音的才調回來；使用者在遊戲裡自己調的音量不動
            sb.append("snd_fSoundVolume = 1.0;\n");
            sb.append("snd_fMusicVolume = 1.0;\n");
            Files.delete(marker);
        }
        Path scripts = root.resolve("Scripts");
        Files.createDirectories(scripts);
        Files.write(scripts.resolve(LAUNCH_SCRIPT), sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public List<String> command(LaunchContext ctx) {
        Path exe = executableFor(ctx);
        List<String> cmd = new ArrayList<>();
        cmd.add((exe != null ? exe : ctx.executable).toString());
        if (ctx.platform.isMac()) {
            cmd.add("+portable"); // 存檔寫在引擎資料夾，跟 Windows 一致，雲端存檔才找得到
        }
        cmd.add("+cdpath");
        String dir = ctx.data.toAbsolutePath().toString();
        cmd.add(dir.endsWith(File.separator) ? dir : dir + File.separator);
        cmd.add("+script");
        cmd.add("Scripts\\" + LAUNCH_SCRIPT);
        return cmd;
    }

    /**
     * macOS：官方打包的 {@code SeriousSam} 執行檔，{@code LC_RPATH} 寫死作者 CI 的編譯路徑
     * （{@code /Users/runner/work/.../build-x64/Debug}），而 {@code libEngine.dylib}（TSE 為 {@code libEngineMP.dylib}）、
     * libGame、libEntities、libShaders、libamp11lib 都直接放在 {@code Bin/}，所以 dyld 會找不到而結束（#1707）。
     * 這裡不改引擎執行檔，改在啟動時設 {@code DYLD_LIBRARY_PATH}（{@code Bin/} 與底下有 .dylib 的子資料夾，原本的值保留在後面）
     * 和 {@code DYLD_FALLBACK_LIBRARY_PATH}（原本的預設值加上 Homebrew 位置）。引擎不是 hardened runtime，環境變數不會被 dyld 清掉。
     */
    @Override
    public Map<String, String> environment(LaunchContext ctx, Map<String, String> inherited) {
        if (!ctx.platform.isMac()) {
            return Collections.emptyMap();
        }
        Path exe = executableFor(ctx);
        if (exe == null) {
            exe = ctx.executable;
        }
        Path bin = exe == null ? null : exe.toAbsolutePath().getParent();
        if (bin == null) {
            return Collections.emptyMap();
        }
        Map<String, String> env = inherited == null ? Collections.emptyMap() : inherited;

        Set<String> primary = new LinkedHashSet<>();
        primary.add(bin.toString());
        for (Path d : dylibSubdirs(bin)) {
            primary.add(d.toString());
        }
        addPathList(primary, env.get("DYLD_LIBRARY_PATH"));

        Set<String> fallback = new LinkedHashSet<>();
        String inheritedFallback = env.get("DYLD_FALLBACK_LIBRARY_PATH");
        if (inheritedFallback != null && !inheritedFallback.trim().isEmpty()) {
            addPathList(fallback, inheritedFallback);
        } else {
            String home = env.get("HOME");
            if (home == null || home.isEmpty()) {
                home = System.getProperty("user.home");
            }
            if (home != null && !home.isEmpty()) {
                fallback.add(home + "/lib"); // dyld 沒設這個變數時的預設值，設了就會被取代，所以要自己補回去
            }
        }
        for (Path d : libDirs) {
            fallback.add(d.toString());
        }
        fallback.add("/usr/local/lib");
        fallback.add("/usr/lib");

        Map<String, String> out = new LinkedHashMap<>();
        out.put("DYLD_LIBRARY_PATH", String.join(":", primary));
        out.put("DYLD_FALLBACK_LIBRARY_PATH", String.join(":", fallback));
        return out;
    }

    private static void addPathList(Set<String> into, String list) {
        if (list == null) {
            return;
        }
        for (String part : list.split(":")) {
            if (!part.trim().isEmpty()) {
                into.add(part);
            }
        }
    }

    /** {@code Bin/} 底下（最多兩層）含 .dylib 的子資料夾，排序固定。 */
    private static List<Path> dylibSubdirs(Path bin) {
        List<Path> found = new ArrayList<>();
        if (!Files.isDirectory(bin)) {
            return found;
        }
        try (java.util.stream.Stream<Path> walk = Files.walk(bin, 2)) {
            walk.filter(Files::isDirectory).filter(d -> !d.equals(bin)).filter(SeriousSamGame::hasDylib).sorted()
                    .forEach(found::add);
        } catch (IOException | RuntimeException e) {
            // 找不到就只用 Bin 本身
        }
        return found;
    }

    private static boolean hasDylib(Path dir) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.dylib")) {
            return ds.iterator().hasNext();
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    @Override
    public Path saveDir(Path gameHome) {
        return saveDir(gameHome, TFE);
    }

    @Override
    public Path saveDir(Path gameHome, String variant) {
        String v = TSE.equals(variant) ? TSE : TFE;
        Path root = gameRoot(engineDirOf(gameHome), v);
        return (root != null ? root : engineDirOf(gameHome).resolve(TSE.equals(v) ? TSE_DIR : TFE_DIR))
                .resolve("SaveGame");
    }

    /** SaveGame 裡的一般檔案（含 Player0…7、Quick 子資料夾）；隱藏檔與 .gro 一律不同步。 */
    @Override
    public boolean isSaveFile(String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) {
            return false;
        }
        for (String part : relativePath.split("/")) {
            if (part.isEmpty() || part.startsWith(".") || part.equals("..")) {
                return false;
            }
        }
        return !relativePath.toLowerCase(Locale.ROOT).endsWith(".gro");
    }

    @Override
    public String cloudSlot() {
        return null;
    }

    /** 兩代存檔格式不同，各用一個雲端代號；還不知道玩哪一代時回傳 null。 */
    @Override
    public String cloudSlot(String variant) {
        if (TFE.equals(variant)) {
            return "native-serioussam-tfe";
        }
        if (TSE.equals(variant)) {
            return "native-serioussam-tse";
        }
        return null;
    }

    /** 存檔、玩家設定、按鍵設定跟遊戲內選項：重新下載引擎時搬到新版。 */
    @Override
    public List<String> preservedPaths(Path engineDir) {
        List<String> out = new ArrayList<>();
        for (String v : new String[] {TFE, TSE}) {
            Path root = gameRoot(engineDir, v);
            if (root == null) {
                continue;
            }
            String prefix = engineDir.relativize(root).toString().replace('\\', '/') + "/";
            for (String rel : new String[] {"SaveGame", "Players", "Controls", "Scripts/PersistentSymbols.ini",
                    MUTED_MARKER}) {
                if (Files.exists(root.resolve(rel))) {
                    out.add(prefix + rel);
                }
            }
        }
        return out;
    }
}
