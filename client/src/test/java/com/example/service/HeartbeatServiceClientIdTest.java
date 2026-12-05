package com.example.service;

import org.junit.After;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HeartbeatServiceClientIdTest {

    private HeartbeatService service;

    @After
    public void tearDown() {
        if (service != null) {
            service.stopHeartbeat();
        }
    }

    @Test
    public void startHeartbeat_withoutClientId_doesNotActivate() {
        service = new HeartbeatService();
        service.startHeartbeat("http://127.0.0.1:9", msg -> { }, ok -> { });
        assertFalse(service.active());
        assertFalse(service.hasClientId());
    }

    @Test
    public void sendPostHeartbeat_withoutClientId_isSilentNoOp() {
        service = new HeartbeatService();
        AtomicInteger callbacks = new AtomicInteger();
        service.sendPostHeartbeat(msg -> { }, ok -> callbacks.incrementAndGet());
        assertEquals(1, callbacks.get());
        assertFalse(service.active());
    }

    @Test
    public void setClientId_clearsPreviousValue() {
        HeartbeatService service = new HeartbeatService();
        service.setClientId("alpha");
        assertTrue(service.hasClientId());
        service.setClientId("");
        assertFalse(service.hasClientId());
        assertEquals("", service.getClientId());
    }
}