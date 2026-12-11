package com.example.plugin.classicgames;

import java.util.Locale;

/** 執行平台（作業系統＋處理器）。引擎下載依這個挑對應的發行檔。 */
enum Platform {
    MAC_X64("macOS Intel"),
    MAC_ARM64("macOS Apple 晶片"),
    WINDOWS_X64("Windows x64"),
    WINDOWS_X86("Windows 32 位元"),
    LINUX_X64("Linux x64"),
    OTHER("其他平台");

    final String label;

    Platform(String label) {
        this.label = label;
    }

    boolean isMac() {
        return this == MAC_X64 || this == MAC_ARM64;
    }

    boolean isWindows() {
        return this == WINDOWS_X64 || this == WINDOWS_X86;
    }

    /** 目前這台電腦。 */
    static Platform current() {
        return detect(System.getProperty("os.name"), System.getProperty("os.arch"));
    }

    static Platform detect(String osName, String osArch) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        String arch = osArch == null ? "" : osArch.toLowerCase(Locale.ROOT);
        boolean x64 = arch.equals("x86_64") || arch.equals("amd64") || arch.equals("x64");
        boolean arm64 = arch.equals("aarch64") || arch.equals("arm64");
        boolean x86 = arch.equals("x86") || arch.equals("i386") || arch.equals("i486") || arch.equals("i586")
                || arch.equals("i686");
        if (os.contains("mac") || os.contains("darwin")) {
            if (x64) {
                return MAC_X64;
            }
            if (arm64) {
                return MAC_ARM64;
            }
            return OTHER;
        }
        if (os.contains("win")) {
            if (x64) {
                return WINDOWS_X64;
            }
            if (x86) {
                return WINDOWS_X86;
            }
            return OTHER;
        }
        if (os.contains("linux") && x64) {
            return LINUX_X64;
        }
        return OTHER;
    }
}
