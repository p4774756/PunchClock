package com.example.plugin.dosbox;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 啟動前確認遊戲本身的音效設定沒有被關掉。
 *
 * <p>內建試玩包附的設定檔可能把音效設成「無」：
 * <ul>
 *   <li>魔獸爭霸 II {@code war2.ini}：{@code music=-1}、{@code sfx=-1} 代表關閉音樂／音效，
 *       即使 DOSBox 有模擬 Sound Blaster、工具列也切到「音效：開」，遊戲仍然完全沒聲音。</li>
 *   <li>毀滅公爵 3D {@code DUKE3D.CFG}：{@code FXDevice}、{@code MusicDevice} 的 {@code 0} 是 Sound Blaster，
 *       {@code 13}（NumSoundCards）才是「無」。（1.1.3 誤把 0 當成關閉並改成 13，反而關掉了音效與音樂，
 *       所以這裡把 13 改回 0，並確保 MusicToggle 沒被關掉。）</li>
 * </ul>
 * 只在偵測到「關閉」時改成 Sound Blaster 設定；使用者自己調過的其他值不動。
 */
final class DosGameSoundSetup {

    private DosGameSoundSetup() {
    }

    /** @return 是否修改了任何設定檔 */
    static boolean enableSoundIfDisabled(Path gameDir, DosGamePreset preset) {
        if (gameDir == null || !Files.isDirectory(gameDir) || preset == null) {
            return false;
        }
        try {
            switch (preset) {
                case WARCRAFT2:
                    return enableWarcraft2(gameDir);
                case DUKE3D:
                    return enableDuke3d(gameDir);
                default:
                    return false;
            }
        } catch (IOException e) {
            return false;
        }
    }

    static boolean enableWarcraft2(Path gameDir) throws IOException {
        Path ini = findIgnoreCase(gameDir, "war2.ini");
        if (ini == null) {
            return false;
        }
        String text = new String(Files.readAllBytes(ini), StandardCharsets.ISO_8859_1);
        String updated = text;
        updated = replaceDisabled(updated, "music", "100");
        updated = replaceDisabled(updated, "sfx", "100");
        if (updated.equals(text)) {
            return false;
        }
        Files.write(ini, updated.getBytes(StandardCharsets.ISO_8859_1));
        return true;
    }

    private static String replaceDisabled(String text, String key, String value) {
        Pattern p = Pattern.compile("(?im)^(\\s*" + key + "\\s*=\\s*)-\\d+(\\s*)$");
        Matcher m = p.matcher(text);
        return m.replaceAll("$1" + value + "$2");
    }

    static boolean enableDuke3d(Path gameDir) throws IOException {
        Path cfg = findIgnoreCase(gameDir, "DUKE3D.CFG");
        if (cfg == null) {
            return false;
        }
        String text = new String(Files.readAllBytes(cfg), StandardCharsets.ISO_8859_1);
        String updated = text.replaceAll("(?im)^(\\s*FXDevice\\s*=\\s*)13\\s*$", "$10");
        updated = updated.replaceAll("(?im)^(\\s*MusicDevice\\s*=\\s*)13\\s*$", "$10");
        updated = updated.replaceAll("(?im)^(\\s*MusicToggle\\s*=\\s*)0\\s*$", "$11");
        updated = updated.replaceAll("(?im)^(\\s*SoundToggle\\s*=\\s*)0\\s*$", "$11");
        if (updated.equals(text)) {
            return false;
        }
        Files.write(cfg, updated.getBytes(StandardCharsets.ISO_8859_1));
        return true;
    }

    private static Path findIgnoreCase(Path dir, String name) throws IOException {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT)))
                    .findFirst()
                    .orElse(null);
        }
    }
}
