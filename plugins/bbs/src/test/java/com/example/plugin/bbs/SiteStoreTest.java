package com.example.plugin.bbs;

import com.example.plugin.PluginSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SiteStoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void builtInsAreSelfAndPtt() throws Exception {
        SiteStore s = new SiteStore(PluginSettings.inDir(tmp.newFolder().toPath()), null);
        List<Site> all = s.all();
        assertEquals(2, all.size());
        assertEquals("自家 BBS 站", all.get(0).name);
        assertEquals("wss://ping-pong-server-jbot.onrender.com/ws/bbs", all.get(0).url);
        assertEquals(AnsiParser.Encoding.UTF8, all.get(0).encoding);
        assertTrue(all.get(0).builtIn);
        assertEquals("PTT", all.get(1).name);
        assertEquals("wss://ws.ptt.cc/bbs", all.get(1).url);
        assertEquals(AnsiParser.Encoding.BIG5, all.get(1).encoding);
    }

    @Test
    public void selfSiteFollowsPublicCloudServerOnly() {
        assertEquals("wss://my.example.com/ws/bbs", SiteStore.selfBbsUrl("https://my.example.com/"));
        assertEquals("wss://my.example.com:8443/ws/bbs", SiteStore.selfBbsUrl("https://my.example.com:8443"));
        String official = "wss://ping-pong-server-jbot.onrender.com/ws/bbs";
        assertEquals("本機中繼不轉 WebSocket，用官方站", official, SiteStore.selfBbsUrl("http://localhost:18080"));
        assertEquals(official, SiteStore.selfBbsUrl("https://192.168.1.5"));
        assertEquals(official, SiteStore.selfBbsUrl("http://plain.example.com"));
        assertEquals(official, SiteStore.selfBbsUrl("not a url"));
    }

    @Test
    public void addEditDeletePersist() throws Exception {
        PluginSettings settings = PluginSettings.inDir(tmp.newFolder().toPath());
        SiteStore s = new SiteStore(settings, null);
        Site a = s.add("老站", "telnet://bbs.example.org:2323", AnsiParser.Encoding.BIG5);
        Site b = s.add("新站", "wss://bbs.example.net/ws", AnsiParser.Encoding.UTF8);
        assertTrue(a.isTelnet());
        assertFalse(b.isTelnet());
        s.update(b.id, "新站改名", "ws://10.0.0.2:8080/bbs", AnsiParser.Encoding.BIG5);

        SiteStore again = new SiteStore(PluginSettings.inDir(settings.file().getParent()), null);
        assertEquals(4, again.all().size());
        Site b2 = again.find(b.id);
        assertEquals("新站改名", b2.name);
        assertEquals("ws://10.0.0.2:8080/bbs", b2.url);
        assertEquals(AnsiParser.Encoding.BIG5, b2.encoding);
        assertTrue(again.remove(a.id));
        assertFalse("內建站台不能刪", again.remove(SiteStore.PTT_ID));
        assertNull(new SiteStore(PluginSettings.inDir(settings.file().getParent()), null).find(a.id));
        try {
            again.update(SiteStore.SELF_ID, "x", "wss://x.y", AnsiParser.Encoding.UTF8);
            fail("內建站台不能修改");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void validation() throws Exception {
        SiteStore s = new SiteStore(PluginSettings.inDir(tmp.newFolder().toPath()), null);
        for (String[] bad : new String[][] {{"", "wss://a.b"}, {"x", ""}, {"x", "http://a.b"}, {"x", "wss://"},
                {"x", "telnet://"}}) {
            try {
                s.add(bad[0], bad[1], AnsiParser.Encoding.UTF8);
                fail(bad[0] + " " + bad[1]);
            } catch (IllegalArgumentException expected) {
                assertFalse(expected.getMessage().isEmpty());
            }
        }
        assertNull(Site.validate("ok", "telnet://ptt.cc"));
    }

    @Test
    public void remembersLastSiteAndIgnoresCorruptJson() throws Exception {
        PluginSettings settings = PluginSettings.inDir(tmp.newFolder().toPath());
        settings.putString(SiteStore.KEY_SITES, "{not json");
        SiteStore s = new SiteStore(settings, null);
        assertEquals(2, s.all().size());
        assertEquals(SiteStore.SELF_ID, s.lastSiteId());
        s.rememberLast(SiteStore.PTT_ID);
        assertEquals(SiteStore.PTT_ID, new SiteStore(settings, null).lastSiteId());
    }

    @Test
    public void autoLoginPersistsForCustomAndBuiltInSites() throws Exception {
        PluginSettings settings = PluginSettings.inDir(tmp.newFolder().toPath());
        SiteStore s = new SiteStore(settings, null);
        Site a = s.add("老站", "telnet://bbs.example.org", AnsiParser.Encoding.BIG5, " bob ", "pw1");
        assertEquals("bob", a.loginUser);
        s.setBuiltInLogin(SiteStore.SELF_ID, "小明", "");
        s.setBuiltInLogin(SiteStore.PTT_ID, "pttuser", "pttpw");

        SiteStore again = new SiteStore(PluginSettings.inDir(settings.file().getParent()), null);
        assertEquals("bob", again.find(a.id).loginUser);
        assertEquals("pw1", again.find(a.id).loginPass);
        assertEquals("小明", again.find(SiteStore.SELF_ID).loginUser);
        assertEquals("", again.find(SiteStore.SELF_ID).loginPass);
        assertEquals("pttpw", again.find(SiteStore.PTT_ID).loginPass);
        assertTrue(again.find(SiteStore.SELF_ID).builtIn);

        // 舊版 update（沒帶帳密）不會清掉已設的帳密
        again.update(a.id, "老站2", "telnet://bbs.example.org", AnsiParser.Encoding.BIG5);
        assertEquals("bob", again.find(a.id).loginUser);
        // 清空帳密
        again.setBuiltInLogin(SiteStore.SELF_ID, "", "");
        assertEquals("", new SiteStore(PluginSettings.inDir(settings.file().getParent()), null)
                .find(SiteStore.SELF_ID).loginUser);
    }

    @Test
    public void oldJsonWithoutLoginFieldsStillLoads() throws Exception {
        PluginSettings settings = PluginSettings.inDir(tmp.newFolder().toPath());
        settings.putString(SiteStore.KEY_SITES,
                "[{\"id\":\"x1\",\"name\":\"舊站\",\"url\":\"wss://old.example.com/ws\",\"encoding\":\"UTF-8\"}]");
        SiteStore s = new SiteStore(settings, null);
        Site old = s.find("x1");
        assertNotNull(old);
        assertEquals("", old.loginUser);
        assertEquals("", old.loginPass);
        assertFalse(old.hasAutoLogin());
    }

    @Test
    public void loginValidation() throws Exception {
        SiteStore s = new SiteStore(PluginSettings.inDir(tmp.newFolder().toPath()), null);
        try {
            s.add("x", "wss://a.b", AnsiParser.Encoding.UTF8, "a\nb", "");
            fail("換行不行");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            s.setBuiltInLogin("nope", "a", "b");
            fail("非內建");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}
