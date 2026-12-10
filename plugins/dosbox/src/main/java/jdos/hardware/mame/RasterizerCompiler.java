package jdos.hardware.mame;

import java.io.IOException;
import java.util.zip.ZipOutputStream;

/**
 * SysHelper 修改（#1649）：拿掉 javassist 的 Voodoo 光柵器編譯，改走原本的通用光柵器。
 * 原始實作見 jDOSBox（GPL-2.0）src/main/java/jdos/hardware/mame/RasterizerCompiler.java。
 */
public class RasterizerCompiler extends RasterizerCompilerCommon {
    public static boolean saveClasses = false;

    static public void save(ZipOutputStream out) throws IOException {
    }

    static public void load() {
    }

    static public void compile(raster_info info, int tmuCount, int colorPath, int alphaMode, int fogMode,
                               int fbzMode, int textureMode0, int textureMode1) {
    }
}
