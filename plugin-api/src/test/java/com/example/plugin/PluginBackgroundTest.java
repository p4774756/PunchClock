package com.example.plugin;

import org.junit.After;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PluginBackgroundTest {

    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final PluginBackground bg = new PluginBackground("t", 2, logs::add);

    @After
    public void tearDown() {
        bg.shutdown();
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    public void workRunsOffEdtAndResultComesBackOnEdt() throws Exception {
        AtomicBoolean workOnEdt = new AtomicBoolean(true);
        AtomicBoolean doneOnEdt = new AtomicBoolean();
        AtomicReference<String> result = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        BackgroundTask task = bg.scope("demo").submit(() -> {
            workOnEdt.set(SwingUtilities.isEventDispatchThread());
            return "ok";
        }, r -> {
            doneOnEdt.set(SwingUtilities.isEventDispatchThread());
            result.set(r);
            latch.countDown();
        }, null);
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertFalse(workOnEdt.get());
        assertTrue(doneOnEdt.get());
        assertEquals("ok", result.get());
        flushEdt();
        assertTrue(task.isDone());
        assertFalse(task.isCancelled());
    }

    @Test
    public void errorGoesToOnErrorOnEdt() throws Exception {
        AtomicReference<Throwable> got = new AtomicReference<>();
        AtomicBoolean onEdt = new AtomicBoolean();
        CountDownLatch latch = new CountDownLatch(1);
        bg.scope("demo").submit(() -> {
            throw new IOException("連不上");
        }, r -> { }, t -> {
            onEdt.set(SwingUtilities.isEventDispatchThread());
            got.set(t);
            latch.countDown();
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertTrue(onEdt.get());
        assertEquals("連不上", got.get().getMessage());
        assertTrue(logs.isEmpty());
    }

    @Test
    public void unhandledErrorIsLogged() throws Exception {
        BackgroundTask t = bg.scope("demo").submit(() -> {
            throw new IllegalStateException("壞了");
        }, null, null);
        waitDone(t);
        assertEquals(1, logs.size());
        assertTrue(logs.get(0), logs.get(0).contains("demo") && logs.get(0).contains("壞了"));
    }

    @Test
    public void callbackFailureIsLoggedNotThrown() throws Exception {
        BackgroundTask t = bg.scope("demo").submit(() -> 1, r -> {
            throw new IllegalArgumentException("回呼錯");
        }, null);
        waitDone(t);
        assertEquals(1, logs.size());
        assertTrue(logs.get(0).contains("回呼錯"));
    }

    @Test
    public void cancelInterruptsAndSkipsCallbacks() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        AtomicBoolean called = new AtomicBoolean();
        BackgroundTask task = bg.scope("demo").submit(() -> {
            started.countDown();
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException e) {
                interrupted.set(true);
                throw e;
            }
            return 1;
        }, r -> called.set(true), t -> called.set(true));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        task.cancel();
        assertTrue(task.isCancelled());
        assertTrue(task.isDone());
        Thread.sleep(200);
        flushEdt();
        assertTrue(interrupted.get());
        assertFalse(called.get());
        assertTrue(logs.isEmpty());
    }

    @Test
    public void scopeCancelAllOnlyCancelsThatPlugin() throws Exception {
        PluginBackground.Scope a = bg.scope("a");
        PluginBackground.Scope b = bg.scope("b");
        CountDownLatch gate = new CountDownLatch(1);
        BackgroundTask ta = a.submit(() -> {
            gate.await();
            return 1;
        }, null, null);
        AtomicBoolean bDone = new AtomicBoolean();
        CountDownLatch bLatch = new CountDownLatch(1);
        b.submit(() -> {
            gate.await();
            return 2;
        }, r -> {
            bDone.set(true);
            bLatch.countDown();
        }, null);
        a.cancelAll();
        assertTrue(ta.isCancelled());
        assertEquals(0, a.pendingCount());
        gate.countDown();
        assertTrue(bLatch.await(5, TimeUnit.SECONDS));
        assertTrue(bDone.get());
    }

    @Test
    public void shutdownStopsEverythingAndRejectsNewWorkQuietly() throws Exception {
        bg.shutdown();
        AtomicBoolean ran = new AtomicBoolean();
        BackgroundTask t = bg.scope("x").submit(() -> {
            ran.set(true);
            return 1;
        }, null, null);
        assertTrue(t.isCancelled());
        Thread.sleep(100);
        assertFalse(ran.get());
        assertTrue(bg.awaitTermination(2000));
    }

    private static void waitDone(BackgroundTask t) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (!t.isDone() && System.currentTimeMillis() < end) {
            Thread.sleep(10);
            flushEdt();
        }
        assertTrue(t.isDone());
    }
}
