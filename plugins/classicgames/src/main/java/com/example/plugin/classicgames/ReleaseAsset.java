package com.example.plugin.classicgames;

/** GitHub Release 上的一個附檔。 */
final class ReleaseAsset {
    final String name;
    final String url;
    final long size;

    ReleaseAsset(String name, String url, long size) {
        this.name = name == null ? "" : name;
        this.url = url == null ? "" : url;
        this.size = size;
    }

    @Override
    public String toString() {
        return name;
    }
}
