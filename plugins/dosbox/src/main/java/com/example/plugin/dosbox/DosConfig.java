package com.example.plugin.dosbox;

import java.nio.file.Path;
import java.util.Locale;

/** 產生每次開機用的 dosbox.conf（#1649）：預設靜音、不鎖滑鼠、不全螢幕，C: 掛到使用者選的資料夾。 */
final class DosConfig {

    private DosConfig() {
    }

    /**
     * @param mountDir 掛成 C: 的資料夾
     * @param program  要執行的 DOS 路徑（例如 {@code GAMES\PAL.EXE}）；{@code null} 表示停在命令列
     * @param sound    是否開音效（預設關）
     */
    static String build(Path mountDir, String program, boolean sound) {
        String dir = mountDir.toAbsolutePath().normalize().toString();
        if (dir.indexOf('"') >= 0) {
            throw new IllegalArgumentException("資料夾路徑不能含有雙引號");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[sdl]\n")
                .append("fullscreen=false\n")
                .append("autolock=false\n")
                .append("priority=lower,lowest\n")
                .append("[dosbox]\n")
                .append("machine=svga_s3\n")
                .append("memsize=16\n")
                .append("[render]\n")
                .append("frameskip=0\n")
                .append("aspect=false\n")
                .append("[cpu]\n")
                .append("core=auto\n")
                .append("cputype=auto\n")
                .append("cycles=auto\n")
                .append("[mixer]\n")
                .append("nosound=").append(!sound).append('\n')
                .append("[midi]\n")
                .append("mpu401=").append(sound ? "intelligent" : "none").append('\n')
                .append("mididevice=").append(sound ? "default" : "none").append('\n')
                .append("[speaker]\n")
                .append("pcspeaker=").append(sound).append('\n')
                .append("[ipx]\n")
                .append("ipx=false\n")
                .append("[autoexec]\n")
                .append("@echo off\n")
                .append("mount c \"").append(dir).append("\"\n")
                .append("c:\n");
        if (program != null && !program.isEmpty()) {
            String p = program.replace('/', '\\').toUpperCase(Locale.ROOT);
            int slash = p.lastIndexOf('\\');
            if (slash > 0) {
                sb.append("cd \\").append(p, 0, slash).append('\n');
            }
            sb.append(p.substring(slash + 1)).append('\n');
        }
        sb.append("@echo on\n");
        return sb.toString();
    }
}
