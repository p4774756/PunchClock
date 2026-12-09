package com.example.plugin.compat;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * #1619 外掛 jar 的靜態相容檢查：讀每個 class 的常數池，找出外掛自己沒帶、要由主程式（或 JDK）提供的
 * 類別、方法與欄位，再到指定的主程式 class loader 裡逐一找。找不到就代表外掛用了這版主程式沒有的 API，
 * 真的跑起來時才會在某個按鈕上丟 NoSuchMethodError／NoClassDefFoundError。
 *
 * <p>只看 com.example.*（主程式與外掛 API）和主程式內附的 Gson。只看常數池（Class、Fieldref、Methodref、InterfaceMethodref），不跑外掛程式碼，所以不受畫面或網路影響。
 */
public final class PluginApiReferences {

    private PluginApiReferences() {
    }

    /** 常數池裡的一筆成員參照。kind：field／method。 */
    static final class MemberRef {
        final String owner;
        final String name;
        final String descriptor;
        final boolean field;

        MemberRef(String owner, String name, String descriptor, boolean field) {
            this.owner = owner;
            this.name = name;
            this.descriptor = descriptor;
            this.field = field;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof MemberRef)) {
                return false;
            }
            MemberRef m = (MemberRef) o;
            return field == m.field && owner.equals(m.owner) && name.equals(m.name) && descriptor.equals(m.descriptor);
        }

        @Override
        public int hashCode() {
            return (owner + "." + name + descriptor + field).hashCode();
        }
    }

    static final class Refs {
        final Set<String> definedClasses = new HashSet<>();
        final Set<String> classes = new LinkedHashSet<>();
        final Set<MemberRef> members = new LinkedHashSet<>();
    }

    /**
     * 找出 jar 用到、但 {@code core} 找不到的 API。
     *
     * @param core 主程式 class loader（它的 parent 應該能找到 JDK）
     * @return 缺少的項目，排好序；空的代表都找得到
     */
    public static List<String> missing(Path jar, ClassLoader core) throws IOException {
        Refs refs = scan(jar);
        Set<String> problems = new TreeSet<>();
        for (String internal : refs.classes) {
            if (refs.definedClasses.contains(internal) || !coreApi(internal)) {
                continue;
            }
            if (load(internal, core) == null) {
                problems.add("缺類別 " + internal.replace('/', '.'));
            }
        }
        for (MemberRef m : refs.members) {
            if (refs.definedClasses.contains(m.owner) || !coreApi(m.owner)) {
                continue;
            }
            Class<?> owner = load(m.owner, core);
            if (owner == null) {
                problems.add("缺類別 " + m.owner.replace('/', '.'));
                continue;
            }
            boolean ok = m.field ? hasField(owner, m.name, m.descriptor) : hasMethod(owner, m.name, m.descriptor);
            if (!ok) {
                problems.add((m.field ? "缺欄位 " : "缺方法 ") + m.owner.replace('/', '.') + "." + m.name + m.descriptor);
            }
        }
        return new ArrayList<>(problems);
    }

    /**
     * 只檢查主程式提供的 API（com.example.*，含外掛 API；以及主程式內附的 Gson）。外掛自帶的第三方函式庫
     * 常有選用相依（缺了也只走備援路徑），算進來只會誤報。
     */
    static boolean coreApi(String internal) {
        return internal.startsWith("com/example/") || internal.startsWith("com/google/gson/");
    }

    static Refs scan(Path jar) throws IOException {
        Refs refs = new Refs();
        try (JarFile jf = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> en = jf.entries();
            List<byte[]> classes = new ArrayList<>();
            while (en.hasMoreElements()) {
                JarEntry e = en.nextElement();
                String name = e.getName();
                if (!name.endsWith(".class") || name.startsWith("META-INF/") || name.endsWith("module-info.class")) {
                    continue;
                }
                refs.definedClasses.add(name.substring(0, name.length() - ".class".length()));
                try (InputStream in = jf.getInputStream(e)) {
                    classes.add(readAll(in));
                }
            }
            for (byte[] bytes : classes) {
                parse(bytes, refs);
            }
        }
        return refs;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static void parse(byte[] bytes, Refs refs) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(bytes));
        if (in.readInt() != 0xCAFEBABE) {
            return;
        }
        in.readUnsignedShort();
        in.readUnsignedShort();
        int count = in.readUnsignedShort();
        int[] tag = new int[count];
        String[] utf = new String[count];
        int[] a = new int[count];
        int[] b = new int[count];
        for (int i = 1; i < count; i++) {
            int t = in.readUnsignedByte();
            tag[i] = t;
            switch (t) {
                case 1: utf[i] = in.readUTF(); break;
                case 3: case 4: in.readInt(); break;
                case 5: case 6: in.readLong(); i++; break;
                case 7: case 8: case 16: case 19: case 20: a[i] = in.readUnsignedShort(); break;
                case 9: case 10: case 11: case 12: case 17: case 18:
                    a[i] = in.readUnsignedShort();
                    b[i] = in.readUnsignedShort();
                    break;
                case 15: in.readUnsignedByte(); in.readUnsignedShort(); break;
                default: throw new IOException("未知的常數池 tag " + t);
            }
        }
        for (int i = 1; i < count; i++) {
            if (tag[i] == 7) {
                String name = utf[a[i]];
                String elem = elementClass(name);
                if (elem != null) {
                    refs.classes.add(elem);
                }
            } else if (tag[i] == 9 || tag[i] == 10 || tag[i] == 11) {
                String owner = utf[a[a[i]]];
                String elem = elementClass(owner);
                if (elem == null) {
                    continue; // 陣列的 clone() 之類
                }
                if (!elem.equals(owner)) {
                    continue;
                }
                int nat = b[i];
                refs.members.add(new MemberRef(owner, utf[a[nat]], utf[b[nat]], tag[i] == 9));
            }
        }
    }

    /** "[[Lcom/x/Y;" → "com/x/Y"；基本型別陣列回 null。 */
    private static String elementClass(String name) {
        if (!name.startsWith("[")) {
            return name;
        }
        int i = 0;
        while (name.charAt(i) == '[') {
            i++;
        }
        if (name.charAt(i) == 'L') {
            return name.substring(i + 1, name.length() - 1);
        }
        return null;
    }

    private static Class<?> load(String internal, ClassLoader core) {
        try {
            return Class.forName(internal.replace('/', '.'), false, core);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    private static boolean hasField(Class<?> owner, String name, String desc) {
        for (Class<?> c : hierarchy(owner)) {
            try {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getName().equals(name) && descriptor(f.getType()).equals(desc)) {
                        return true;
                    }
                }
            } catch (LinkageError e) {
                return false;
            }
        }
        return false;
    }

    private static boolean hasMethod(Class<?> owner, String name, String desc) {
        if (owner.isArray()) {
            return true;
        }
        try {
            if ("<init>".equals(name)) {
                for (Constructor<?> k : owner.getDeclaredConstructors()) {
                    if (methodDescriptor(k.getParameterTypes(), void.class).equals(desc)) {
                        return true;
                    }
                }
                return false;
            }
            for (Class<?> c : hierarchy(owner)) {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(name) && methodDescriptor(m.getParameterTypes(), m.getReturnType()).equals(desc)) {
                        return true;
                    }
                }
            }
            // 簽章多型（MethodHandle.invoke 等）：名稱對得上就算
            if (owner == java.lang.invoke.MethodHandle.class || owner == java.lang.invoke.VarHandle.class) {
                for (Method m : owner.getDeclaredMethods()) {
                    if (m.getName().equals(name)) {
                        return true;
                    }
                }
            }
        } catch (LinkageError e) {
            return false;
        }
        return false;
    }

    private static List<Class<?>> hierarchy(Class<?> start) {
        List<Class<?>> out = new ArrayList<>();
        Set<Class<?>> seen = new HashSet<>();
        Deque<Class<?>> todo = new ArrayDeque<>();
        todo.add(start);
        while (!todo.isEmpty()) {
            Class<?> c = todo.poll();
            if (!seen.add(c)) {
                continue;
            }
            out.add(c);
            if (c.getSuperclass() != null) {
                todo.add(c.getSuperclass());
            }
            for (Class<?> i : c.getInterfaces()) {
                todo.add(i);
            }
            if (c.isInterface()) {
                todo.add(Object.class);
            }
        }
        return out;
    }

    static String methodDescriptor(Class<?>[] params, Class<?> ret) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : params) {
            sb.append(descriptor(p));
        }
        return sb.append(')').append(descriptor(ret)).toString();
    }

    static String descriptor(Class<?> c) {
        if (c.isArray()) {
            return c.getName().replace('.', '/');
        }
        if (c.isPrimitive()) {
            if (c == void.class) return "V";
            if (c == int.class) return "I";
            if (c == long.class) return "J";
            if (c == boolean.class) return "Z";
            if (c == byte.class) return "B";
            if (c == char.class) return "C";
            if (c == short.class) return "S";
            if (c == float.class) return "F";
            if (c == double.class) return "D";
        }
        return "L" + c.getName().replace('.', '/') + ";";
    }
}
