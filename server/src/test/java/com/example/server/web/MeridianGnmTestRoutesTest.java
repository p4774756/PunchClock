package com.example.server.web;

import com.example.server.ServerApp;
import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 確認不公開的 GNM Body 3D 模型對照測試頁資源完整且帶有 noindex 與 Apache 2.0 標示。 */
public class MeridianGnmTestRoutesTest {

    @Test
    public void gnmTestPageAssetsExistAndContainNoindexAndAttribution() throws Exception {
        String html = readText("/public/meridian-gnm-test.html");
        assertTrue(html.contains("noindex,nofollow"));
        assertTrue(html.contains("GNM Body"));
        assertTrue(html.contains("Apache License 2.0"));
        assertTrue(html.contains("{{SERVER_JS_BASE}}/meridian-gnm-test.js"));

        String js = readText("/public/js/meridian-gnm-test.js");
        assertTrue(js.contains("gnm-compare-points.json"));
        assertTrue(js.contains("./vendor/three.module.min.js"));
        assertTrue(js.contains("./vendor/GLTFLoader.js"));
        assertFalse("不可引入 Draco 或 WASM 解碼器以維持 CSP 安全", js.toLowerCase().contains("draco"));

        String json = readText("/public/meridian-gnm-test-data/gnm-compare-points.json");
        assertTrue(json.contains("gnm-body-v4-preview.glb"));
        assertTrue(json.contains("ST36"));
        assertTrue(json.contains("LI4"));

        String license = readText("/public/meridian-gnm-test-data/GNM-LICENSE-APACHE-2.0.txt");
        assertTrue(license.contains("Apache License"));

        try (InputStream glb = ServerApp.class.getResourceAsStream("/public/meridian-gnm-test-data/gnm-body-v4-preview.glb")) {
            assertNotNull("GNM GLB 資源必須存在於 classpath", glb);
            byte[] header = glb.readNBytes(4);
            assertTrue("GLB 必須以 glTF magic 開頭", header.length == 4 && new String(header, StandardCharsets.US_ASCII).equals("glTF"));
        }
    }

    private static String readText(String resourcePath) throws Exception {
        try (InputStream in = ServerApp.class.getResourceAsStream(resourcePath)) {
            assertNotNull("缺少資源: " + resourcePath, in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
