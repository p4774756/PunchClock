package com.example.plugin;

import com.example.plugin.fixture.FixturePlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** 測試工具：做出只含 {@link FixturePlugin} 的外掛 jar，以及看不到 fixture 套件的父載入器。 */
final class PluginJars {

    static final String FIXTURE_PREFIX = "com.example.plugin.fixture.";

    private PluginJars() {
    }

    static Path write(Path jar, String id, String name, String version, String minCore, int api) throws IOException {
        return write(jar, manifest(id, name, version, minCore, api), true);
    }

    static String manifest(String id, String name, String version, String minCore, int api) {
        return "id=" + id + "\nname=" + name + "\nversion=" + version
                + "\nminCoreVersion=" + minCore + "\napiVersion=" + api + "\n";
    }

    static Path writeCoreJar(Path jar, String version, String sourceDigest) throws IOException {
        Files.createDirectories(jar.getParent());
        String props = "version=" + version + "\nsourceDigest=" + sourceDigest + "\n";
        try (OutputStream out = Files.newOutputStream(jar);
             JarOutputStream zip = new JarOutputStream(out)) {
            zip.putNextEntry(new JarEntry("version.properties"));
            zip.write(props.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }

    static Path write(Path jar, String manifest, boolean withClass) throws IOException {
        Files.createDirectories(jar.getParent());
        try (OutputStream out = Files.newOutputStream(jar);
             JarOutputStream zip = new JarOutputStream(out)) {
            if (manifest != null) {
                zip.putNextEntry(new JarEntry(PluginApi.MANIFEST_PATH));
                zip.write(manifest.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            if (withClass) {
                zip.putNextEntry(new JarEntry("META-INF/services/" + SysHelperPlugin.class.getName()));
                zip.write((FixturePlugin.class.getName() + "\n").getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                String path = FixturePlugin.class.getName().replace('.', '/') + ".class";
                zip.putNextEntry(new JarEntry(path));
                try (InputStream in = PluginJars.class.getClassLoader().getResourceAsStream(path)) {
                    in.transferTo(zip);
                }
                zip.closeEntry();
            }
        }
        return jar;
    }

    /** 父載入器：主程式類別照常，fixture 套件與外掛清單看不到（模擬外掛只存在 jar 裡）。 */
    static ClassLoader hidingParent() {
        ClassLoader base = PluginJars.class.getClassLoader();
        return new ClassLoader(base) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith(FIXTURE_PREFIX)) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }

            @Override
            public URL getResource(String name) {
                if (name.startsWith("META-INF/services/") || name.equals(PluginApi.MANIFEST_PATH)) {
                    return null;
                }
                return super.getResource(name);
            }

            @Override
            public java.util.Enumeration<URL> getResources(String name) throws IOException {
                if (name.startsWith("META-INF/services/") || name.equals(PluginApi.MANIFEST_PATH)) {
                    return java.util.Collections.emptyEnumeration();
                }
                return super.getResources(name);
            }
        };
    }
}
