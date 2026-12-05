package com.example.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Test;

/** #1307：本機沒網路時日誌說清楚原因，網路一回來就立刻重連（輪詢與 SSE 都套用）。 */
public class HeartbeatServiceNetworkCauseTest {

    private HeartbeatService service;

    @After
    public void tearDown() {
        if (service != null) {
            service.stopHeartbeat();
        }
    }

    private static boolean waitFor(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(50);
        }
        return condition.getAsBoolean();
    }

    @Test
    public void noNetworkIsLoggedOnceAndReconnectsWhenNetworkReturns() throws Exception {
        boolean[] up = {false};
        service = new HeartbeatService(() -> up[0]);
        service.setClientId("network-test");
        service.setSseEnabled(true);
        List<String> logs = new CopyOnWriteArrayList<>();
        List<Boolean> results = new CopyOnWriteArrayList<>();

        // 連到一個沒人聽的本機埠：連線層失敗，跟「沒網路」時看到的 ConnectException 一樣。
        service.startHeartbeat("http://127.0.0.1:9", logs::add, results::add);

        assertTrue("應寫出本機無網路", waitFor(
                () -> logs.stream().anyMatch(l -> l.contains("本機無網路，等待網路恢復")), 8000));
        assertTrue(service.isLocalNetworkOutage());
        assertFalse("沒網路時不該先寫「雲端連線中斷」",
                logs.stream().anyMatch(l -> l.contains("[失敗] 雲端連線中斷")));
        long localLines = logs.stream().filter(l -> l.contains("本機無網路")).count();

        // 網路回來：不必等 30～300 秒退避，幾秒內就重連（這裡伺服器仍然是死的，所以改寫新原因）。
        up[0] = true;
        assertTrue("網路恢復後應立刻重連並更新原因", waitFor(
                () -> logs.stream().anyMatch(l -> l.contains("網路已恢復，但伺服器仍連不上")), 12000));
        assertFalse(service.isLocalNetworkOutage());
        assertTrue(logs.stream().filter(l -> l.contains("本機無網路，等待網路恢復")).count() == localLines);
    }
}
