package jdos.cpu.core_dynamic;

import jdos.misc.setup.Section;
import jdos.misc.setup.Section_prop;

/**
 * SysHelper 修改（#1649）：原版的 javassist 動態重編譯器整個拿掉，改成不做事的替身。
 * 外掛不帶 javassist、不開背景編譯緒；模擬器一律走直譯（dynamic 核心的區塊快取仍可用）。
 * 原始實作見 jDOSBox（GPL-2.0）src/main/java/jdos/cpu/core_dynamic/Compiler.java。
 */
public class Compiler extends Helper {
    public static int compiledMethods = 0;
    public static long compiledOps = 0;
    public static boolean saveClasses = false;
    public static int min_block_size = 1;
    public static boolean alwayUseFastVersion = false;
    static public final boolean ENABLED = false;
    public static int processorCount = 0;
    public static boolean thowException = false;

    static public void compile(DecodeBlock block) {
    }

    static public void removeFromQueue(DecodeBlock block) {
    }

    static public Op do_compile(Op op) {
        return null;
    }

    final public static Section.SectionFunction Compiler_Init = new Section.SectionFunction() {
        public void call(Section newconfig) {
            Section_prop section = (Section_prop) newconfig;
            DecodeBlock.compileThreshold = section.Get_int("threshold");
            min_block_size = section.Get_int("min_block_size");
        }
    };
}
