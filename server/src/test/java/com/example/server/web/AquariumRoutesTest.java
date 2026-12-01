package com.example.server.web;

import com.example.server.store.AquariumStore;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1214：公開訪客可讀寫水族箱養成 API，並有輕量節流。 */
public class AquariumRoutesTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Javalin app;
    private HttpClient http;
    private String base;
    private AtomicLong clock;

    @Before
    public void setUp() {
        clock = new AtomicLong(2_000_000L);
        AquariumStore store = new AquariumStore(folder.getRoot().toPath(), clock::get, 60_000L, () -> 0.0);
        app = Javalin.create(config -> config.showJavalinBanner = false).start(0);
        new AquariumRoutes(store).register(app);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    private HttpResponse<String> get() throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium"))
                .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String json) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/action"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .timeout(Duration.ofSeconds(5))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    public void getAndFeedArePublicAndDoNotLeakSecrets() throws Exception {
        HttpResponse<String> empty = get();
        assertEquals(200, empty.statusCode());
        String body = empty.body();
        assertTrue(body.contains("\"success\":true"));
        assertTrue(body.contains("\"xp\":0"));
        assertTrue(body.contains("\"catalog\""));
        assertFalse(body.toLowerCase().contains("token"));
        assertFalse(body.toLowerCase().contains("secret"));
        assertFalse(body.toLowerCase().contains("password"));
        assertFalse(body.toLowerCase().contains(folder.getRoot().getAbsolutePath().toLowerCase()));

        HttpResponse<String> fed = post("{\"action\":\"feed\",\"x\":0.4,\"y\":0.3}");
        assertEquals(200, fed.statusCode());
        assertTrue(fed.body().contains("\"feedCount\":1"));
        assertTrue(fed.body().contains("\"xp\":" + AquariumStore.XP_PER_FEED));
        assertTrue(fed.body().contains("\"pearlsOnSand\""));
    }

    @Test
    public void collectPearlAndUnlockDecorWorkThroughHttp() throws Exception {
        String fed = post("{\"action\":\"feed\"}").body();
        int start = fed.indexOf("\"id\":\"");
        assertTrue(fed, start > 0);
        int from = start + 6;
        int to = fed.indexOf('"', from);
        String pearlId = fed.substring(from, to);

        HttpResponse<String> collected = post("{\"action\":\"collect_pearl\",\"id\":\"" + pearlId + "\"}");
        assertEquals(200, collected.statusCode());
        assertTrue(collected.body().contains("\"pearls\":1"));

        for (int i = 0; i < 6; i++) {
            String again = post("{\"action\":\"feed\"}").body();
            int s = again.indexOf("\"id\":\"");
            if (s > 0) {
                int a = s + 6;
                int b = again.indexOf('"', a);
                post("{\"action\":\"collect_pearl\",\"id\":\"" + again.substring(a, b) + "\"}");
            }
        }
        HttpResponse<String> bought = post("{\"action\":\"unlock_decor\",\"id\":\"treasure_chest\"}");
        assertEquals(200, bought.statusCode());
        assertTrue(bought.body().contains("treasure_chest"));
        HttpResponse<String> toggled = post("{\"action\":\"toggle_decor\",\"id\":\"treasure_chest\"}");
        assertEquals(200, toggled.statusCode());
        assertFalse(toggled.body().contains("\"activeDecor\":[\"treasure_chest\"]")
                && toggled.body().contains("\"unlockedDecor\":[\"treasure_chest\"]")
                && toggled.body().indexOf("\"activeDecor\":[]") < 0);
        assertTrue(toggled.body().contains("\"activeDecor\":[]") || !toggled.body().contains("\"activeDecor\":[\"treasure_chest\"]"));
    }

    @Test
    public void unknownActionReturns400() throws Exception {
        HttpResponse<String> bad = post("{\"action\":\"hack\"}");
        assertEquals(400, bad.statusCode());
        assertTrue(bad.body().contains(AquariumStore.UNKNOWN_ACTION));
    }
}
