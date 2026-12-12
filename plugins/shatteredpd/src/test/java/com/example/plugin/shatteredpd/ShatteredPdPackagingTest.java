package com.example.plugin.shatteredpd;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginDescriptor;
import org.junit.Test;

import java.io.InputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 外掛清單（id、名稱、分類、API、最低主程式版本）與 ServiceLoader 註冊（#1781）。 */
public class ShatteredPdPackagingTest {

    @Test
    public void manifestDeclaresGamesCategoryAndCoreRequirements() throws Exception {
        PluginDescriptor d;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            assertNotNull("缺少 " + PluginApi.MANIFEST_PATH, in);
            d = PluginDescriptor.parse(in);
        }
        assertEquals("shatteredpd", d.id());
        assertEquals("破碎的像素地牢", d.name());
        assertEquals("1.0.0", d.version());
        assertEquals(5, d.apiVersion());
        assertEquals("4.4.36", d.minCoreVersion());
        try (InputStream in = getClass().getClassLoader()
                .getResourceAsStream("META-INF/services/com.example.plugin.SysHelperPlugin")) {
            assertNotNull(in);
            String s = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(s, s.contains("com.example.plugin.shatteredpd.ShatteredPdPlugin"));
        }
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            String raw = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(raw, raw.contains("category=games"));
        }
    }
}
