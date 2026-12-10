package com.example.server.auth;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AuthServiceConstantTimeTest {

    @Test
    public void constantTimeEqualsRejectsMismatch() {
        assertTrue(AuthService.constantTimeEquals("abc", "abc"));
        assertFalse(AuthService.constantTimeEquals("abc", "abd"));
        assertFalse(AuthService.constantTimeEquals("abc", "abcd"));
        assertFalse(AuthService.constantTimeEquals(null, "a"));
    }
}
