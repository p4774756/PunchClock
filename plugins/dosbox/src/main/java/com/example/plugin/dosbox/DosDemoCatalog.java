package com.example.plugin.dosbox;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 經典 DOS 外掛內建的官方免費 Shareware／Demo 清單。
 * 遊戲檔不放進程式庫或外掛 jar，只記錄 GitHub Release（dos-demos-v1）附件網址與 SHA-256，
 * 使用者點「開始遊玩」時才下載到外掛資料夾的 dosbox-demos/&lt;id&gt;/。
 */
public final class DosDemoCatalog {

    public static final String RELEASE_BASE_URL =
            "https://github.com/p4774756/PunchClock/releases/download/dos-demos-v1/";
    public static final String CACHE_DIR_NAME = "dosbox-demos";

    /** 內建試玩遊戲描述。 */
    public static final class Demo {
        private final String id;
        private final String title;
        private final String assetName;
        private final String sha256;
        private final long sizeBytes;
        private final String mainExecutable;
        private final DosGamePreset preset;

        Demo(String id, String title, String assetName, String sha256, long sizeBytes,
             String mainExecutable, DosGamePreset preset) {
            this.id = id;
            this.title = title;
            this.assetName = assetName;
            this.sha256 = sha256;
            this.sizeBytes = sizeBytes;
            this.mainExecutable = mainExecutable;
            this.preset = preset;
        }

        public String id() {
            return id;
        }

        public String title() {
            return title;
        }

        public String assetName() {
            return assetName;
        }

        public String downloadUrl() {
            return RELEASE_BASE_URL + assetName;
        }

        public String sha256() {
            return sha256;
        }

        public long sizeBytes() {
            return sizeBytes;
        }

        public String mainExecutable() {
            return mainExecutable;
        }

        public DosGamePreset preset() {
            return preset;
        }

        /** 下載後的大小說明，例如「2.4 MB」。 */
        public String sizeLabel() {
            return String.format(Locale.ROOT, "%.1f MB", sizeBytes / 1048576.0);
        }
    }

    private static final List<Demo> DEMOS = Collections.unmodifiableList(Arrays.asList(
            new Demo("doom-shareware", "毀滅戰士 DOOM（免費試玩）",
                    "doom-shareware.zip",
                    "7663aee3e42d9b127af83bc9c1dc07e3d69aa8c9d41724c73a21018733d40094",
                    2434531L, "DOOM.EXE", DosGamePreset.DOOM),
            new Demo("duke3d-shareware", "毀滅公爵 3D（免費試玩）",
                    "duke3d-shareware.zip",
                    "72540e096e8f13b1fdec34194a12c975b0ed71ab9803d2a2a812a525533a2861",
                    5860759L, "DUKE3D.EXE", DosGamePreset.DUKE3D),
            new Demo("warcraft2-demo", "魔獸爭霸 II（免費試玩）",
                    "warcraft2-demo.zip",
                    "32782c88e00e8e0d190c5ec1cec2781c308979e8abe6790a9f69240619192738",
                    37563087L, "war2.exe", DosGamePreset.WARCRAFT2),
            new Demo("cc-dos-demo", "終極動員令 C&C（免費試玩）",
                    "cc-dos-demo.zip",
                    "ef7422184a302e8710517d506fbc3d709ae55417553d574143df4a978d157907",
                    27312456L, "C&C.EXE", DosGamePreset.COMMAND_AND_CONQUER)
    ));

    private DosDemoCatalog() {}

    public static List<Demo> demos() {
        return DEMOS;
    }

    public static Demo byId(String id) {
        if (id == null) {
            return null;
        }
        for (Demo d : DEMOS) {
            if (d.id.equals(id)) {
                return d;
            }
        }
        return null;
    }

    public static Path cacheRoot(Path dataDir) {
        return dataDir.resolve(CACHE_DIR_NAME);
    }

    public static Path cacheDir(Path dataDir, Demo demo) {
        return cacheRoot(dataDir).resolve(demo.id());
    }

    /** 已下載：快取資料夾存在且含有該遊戲的主程式。 */
    public static boolean isDownloaded(Path dataDir, Demo demo) {
        Path dir = cacheDir(dataDir, demo);
        if (!Files.isDirectory(dir)) {
            return false;
        }
        return findMainExecutable(dir, demo) != null;
    }

    /** 在快取資料夾找出主程式實際檔名（不分大小寫）；找不到回傳 null。 */
    public static String findMainExecutable(Path dir, Demo demo) {
        if (dir == null || !Files.isDirectory(dir)) {
            return null;
        }
        Map<String, String> names = DosGamePreset.listTopLevelFileNames(dir);
        return names.get(demo.mainExecutable().toUpperCase(Locale.ROOT));
    }

    /** 建立內建試玩項目（已下載則帶入實際可執行檔清單，未下載則只列出預設主程式）。 */
    public static DosGameEntry entryFor(Path dataDir, Demo demo) {
        Path dir = cacheDir(dataDir, demo);
        List<DosboxConfigHelper.LaunchOption> options;
        if (isDownloaded(dataDir, demo)) {
            options = new ArrayList<>(DosboxConfigHelper.discoverLaunchOptions(dir, demo.preset()));
            // 內建試玩一律以指定主程式為預設（例如魔獸爭霸 II 一定是 war2.exe）
            String main = findMainExecutable(dir, demo);
            if (main != null) {
                for (int i = 0; i < options.size(); i++) {
                    DosboxConfigHelper.LaunchOption opt = options.get(i);
                    if (!opt.isFromGogConf() && main.equalsIgnoreCase(opt.primaryCommand())) {
                        if (i != 0) {
                            options.add(0, options.remove(i));
                        }
                        break;
                    }
                }
            }
        } else {
            options = Collections.singletonList(new DosboxConfigHelper.LaunchOption(
                    demo.mainExecutable(), Collections.singletonList(demo.mainExecutable()), false));
        }
        return new DosGameEntry(dir, demo.title(), demo.preset(), options, demo);
    }

    public static List<DosGameEntry> entries(Path dataDir) {
        List<DosGameEntry> list = new ArrayList<>();
        for (Demo d : DEMOS) {
            list.add(entryFor(dataDir, d));
        }
        return list;
    }
}
