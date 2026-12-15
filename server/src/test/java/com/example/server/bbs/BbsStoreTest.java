package com.example.server.bbs;

import com.example.server.bbs.BbsStore.BbsException;
import com.example.server.bbs.BbsStore.Post;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class BbsStoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final BbsTestSupport.Clock clock = new BbsTestSupport.Clock();

    private BbsStore store(Path dir) {
        return new BbsStore(dir, clock::get);
    }

    @Test
    public void seedsFourDefaultBoards() throws Exception {
        Path dir = tmp.newFolder("bbs").toPath();
        BbsStore s = store(dir);
        assertEquals(4, s.boards().size());
        assertEquals("Talk", s.boards().get(0).name);
        assertEquals("閒聊", s.boards().get(0).title);
        assertEquals("Dev", s.boards().get(1).name);
        assertEquals("Body", s.boards().get(2).name);
        assertEquals("運動推拿", s.boards().get(2).title);
        assertEquals("Test", s.boards().get(3).name);
        assertTrue(Files.isRegularFile(dir.resolve("boards.json")));
    }

    @Test
    public void postPushPinDeleteAndReload() throws Exception {
        Path dir = tmp.newFolder("bbs").toPath();
        BbsStore s = store(dir);
        Post p = s.addPost("talk", "小明", "第一篇", "你好\r\n世界\n\n", "ip1");
        assertEquals(1, p.id);
        assertEquals("Talk", p.board);
        assertEquals("你好\n世界", p.body);
        clock.advance(BbsStore.POST_GAP_MS);
        Post p2 = s.addPost("Talk", "小華", "Re: 第一篇", "推一個", "ip2");
        assertEquals(2, p2.id);
        s.addPush("Talk", 1, BbsStore.PUSH_UP, "小華", "讚", "ip2");
        clock.advance(BbsStore.PUSH_GAP_MS);
        s.addPush("Talk", 1, BbsStore.PUSH_UP, "小華", "再推", "ip2");
        clock.advance(BbsStore.PUSH_GAP_MS);
        s.addPush("Talk", 1, BbsStore.PUSH_DOWN, "小黑", "噓", "ip3");
        s.addPush("Talk", 1, BbsStore.PUSH_NOTE, "小白", "補充", "ip4");
        assertEquals(1, s.post("Talk", 1).score());
        assertEquals(4, s.post("Talk", 1).pushes.size());
        assertTrue(s.togglePin("Talk", 1));
        assertEquals("置底排最後", 1, s.posts("Talk").get(1).id);

        BbsStore again = store(dir);
        List<Post> posts = again.posts("Talk");
        assertEquals(2, posts.size());
        assertEquals(1, posts.get(1).id);
        assertTrue(posts.get(1).pinned);
        assertFalse(posts.get(0).pinned);
        Post first = again.post("Talk", 1);
        assertEquals(4, first.pushes.size());
        assertEquals("噓", first.pushes.get(2).text);
        assertEquals(BbsStore.PUSH_DOWN, first.pushes.get(2).type);

        again.deletePost("Talk", 1);
        assertNull(store(dir).post("Talk", 1));
        clock.advance(BbsStore.POST_GAP_MS);
        Post p3 = again.addPost("Talk", "小明", "第三篇", "編號不重複", "ip1");
        assertEquals(3, p3.id);
        try (java.util.stream.Stream<Path> files = Files.list(dir)) {
            assertFalse("不留暫存檔", files.anyMatch(f -> f.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    public void rateLimitsPostsAndPushesPerSource() throws Exception {
        BbsStore s = store(tmp.newFolder("bbs").toPath());
        s.addPost("Test", "a", "t1", "b", "ip1");
        try {
            s.addPost("Test", "a", "t2", "b", "ip1");
            fail("冷卻中不能再發");
        } catch (BbsException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("發文太頻繁"));
        }
        s.addPost("Test", "b", "t2", "b", "ip2");
        clock.advance(BbsStore.POST_GAP_MS);
        s.addPost("Test", "a", "t3", "b", "ip1");

        s.addPush("Test", 1, BbsStore.PUSH_UP, "a", "x", "ip1");
        try {
            s.addPush("Test", 1, BbsStore.PUSH_UP, "a", "y", "ip1");
            fail("推文冷卻");
        } catch (BbsException e) {
            assertTrue(e.getMessage().contains("推文太頻繁"));
        }
        clock.advance(BbsStore.PUSH_GAP_MS);
        s.addPush("Test", 1, BbsStore.PUSH_UP, "a", "y", "ip1");
    }

    @Test
    public void dailyPostCapResetsAfterADay() throws Exception {
        BbsStore s = store(tmp.newFolder("bbs").toPath());
        for (int i = 0; i < BbsStore.POST_DAILY_MAX; i++) {
            s.addPost("Test", "a", "t" + i, "b", "ip1");
            clock.advance(BbsStore.POST_GAP_MS);
        }
        try {
            s.addPost("Test", "a", "over", "b", "ip1");
            fail("每日上限");
        } catch (BbsException e) {
            assertTrue(e.getMessage().contains("上限"));
        }
        clock.advance(BbsStore.DAY_MS);
        assertNotNull(s.addPost("Test", "a", "next day", "b", "ip1"));
    }

    @Test
    public void validatesLengthsAndCleansAnsi() throws Exception {
        BbsStore s = store(tmp.newFolder("bbs").toPath());
        expect(() -> s.addPost("Test", "a", "", "b", "x"), "標題");
        expect(() -> s.addPost("Test", "a", "t", "   ", "x"), "內文");
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            longTitle.append('長');
        }
        expect(() -> s.addPost("Test", "a", longTitle.toString(), "b", "x"), "標題太長");
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < BbsStore.BODY_MAX_CHARS + 1; i++) {
            body.append('x');
        }
        expect(() -> s.addPost("Test", "a", "t", body.toString(), "x"), "內文太長");
        expect(() -> s.addPost("Nope", "a", "t", "b", "x"), "看板不存在");
        Post p = s.addPost("Test", "a", "\u001b[1;31m紅字標題", "內文\u001b[2J", "y");
        assertEquals("[1;31m紅字標題", p.title);
        assertFalse(p.body.contains("\u001b"));
        StringBuilder longPush = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            longPush.append('推');
        }
        expect(() -> s.addPush("Test", p.id, BbsStore.PUSH_UP, "a", longPush.toString(), "z"), "推文太長");
        expect(() -> s.addPush("Test", p.id, "讚", "a", "x", "z"), "類型");
        expect(() -> s.addPush("Test", 999, BbsStore.PUSH_UP, "a", "x", "z"), "刪除");
    }

    @Test
    public void adminBoardManagement() throws Exception {
        Path dir = tmp.newFolder("bbs").toPath();
        BbsStore s = store(dir);
        s.addBoard("Music", "音樂", "聽歌分享");
        expect(() -> s.addBoard("music", "重複", ""), "同名");
        expect(() -> s.addBoard("1bad", "壞", ""), "板名");
        expect(() -> s.addBoard("Food", "", ""), "中文名稱");
        s.editBoard("Music", "音樂欣賞", "好歌推薦");
        BbsStore again = store(dir);
        assertEquals(5, again.boards().size());
        assertEquals("音樂欣賞", again.board("music").title);
        assertEquals("好歌推薦", again.board("Music").description);
    }

    private static List<String> names(BbsStore s) {
        List<String> out = new java.util.ArrayList<>();
        for (BbsStore.Board b : s.boards()) {
            out.add(b.name);
        }
        return out;
    }

    @Test
    public void deleteBoardRemovesBoardAndPostFileAndPersists() throws Exception {
        Path dir = tmp.newFolder("bbs").toPath();
        BbsStore s = store(dir);
        s.addPost("Dev", "a", "標題", "內容", "x1");
        Path file = dir.resolve("board-dev.json");
        assertTrue(Files.isRegularFile(file));
        int total = s.totalPosts();
        s.deleteBoard("dev");
        assertEquals(java.util.Arrays.asList("Talk", "Body", "Test"), names(s));
        assertNull(s.board("Dev"));
        assertFalse("文章檔一併刪除", Files.exists(file));
        assertEquals(total - 1, s.totalPosts());
        assertTrue(s.posts("Dev").isEmpty());
        expect(() -> s.addPost("Dev", "a", "t", "b", "x2"), "看板不存在");
        expect(() -> s.deleteBoard("Dev"), "看板不存在");
        BbsStore again = store(dir);
        assertEquals(java.util.Arrays.asList("Talk", "Body", "Test"), names(again));
        // 刪掉再用同名重建，不會帶回舊文章
        again.addBoard("Dev", "新工程師", "重建");
        assertEquals(0, again.postCount("Dev"));
        assertEquals(0, store(dir).postCount("Dev"));
    }

    @Test
    public void deleteBoardKeepsLastBoard() throws Exception {
        Path dir = tmp.newFolder("bbs").toPath();
        BbsStore s = store(dir);
        s.deleteBoard("Talk");
        s.deleteBoard("Dev");
        s.deleteBoard("Body");
        expect(() -> s.deleteBoard("Test"), "至少要保留一個看板");
        assertEquals(java.util.Arrays.asList("Test"), names(s));
        assertEquals(java.util.Arrays.asList("Test"), names(store(dir)));
    }

    @Test
    public void moveBoardSwapsPersistsAndStopsAtEdges() throws Exception {
        Path dir = tmp.newFolder("bbs").toPath();
        BbsStore s = store(dir);
        assertEquals(0, s.moveBoard("Talk", -1));
        assertEquals(java.util.Arrays.asList("Talk", "Dev", "Body", "Test"), names(s));
        assertEquals(0, s.moveBoard("dev", -1));
        assertEquals(java.util.Arrays.asList("Dev", "Talk", "Body", "Test"), names(s));
        assertEquals(java.util.Arrays.asList("Dev", "Talk", "Body", "Test"), names(store(dir)));
        assertEquals(2, s.moveBoard("Talk", 1));
        assertEquals(java.util.Arrays.asList("Dev", "Body", "Talk", "Test"), names(s));
        assertEquals(3, s.moveBoard("Talk", 1));
        assertEquals("已在最下面不再移動", 3, s.moveBoard("Talk", 1));
        assertEquals(java.util.Arrays.asList("Dev", "Body", "Test", "Talk"), names(store(dir)));
        expect(() -> s.moveBoard("Nope", 1), "看板不存在");
        // 移動不影響文章
        s.addPost("Talk", "a", "標題", "內容", "x1");
        s.moveBoard("Talk", -2);
        assertEquals(1, store(dir).postCount("Talk"));
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void expect(Action a, String fragment) throws Exception {
        try {
            a.run();
            fail("應該失敗：" + fragment);
        } catch (BbsException e) {
            assertTrue(e.getMessage() + " 應包含 " + fragment, e.getMessage().contains(fragment));
        }
    }

    @Test
    public void oldDataWithoutAccountsFileStartsWithEmptyAccounts() throws Exception {
        Path dir = tmp.newFolder("bbs").toPath();
        BbsStore old = store(dir);
        old.addPost("Talk", "小明", "舊文章", "舊內容", "ip");
        Files.deleteIfExists(dir.resolve("accounts.json"));
        BbsStore s = store(dir);
        assertEquals(0, s.accountCount());
        assertEquals(1, s.posts("Talk").size());
        assertNull(s.account("小明"));
        s.registerAccount("Zed", "", BbsTestSupport.PW, "ip");
        assertTrue(Files.isRegularFile(dir.resolve("accounts.json")));
        assertEquals(1, store(dir).accountCount());
    }

    @Test
    public void corruptAccountsFileIsIgnored() throws Exception {
        Path dir = tmp.newFolder("bbs").toPath();
        store(dir);
        Files.write(dir.resolve("accounts.json"), "{not json".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(0, store(dir).accountCount());
    }

    @Test
    public void accountRegistrationValidatesAndIsCaseInsensitive() throws Exception {
        BbsStore s = store(tmp.newFolder("bbs").toPath());
        BbsStore.Account a = s.registerAccount("MiXed_Case1", "  ", BbsTestSupport.PW, "ip");
        assertEquals("MiXed_Case1", a.id);
        assertEquals("mixed_case1", a.canonicalId);
        assertEquals("nickname 空白時同代號", "MiXed_Case1", a.nickname);
        assertEquals("新帳號還沒上過站", 0, a.loginCount);
        assertTrue("新帳號待審核", a.isPending());
        assertEquals("MiXed_Case1", s.account("MIXED_CASE1").id);
        try {
            s.registerAccount("mixed_case1", "", BbsTestSupport.PW, "ip");
            fail();
        } catch (BbsException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("已被使用"));
        }
        for (String bad : new String[] {"new", "Guest", "ADMIN", "sysop", "站長", "x", "9ab", "a b", "abcdefghijklm"}) {
            try {
                s.registerAccount(bad, "", BbsTestSupport.PW, "ip");
                fail(bad);
            } catch (BbsException e) {
                // 預期
            }
        }
        assertEquals(1, s.accountCount());
        assertNull(s.recordLogin("nobody"));
        assertEquals(1, s.recordLogin("mixed_CASE1").loginCount);
    }

    @Test
    public void registrationIsRateLimitedPerSource() throws Exception {
        BbsStore s = store(tmp.newFolder("bbs").toPath());
        for (int i = 0; i < BbsStore.REGISTER_DAILY_MAX; i++) {
            s.registerAccount("user" + i, "", BbsTestSupport.PW, "same-ip");
        }
        try {
            s.registerAccount("onemore", "", BbsTestSupport.PW, "same-ip");
            fail();
        } catch (BbsException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("註冊"));
        }
        s.registerAccount("onemore", "", BbsTestSupport.PW, "other-ip");
        clock.advance(BbsStore.DAY_MS + 1);
        s.registerAccount("nextday", "", BbsTestSupport.PW, "same-ip");
    }
}
