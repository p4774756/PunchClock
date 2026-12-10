package com.example.plugin.bbs;

import org.junit.Test;

import java.io.ByteArrayOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class TelnetFilterTest {

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            b[i] = (byte) v[i];
        }
        return b;
    }

    @Test
    public void stripsNegotiationAndReplies() {
        TelnetFilter f = new TelnetFilter();
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        byte[] in = bytes('H', 255, 253, 24, 'i', 255, 251, 1, 255, 253, 31, 255, 253, 5, 255, 255, '!');
        byte[] out = f.filter(in, 0, in.length, reply);
        assertArrayEquals(bytes('H', 'i', 255, '!'), out);
        assertArrayEquals(bytes(255, 251, 24, 255, 253, 1, 255, 251, 31, 255, 250, 31, 0, 80, 0, 24, 255, 240,
                255, 252, 5), reply.toByteArray());
        // 同一個選項不重複回
        reply.reset();
        f.filter(bytes(255, 253, 24), 0, 3, reply);
        assertEquals(0, reply.size());
    }

    @Test
    public void terminalTypeSubnegotiationAndSplitChunks() {
        TelnetFilter f = new TelnetFilter();
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        byte[] in = bytes(255, 250, 24, 1, 255, 240, 'o', 'k');
        byte[] a = f.filter(in, 0, 3, reply);
        byte[] b = f.filter(in, 3, in.length - 3, reply);
        assertEquals(0, a.length);
        assertArrayEquals(bytes('o', 'k'), b);
        assertArrayEquals(bytes(255, 250, 24, 0, 'V', 'T', '1', '0', '0', 255, 240), reply.toByteArray());
    }

    @Test
    public void escapesIacWhenSending() {
        assertArrayEquals(bytes('a', 255, 255, 'b'), TelnetFilter.escape(bytes('a', 255, 'b')));
    }
}
