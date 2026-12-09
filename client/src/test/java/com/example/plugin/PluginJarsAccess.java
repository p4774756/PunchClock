package com.example.plugin;

import java.io.IOException;
import java.nio.file.Path;

/** 讓其他套件的測試也能做出外掛 jar（#1559）。 */
public final class PluginJarsAccess {
    private PluginJarsAccess() {
    }

    public static Path write(Path jar, String id, String name, String version, String minCore, int api)
            throws IOException {
        return PluginJars.write(jar, id, name, version, minCore, api);
    }
}
