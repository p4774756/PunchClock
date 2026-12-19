package com.example.plugin.dosbox;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 處理 DOSBox 設定檔（dosbox*.conf）、可執行檔探索、毀滅公爵 3D 自動設定檔，以及啟動用 conf 產生。
 */
public final class DosboxConfigHelper {

    public static final class LaunchOption {
        private final String label;
        private final List<String> commands;
        private final boolean fromGogConf;

        public LaunchOption(String label, List<String> commands, boolean fromGogConf) {
            this.label = label;
            this.commands = new ArrayList<>(commands);
            this.fromGogConf = fromGogConf;
        }

        public String label() {
            return label;
        }

        public List<String> commands() {
            return commands;
        }

        public boolean isFromGogConf() {
            return fromGogConf;
        }

        public String primaryCommand() {
            return commands.isEmpty() ? "" : commands.get(commands.size() - 1);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final Set<String> LOW_PRIORITY_EXES = new HashSet<>(Arrays.asList(
            "SETUP.EXE", "INSTALL.EXE", "UNINST.EXE", "UNINSTALL.EXE",
            "DOS4GW.EXE", "DOS32A.EXE", "COMMIT.EXE", "SETMAIN.EXE",
            "SETSOUND.EXE", "SNDSETUP.EXE", "DN3DHELP.EXE", "README.EXE",
            "CONFIG.EXE", "LOADFIX.COM",
            // 顯示卡／音效設定與 Windows 工具（例如魔獸爭霸 II 的 uvconfig.exe）
            "UVCONFIG.EXE", "RUNGAME.EXE", "_SETUP.EXE", "INSTICON.EXE",
            "WAR2EDIT.EXE", "WAR2ED95.EXE", "WAR2KALI.EXE",
            "DM.EXE", "DWANGO.EXE", "IPXSETUP.EXE", "SERSETUP.EXE"
    ));

    /** 檔名看起來像設定／安裝工具時，也排在遊戲主程式之後。 */
    private static final java.util.regex.Pattern UTILITY_NAME_PATTERN = java.util.regex.Pattern.compile(
            "^(SETUP|INSTALL|UNINST|CONFIG|UVCONFIG|SETSOUND|SNDSET|SOUNDSET).*|.*CONFIG\\.(EXE|COM|BAT)$");

    private DosboxConfigHelper() {}

    /**
     * 探索資料夾內所有可用的啟動方式：
     * 1. 若有 GOG 的 dosbox*.conf 且 [autoexec] 有啟動指令，列為優先選項
     * 2. 資料夾內所有 .exe / .bat / .com（預設遊戲主程式排最前、SETUP/INSTALL 排最後）
     */
    public static List<LaunchOption> discoverLaunchOptions(Path gameDir, DosGamePreset preset) {
        List<LaunchOption> options = new ArrayList<>();
        if (gameDir == null || !Files.isDirectory(gameDir)) {
            return options;
        }
        DosGamePreset effectivePreset = preset != null ? preset : DosGamePreset.detect(gameDir);

        for (Path conf : findDosboxConfFiles(gameDir)) {
            List<String> autoexec = parseAutoexecCommands(conf);
            if (!autoexec.isEmpty()) {
                String confName = conf.getFileName().toString();
                String summary = String.join(" ; ", autoexec);
                options.add(new LaunchOption(
                        "[GOG 設定] " + confName + " → " + summary,
                        autoexec,
                        true
                ));
            }
        }

        List<String> exes = findExecutables(gameDir, effectivePreset);
        for (String exe : exes) {
            options.add(new LaunchOption(exe, Collections.singletonList(exe), false));
        }

        return options;
    }

    public static List<Path> findDosboxConfFiles(Path gameDir) {
        List<Path> found = new ArrayList<>();
        if (gameDir == null || !Files.isDirectory(gameDir)) {
            return found;
        }
        try (Stream<Path> stream = Files.list(gameDir)) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (lower.startsWith("dosbox") && lower.endsWith(".conf")) {
                    found.add(p);
                }
            });
        } catch (IOException ignored) {
            // ignore
        }
        found.sort(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)));
        return found;
    }

    /**
     * 解析 GOG dosbox*.conf 的 [autoexec] 區段，濾掉掛載／結束等樣板指令，
     * 只保留實際啟動遊戲的指令列（例如 cd xxx、game.exe）。
     */
    public static List<String> parseAutoexecCommands(Path confFile) {
        List<String> commands = new ArrayList<>();
        if (confFile == null || !Files.isRegularFile(confFile)) {
            return commands;
        }
        try {
            List<String> lines = Files.readAllLines(confFile, StandardCharsets.UTF_8);
            boolean inAutoexec = false;
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                    continue;
                }
                if (line.startsWith("[") && line.endsWith("]")) {
                    inAutoexec = "[autoexec]".equalsIgnoreCase(line);
                    continue;
                }
                if (!inAutoexec) {
                    continue;
                }
                String lower = line.toLowerCase(Locale.ROOT);
                if (lower.equals("@echo off") || lower.equals("echo off") || lower.equals("cls")
                        || lower.equals("exit") || lower.equals("pause")
                        || lower.startsWith("rem ") || lower.equals("rem")
                        || lower.startsWith("mount ") || lower.startsWith("imgmount ")
                        || lower.matches("^[a-z]:\\\\?$")) {
                    continue;
                }
                commands.add(line);
            }
        } catch (IOException ignored) {
            // ignore unreadable conf
        }
        return commands;
    }

    /**
     * 找出資料夾內的可執行檔（.exe / .bat / .com），把預設主程式放最前、設定工具放最後。
     */
    public static List<String> findExecutables(Path gameDir, DosGamePreset preset) {
        List<String> result = new ArrayList<>();
        if (gameDir == null || !Files.isDirectory(gameDir)) {
            return result;
        }
        try (Stream<Path> stream = Files.list(gameDir)) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                String name = p.getFileName().toString();
                String upper = name.toUpperCase(Locale.ROOT);
                if (upper.endsWith(".EXE") || upper.endsWith(".BAT") || upper.endsWith(".COM")) {
                    result.add(name);
                }
            });
        } catch (IOException ignored) {
            // ignore
        }

        String preferred = preset != null ? preset.resolvePreferredExecutable(gameDir) : null;
        result.sort((a, b) -> {
            int pa = executablePriority(a, preferred);
            int pb = executablePriority(b, preferred);
            if (pa != pb) {
                return Integer.compare(pa, pb);
            }
            return a.compareToIgnoreCase(b);
        });
        return result;
    }

    private static int executablePriority(String name, String preferred) {
        if (preferred != null && name.equalsIgnoreCase(preferred)) {
            return 0;
        }
        String upper = name.toUpperCase(Locale.ROOT);
        if (LOW_PRIORITY_EXES.contains(upper) || UTILITY_NAME_PATTERN.matcher(upper).matches()) {
            return 90;
        }
        if (upper.endsWith(".EXE")) {
            return 20;
        }
        if (upper.endsWith(".BAT")) {
            return 30;
        }
        return 40;
    }

    /**
     * 毀滅公爵 3D 首次啟動前若缺少有效 DUKE3D.CFG，自動寫入無聲 320×200 預設設定檔，
     * 避免卡在「Please run SETUP.EXE」。
     *
     * @return 若本次有新寫入設定檔則回傳 true
     */
    public static boolean ensureDuke3dConfig(Path gameDir) throws IOException {
        if (gameDir == null || !Files.isDirectory(gameDir)) {
            return false;
        }
        Path existing = null;
        try (Stream<Path> stream = Files.list(gameDir)) {
            existing = stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equalsIgnoreCase("DUKE3D.CFG"))
                    .findFirst()
                    .orElse(null);
        }
        if (existing != null) {
            String content = new String(Files.readAllBytes(existing), StandardCharsets.ISO_8859_1);
            if (content.contains("[Screen Setup]") && content.contains("ScreenWidth")) {
                return false;
            }
        }
        Path target = existing != null ? existing : gameDir.resolve("DUKE3D.CFG");
        Files.write(target, buildDefaultDuke3dCfg().getBytes(StandardCharsets.US_ASCII));
        return true;
    }

    public static String buildDefaultDuke3dCfg() {
        return "[Setup]\r\n"
                + ";Setup File for Duke Nukem 3D (auto-generated by SysHelper)\r\n"
                + "SetupVersion = \"1.3D\"\r\n"
                + "\r\n"
                + "[Screen Setup]\r\n"
                + "ScreenMode = 2\r\n"
                + "ScreenWidth = 320\r\n"
                + "ScreenHeight = 200\r\n"
                + "\r\n"
                + "[Sound Setup]\r\n"
                + "FXDevice = 13\r\n"
                + "MusicDevice = 13\r\n"
                + "FXVolume = 220\r\n"
                + "MusicVolume = 200\r\n"
                + "NumVoices = 8\r\n"
                + "NumChannels = 2\r\n"
                + "NumBits = 1\r\n"
                + "MixRate = 11000\r\n"
                + "MidiPort = 0x330\r\n"
                + "BlasterAddress = 0x220\r\n"
                + "BlasterType = 6\r\n"
                + "BlasterInterrupt = 7\r\n"
                + "BlasterDma8 = 1\r\n"
                + "BlasterDma16 = 5\r\n"
                + "BlasterEmu = 0x620\r\n"
                + "ReverseStereo = 0\r\n"
                + "\r\n"
                + "[KeyDefinitions]\r\n"
                + "Move_Forward = \"Up\" \"Kpad8\"\r\n"
                + "Move_Backward = \"Down\" \"Kpad2\"\r\n"
                + "Turn_Left = \"Left\" \"Kpad4\"\r\n"
                + "Turn_Right = \"Right\" \"KPad6\"\r\n"
                + "Strafe = \"LAlt\" \"RAlt\"\r\n"
                + "Fire = \"LCtrl\" \"RCtrl\"\r\n"
                + "Open = \"Space\" \"\"\r\n"
                + "Run = \"LShift\" \"RShift\"\r\n"
                + "AutoRun = \"CapLck\" \"\"\r\n"
                + "Jump = \"A\" \"/\"\r\n"
                + "Crouch = \"Z\" \"\"\r\n"
                + "Look_Up = \"PgUp\" \"Kpad9\"\r\n"
                + "Look_Down = \"PgDn\" \"Kpad3\"\r\n"
                + "Look_Left = \"Insert\" \"Kpad0\"\r\n"
                + "Look_Right = \"Delete\" \"Kpad.\"\r\n"
                + "Strafe_Left = \",\" \"\"\r\n"
                + "Strafe_Right = \".\" \"\"\r\n"
                + "Aim_Up = \"Home\" \"KPad7\"\r\n"
                + "Aim_Down = \"End\" \"Kpad1\"\r\n"
                + "Weapon_1 = \"1\" \"\"\r\n"
                + "Weapon_2 = \"2\" \"\"\r\n"
                + "Weapon_3 = \"3\" \"\"\r\n"
                + "Weapon_4 = \"4\" \"\"\r\n"
                + "Weapon_5 = \"5\" \"\"\r\n"
                + "Weapon_6 = \"6\" \"\"\r\n"
                + "Weapon_7 = \"7\" \"\"\r\n"
                + "Weapon_8 = \"8\" \"\"\r\n"
                + "Weapon_9 = \"9\" \"\"\r\n"
                + "Weapon_10 = \"0\" \"\"\r\n"
                + "Inventory = \"Enter\" \"KpdEnt\"\r\n"
                + "Inventory_Left = \"[\" \"\"\r\n"
                + "Inventory_Right = \"]\" \"\"\r\n"
                + "Holo_Duke = \"H\" \"\"\r\n"
                + "Jetpack = \"J\" \"\"\r\n"
                + "NightVision = \"N\" \"\"\r\n"
                + "MedKit = \"M\" \"\"\r\n"
                + "TurnAround = \"BakSpc\" \"\"\r\n"
                + "Map = \"Tab\" \"\"\r\n"
                + "Shrink_Screen = \"-\" \"Kpad-\"\r\n"
                + "Enlarge_Screen = \"=\" \"Kpad+\"\r\n"
                + "Center_View = \"KPad5\" \"\"\r\n"
                + "\r\n"
                + "[Controls]\r\n"
                + "ControllerType = 1\r\n"
                + "MouseSensitivity = 32768\r\n"
                + "MouseButton0 = \"Fire\"\r\n"
                + "MouseButton1 = \"Strafe\"\r\n"
                + "MouseButton2 = \"Move_Forward\"\r\n";
    }

    /**
     * 產生供 jDOSBox 啟動的臨時設定檔，將遊戲資料夾掛載為 C: 並執行指定啟動指令。
     */
    public static Path writeLaunchConf(Path targetConf,
                                       Path gameDir,
                                       List<String> launchCommands,
                                       DosGamePreset preset,
                                       boolean nosound) throws IOException {
        DosGamePreset p = preset != null ? preset : DosGamePreset.GENERIC;
        Files.createDirectories(targetConf.getParent());
        String mountPath = gameDir.toAbsolutePath().normalize().toString().replace("\\", "/");

        StringBuilder sb = new StringBuilder();
        sb.append("[sdl]\n");
        sb.append("fullscreen=false\n");
        sb.append("autolock=false\n");
        sb.append("usescancodes=true\n\n");

        sb.append("[dosbox]\n");
        sb.append("machine=svga_s3\n");
        sb.append("memsize=").append(p.memSizeMb()).append("\n\n");

        sb.append("[render]\n");
        sb.append("frameskip=0\n");
        sb.append("aspect=true\n");
        sb.append("scaler=none\n\n");

        sb.append("[cpu]\n");
        sb.append("core=dynamic\n");
        sb.append("cputype=auto\n");
        sb.append("cycles=").append(p.cycles()).append("\n\n");

        sb.append("[mixer]\n");
        sb.append("nosound=").append(nosound ? "true" : "false").append("\n");
        sb.append("rate=22050\n");
        sb.append("blocksize=2048\n");
        sb.append("prebuffer=20\n\n");

        sb.append("[sblaster]\n");
        sb.append("sbtype=sb16\n");
        sb.append("sbbase=220\n");
        sb.append("irq=7\n");
        sb.append("dma=1\n");
        sb.append("hdma=5\n\n");

        sb.append("[autoexec]\n");
        sb.append("@echo off\n");
        sb.append("mount c \"").append(mountPath).append("\"\n");
        sb.append("c:\n");
        if (launchCommands != null) {
            for (String cmd : launchCommands) {
                if (cmd != null && !cmd.trim().isEmpty()) {
                    String trimmed = cmd.trim();
                    String lower = trimmed.toLowerCase(Locale.ROOT);
                    if (lower.endsWith(".bat") && !lower.startsWith("call ")) {
                        sb.append("call ").append(trimmed).append("\n");
                    } else {
                        sb.append(trimmed).append("\n");
                    }
                }
            }
        }
        sb.append("exit\n");

        Files.write(targetConf, sb.toString().getBytes(StandardCharsets.UTF_8));
        return targetConf;
    }
}
