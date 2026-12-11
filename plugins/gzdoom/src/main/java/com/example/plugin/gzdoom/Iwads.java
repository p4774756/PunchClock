package com.example.plugin.gzdoom;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 遊戲主資料檔（IWAD）：掃描、辨識與匯入（#1727）。
 *
 * <p>使用者自備的 GOG／Steam 版（{@code DOOM.WAD}、{@code DOOM2.WAD}、{@code PLUTONIA.WAD}、{@code TNT.WAD}、
 * {@code HERETIC.WAD}、{@code HEXEN.WAD}…）或免費的 Freedoom，都複製一份到外掛的 {@code iwads/} 資料夾，
 * 之後搬動或刪掉原本的遊戲資料夾也不影響。檔頭必須是 {@code IWAD}；追加關卡（PWAD）不能當主資料檔。
 */
final class Iwads {

    static final String DIR = "iwads";
    /** 已知 IWAD 檔名（小寫）→ 顯示名稱；清單順序就是選單順序。 */
    static final Map<String, String> KNOWN;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("doom.wad", "毀滅戰士（DOOM）");
        m.put("doom2.wad", "毀滅戰士 II（DOOM II）");
        m.put("plutonia.wad", "最終毀滅：Plutonia 實驗");
        m.put("tnt.wad", "最終毀滅：TNT 邪惡進化");
        m.put("doom1.wad", "毀滅戰士 共享版");
        m.put("heretic.wad", "異教徒（Heretic）");
        m.put("heretic1.wad", "異教徒 共享版");
        m.put("hexen.wad", "毀滅巫師（Hexen）");
        m.put("strife1.wad", "Strife");
        m.put("chex.wad", "Chex Quest");
        m.put("freedoom1.wad", "Freedoom 第一部（免費）");
        m.put("freedoom2.wad", "Freedoom 第二部（免費）");
        m.put("freedm.wad", "FreeDM（免費對戰地圖）");
        KNOWN = Collections.unmodifiableMap(m);
    }

    /** 檔頭種類。 */
    enum Kind { IWAD, PWAD, OTHER }

    private Iwads() {
    }

    /** 讀前 4 個位元組判斷是 IWAD、PWAD 還是別的檔案。 */
    static Kind kind(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return Kind.OTHER;
        }
        byte[] head = new byte[4];
        try (InputStream in = Files.newInputStream(file)) {
            if (in.readNBytes(head, 0, 4) < 4) {
                return Kind.OTHER;
            }
        } catch (IOException e) {
            return Kind.OTHER;
        }
        String s = new String(head, java.nio.charset.StandardCharsets.US_ASCII);
        return "IWAD".equals(s) ? Kind.IWAD : "PWAD".equals(s) ? Kind.PWAD : Kind.OTHER;
    }

    static boolean isIwad(Path file) {
        return kind(file) == Kind.IWAD;
    }

    /** 選單上顯示的名稱：認得的用中文名，其他用檔名。 */
    static String label(Path iwad) {
        String n = iwad.getFileName().toString();
        String known = KNOWN.get(n.toLowerCase(Locale.ROOT));
        return known != null ? known : n;
    }

    /** 存檔與雲端代號用的短名：{@code DOOM2.WAD} → {@code doom2}。 */
    static String key(Path iwad) {
        String n = iwad.getFileName().toString().toLowerCase(Locale.ROOT);
        if (n.endsWith(".wad")) {
            n = n.substring(0, n.length() - 4);
        }
        String k = n.replaceAll("[^a-z0-9._-]", "-");
        if (k.isEmpty() || k.equals(".") || k.equals("..")) {
            k = "iwad";
        }
        return k.length() > 40 ? k.substring(0, 40) : k;
    }

    /** {@code dir} 裡的 IWAD（只看這一層），依 {@link #KNOWN} 的順序、其餘依檔名排序。 */
    static List<Path> installed(Path dir) {
        List<Path> out = new ArrayList<>();
        if (dir == null || !Files.isDirectory(dir)) {
            return out;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".wad") && isIwad(p)) {
                    out.add(p);
                }
            }
        } catch (IOException e) {
            return out;
        }
        List<String> order = new ArrayList<>(KNOWN.keySet());
        out.sort((a, b) -> {
            int ia = order.indexOf(a.getFileName().toString().toLowerCase(Locale.ROOT));
            int ib = order.indexOf(b.getFileName().toString().toLowerCase(Locale.ROOT));
            ia = ia < 0 ? Integer.MAX_VALUE : ia;
            ib = ib < 0 ? Integer.MAX_VALUE : ib;
            if (ia != ib) {
                return Integer.compare(ia, ib);
            }
            return a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString());
        });
        return out;
    }

    /**
     * 使用者選的檔案或資料夾裡的 IWAD。選資料夾時往下找四層（GOG 版常放在 {@code base/}、Steam 版在
     * {@code base/} 或 {@code rerelease/} 之類的子資料夾）。
     */
    static List<Path> scan(Path fileOrDir) throws IOException {
        List<Path> out = new ArrayList<>();
        if (fileOrDir == null) {
            return out;
        }
        if (Files.isRegularFile(fileOrDir)) {
            if (isIwad(fileOrDir)) {
                out.add(fileOrDir);
            }
            return out;
        }
        if (Files.isDirectory(fileOrDir)) {
            try (java.util.stream.Stream<Path> s = Files.walk(fileOrDir, 4)) {
                s.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".wad"))
                        .filter(Iwads::isIwad)
                        .sorted()
                        .forEach(out::add);
            }
        }
        return out;
    }

    /** 選的不是 IWAD 時給使用者看的說明。 */
    static String rejectReason(Path file) {
        Kind k = kind(file);
        if (k == Kind.PWAD) {
            return file.getFileName() + " 是追加關卡（PWAD），請選原版遊戲的主資料檔（例如 DOOM2.WAD）";
        }
        return file.getFileName() + " 不是遊戲主資料檔（IWAD）";
    }

    /** 複製到 {@code dir}（檔名轉小寫；同名就覆蓋），回傳複製後的路徑。 */
    static Path importInto(Path iwad, Path dir) throws IOException {
        if (!isIwad(iwad)) {
            throw new IOException(rejectReason(iwad));
        }
        Files.createDirectories(dir);
        String name = iwad.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".wad")) {
            name = name + ".wad";
        }
        Path target = Archives.safeResolve(dir, name);
        if (target.toAbsolutePath().normalize().equals(iwad.toAbsolutePath().normalize())) {
            return target;
        }
        Path tmp = target.resolveSibling(name + ".part");
        try {
            Files.copy(iwad, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return target;
    }
}
