package com.example.server.store;

import org.junit.Test;

import java.net.URI;
import java.net.http.HttpRequest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

public class GithubTokenHeadersTest {

    @Test
    public void prefersPunchclockTokenThenGithubToken() {
        assertEquals("abc", GithubTokenHeaders.firstNonBlank("abc", "xyz"));
        assertEquals("xyz", GithubTokenHeaders.firstNonBlank("  ", "xyz"));
        assertEquals("xyz", GithubTokenHeaders.firstNonBlank(null, "xyz"));
        assertNull(GithubTokenHeaders.firstNonBlank(" ", null));
        assertNull(GithubTokenHeaders.firstNonBlank(null, null));
    }

    @Test
    public void applyAddsBearerWhenBareTokenPresent() {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("https://api.github.com/"));
        GithubTokenHeaders.apply(builder, "secret-token", "ignored");
        HttpRequest req = builder.GET().build();
        assertEquals("Bearer secret-token", req.headers().firstValue("Authorization").orElse(""));
    }

    @Test
    public void applyFallsBackToGithubTokenAndSkipsWhenMissing() {
        HttpRequest.Builder withGithub = HttpRequest.newBuilder(URI.create("https://api.github.com/"));
        GithubTokenHeaders.apply(withGithub, null, "token already-prefixed");
        assertEquals("token already-prefixed",
                withGithub.GET().build().headers().firstValue("Authorization").orElse(""));

        HttpRequest.Builder none = HttpRequest.newBuilder(URI.create("https://api.github.com/"));
        GithubTokenHeaders.apply(none, null, "  ");
        assertFalse(none.GET().build().headers().firstValue("Authorization").isPresent());
    }
}
