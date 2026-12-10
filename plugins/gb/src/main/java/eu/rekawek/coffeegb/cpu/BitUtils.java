package eu.rekawek.coffeegb.cpu;

public final class BitUtils {

    /** 取代 Guava Preconditions.checkArgument（SysHelper 移植：不帶 Guava）。 */
    public static void checkArgument(boolean expression) {
        if (!expression) {
            throw new IllegalArgumentException();
        }
    }

    public static void checkArgument(boolean expression, String template, Object arg) {
        if (!expression) {
            checkArgument(false, template, new Object[] {arg});
        }
    }

    public static void checkArgument(boolean expression, String template, Object... args) {
        if (!expression) {
            String m = template;
            for (Object a : args) {
                m = m.replaceFirst("\\{\\}", java.util.regex.Matcher.quoteReplacement(String.valueOf(a)));
            }
            throw new IllegalArgumentException(m);
        }
    }


    private BitUtils() {
    }

    public static int getMSB(int word) {
        checkWordArgument("word", word);
        return word >> 8;
    }

    public static int getLSB(int word) {
        checkWordArgument("word", word);
        return word & 0xff;
    }

    public static int toWord(int[] bytes) {
        return toWord(bytes[1], bytes[0]);
    }

    public static int toWord(int msb, int lsb) {
        checkByteArgument("msb", msb);
        checkByteArgument("lsb", lsb);
        return (msb << 8) | lsb;
    }

    public static boolean getBit(int byteValue, int position) {
        return (byteValue & (1 << position)) != 0;
    }

    public static int setBit(int byteValue, int position, boolean value) {
        return value ? setBit(byteValue, position) : clearBit(byteValue, position);
    }

    public static int setBit(int byteValue, int position) {
        checkByteArgument("byteValue", byteValue);
        return (byteValue | (1 << position)) & 0xff;
    }

    public static int clearBit(int byteValue, int position) {
        checkByteArgument("byteValue", byteValue);
        return ~(1 << position) & byteValue & 0xff;
    }

    public static int toSigned(int byteValue) {
        if ((byteValue & (1 << 7)) == 0) {
            return byteValue;
        } else {
            return byteValue - 0x100;
        }
    }

    public static void checkByteArgument(String argumentName, int argument) {
        checkArgument(argument >= 0 && argument <= 0xff, "Argument {} should be a byte", argumentName);
    }

    public static void checkWordArgument(String argumentName, int argument) {
        checkArgument(argument >= 0 && argument <= 0xffff, "Argument {} should be a word", argumentName);
    }

}
