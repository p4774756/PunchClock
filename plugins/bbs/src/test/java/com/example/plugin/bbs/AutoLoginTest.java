package com.example.plugin.bbs;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AutoLoginTest {

    @Test
    public void detectsCommonPrompts() {
        for (String s : new String[] {"   請輸入代號，或以 guest 參觀，或以 new 註冊：", "請輸入帳號:", "bbs login: ", "Username:", "帳號：",
                "   帳號代號：", "請輸入代號，或以 guest 進入, 或以 new 註冊: "}) {
            assertEquals(s, AutoLogin.Prompt.ACCOUNT, AutoLogin.detect(s));
        }
        for (String s : new String[] {"請輸入密碼：", "請輸入您的密碼: ", "Password:", "   站長密碼：", "請輸入管理密碼", "密碼："}) {
            assertEquals(s, AutoLogin.Prompt.PASSWORD, AutoLogin.detect(s));
        }
        assertEquals(AutoLogin.Prompt.NONE, AutoLogin.detect("歡迎光臨"));
        assertEquals(AutoLogin.Prompt.NONE, AutoLogin.detect(null));
        assertEquals(AutoLogin.Prompt.NONE, AutoLogin.detect(""));
    }

    @Test
    public void sendsAccountThenPasswordOnlyOnce() {
        AutoLogin a = new AutoLogin("admin", "s3cret");
        assertNull("密碼要等帳號送出後", a.next("請輸入密碼："));
        assertEquals("admin\n", a.next("請輸入代號："));
        assertNull("帳號只送一次", a.next("請輸入代號："));
        assertEquals("s3cret\n", a.next("請輸入密碼："));
        assertNull("密碼只送一次，密碼錯誤回到登入畫面也不重送", a.next("請輸入密碼："));
        assertNull(a.next("請輸入代號："));
    }

    @Test
    public void emptyValuesDoNotTrigger() {
        AutoLogin noPass = new AutoLogin("小明", "");
        assertEquals("小明\n", noPass.next("請輸入代號"));
        assertNull("沒設密碼不送", noPass.next("請輸入密碼："));
        AutoLogin none = new AutoLogin("", "x");
        assertNull(none.next("請輸入代號"));
        assertNull(none.next("請輸入密碼"));
        assertNull(AutoLogin.forSite(new Site("a", "a", "wss://a.b", null, false)));
        assertNotNull(AutoLogin.forSite(new Site("a", "a", "wss://a.b", null, false, "u", "")));
    }

    @Test
    public void manualInputStopsAutoLogin() {
        AutoLogin a = new AutoLogin("u", "p");
        a.userInput();
        assertNull(a.next("請輸入代號"));
        assertNull(a.next("請輸入密碼"));
    }

    @Test
    public void toStringHidesPassword() {
        assertFalse(new AutoLogin("u", "topsecret").toString().contains("topsecret"));
        assertTrue(new AutoLogin("u", "").toString().contains("none"));
    }
}
