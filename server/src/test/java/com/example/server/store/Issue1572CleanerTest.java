package com.example.server.store;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1572 水質放慢、清潔生物（清道夫、斑馬螺、大和米蝦、鼠魚）另計數量並讓水質慢慢回升。 */
public class Issue1572CleanerTest {

    private static final long HOUR = 3_600_000L;
    private static final long T0 = 1_800_000_000_000L;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final AtomicLong clock = new AtomicLong(T0);

    private AquariumTankStore store(Path dir) {
        return new AquariumTankStore(dir, clock::get, new Random(1572));
    }

    private void release(AquariumTankStore s, String species, int i) {
        clock.addAndGet(AquariumTankStore.RELEASE_WINDOW_MS);
        AquariumTankStore.ReleaseResult r = s.release(species, "ip" + i, null);
        assertEquals(species + " #" + i + " " + r.message, AquariumTankStore.ReleaseOutcome.OK, r.outcome);
    }

    @Test
    public void decayIsHalfOfTheOldRate() {
        assertEquals(1.0, AquariumTankStore.CLARITY_DECAY_PER_HOUR, 1e-9);
        AquariumTankStore s = store(null);
        s.setClarityForTest(70);
        clock.addAndGet(10 * HOUR);
        assertEquals("10 小時只掉 10（舊版會掉 20）", 60.0, s.clarity(clock.get()), 0.05);
    }

    @Test
    public void cleanerGainGrowsWithCountButDiminishesAndIsCapped() {
        double prev = 0;
        double prevStep = Double.MAX_VALUE;
        for (int n = 1; n <= AquariumTankStore.CLEANER_CAP; n++) {
            double g = AquariumTankStore.cleanerGainPerHour(n);
            double step = g - prev;
            assertTrue("越多越快 n=" + n, g > prev);
            assertTrue("遞減 n=" + n, step < prevStep);
            prev = g;
            prevStep = step;
        }
        assertEquals(0, AquariumTankStore.cleanerGainPerHour(0), 1e-9);
        assertTrue(prev < AquariumTankStore.CLEANER_GAIN_MAX_PER_HOUR);
        assertEquals("超過上限不再增加", prev, AquariumTankStore.cleanerGainPerHour(50), 1e-9);
        // 一隻還擋不住變混，兩隻以上會慢慢回升
        assertTrue(AquariumTankStore.cleanerGainPerHour(1) < AquariumTankStore.CLARITY_DECAY_PER_HOUR);
        assertTrue(AquariumTankStore.cleanerGainPerHour(2) > AquariumTankStore.CLARITY_DECAY_PER_HOUR);
    }

    @Test
    public void cleanersRaiseClarityOnlyUpToCeilingSoAlgaeStillMatters() {
        assertEquals(45.0 + 10 * (AquariumTankStore.cleanerGainPerHour(4) - 1.0),
                AquariumTankStore.projectClarity(45, 10, 4), 1e-6);
        assertEquals("最多到天花板", AquariumTankStore.CLEANER_CEILING,
                AquariumTankStore.projectClarity(45, 500, 6), 1e-6);
        assertTrue(AquariumTankStore.CLEANER_CEILING < 100);
        // 餵藻拉到 100 後，仍會照原速掉回天花板，再停在天花板
        assertEquals(95.0, AquariumTankStore.projectClarity(100, 5, 6), 1e-6);
        assertEquals(AquariumTankStore.CLEANER_CEILING, AquariumTankStore.projectClarity(100, 40, 6), 1e-6);
        // 沒有清潔生物就照常往下掉到地板
        assertEquals(AquariumTankStore.CLARITY_FLOOR, AquariumTankStore.projectClarity(45, 500, 0), 1e-6);
    }

    @Test
    public void cleanersDoNotTakeFishSlotsAndHaveTheirOwnCap() {
        AquariumTankStore s = store(null);
        int fish = s.residentCount();
        String[] kinds = {"pleco", "nerite", "amano", "cory", "pleco", "cory"};
        for (int i = 0; i < kinds.length; i++) {
            release(s, kinds[i], i);
        }
        assertEquals("不佔一般魚名額", fish, s.residentCount());
        assertEquals(6, s.cleanerCount());
        clock.addAndGet(AquariumTankStore.RELEASE_WINDOW_MS);
        AquariumTankStore.ReleaseResult full = s.release("amano", "ip-x", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.TANK_FULL, full.outcome);
        assertTrue(full.message, full.message.contains("清潔"));
        // 一般魚照樣能放
        release(s, "tetra", 99);
        assertEquals(fish + 1, s.residentCount());

        Map<String, Object> view = s.view(clock.get());
        @SuppressWarnings("unchecked")
        Map<String, Object> cleaners = (Map<String, Object>) view.get("cleaners");
        assertEquals(6, cleaners.get("count"));
        assertEquals(AquariumTankStore.CLEANER_CAP, cleaners.get("cap"));
        assertEquals("count 只算一般魚，舊版用戶端照舊", fish + 1, view.get("count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> species = (List<Map<String, Object>>) view.get("species");
        long flagged = species.stream().filter(m -> Boolean.TRUE.equals(m.get("cleaner"))).count();
        assertEquals(4, flagged);
    }

    @Test
    public void tankWithCleanersRecoversOverTime() {
        AquariumTankStore s = store(null);
        s.setClarityForTest(45);
        for (int i = 0; i < 4; i++) {
            release(s, i % 2 == 0 ? "nerite" : "pleco", i);
        }
        double start = s.clarity(clock.get());
        clock.addAndGet(6 * HOUR);
        s.tick();
        assertTrue("有 4 隻清潔生物，水質會回升", s.clarity(clock.get()) > start + 3);
    }

    @Test
    public void cleanerCountsSurviveRestartAndExtraCleanersAreTrimmed() throws Exception {
        Path dir = tmp.newFolder("tank").toPath();
        StringBuilder sb = new StringBuilder("{\"version\":1,\"creatures\":[");
        for (int i = 0; i < 9; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"id\":\"c").append(i + 1).append("\",\"species\":\"cory\",\"generation\":1,\"bornAt\":")
                    .append(T0).append(",\"lifespanHours\":120}");
        }
        sb.append("],\"nextId\":20,\"clarity\":50,\"clarityAt\":").append(T0).append('}');
        Files.write(dir.resolve(AquariumTankStore.FILE_NAME), sb.toString().getBytes(StandardCharsets.UTF_8));
        AquariumTankStore s = store(dir);
        assertEquals(AquariumTankStore.CLEANER_CAP, s.cleanerCount());
        assertEquals(0, s.residentCount());
    }
}
