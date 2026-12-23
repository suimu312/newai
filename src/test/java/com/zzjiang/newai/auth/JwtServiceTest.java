package com.zzjiang.newai.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void issuesAndVerifiesToken() {
        JwtService jwtService = new JwtService(new ObjectMapper(), SECRET, 24);
        AppUser user = new AppUser(7L, "alice", "hash", "Alice");

        String token = jwtService.issue(user);
        JwtService.JwtPrincipal principal = jwtService.verify(token);

        assertEquals(7L, principal.userId());
        assertEquals("alice", principal.username());
        assertEquals("Alice", principal.displayName());
        assertEquals(3, token.split("\\.").length);
    }

    @Test
    void rejectsTamperedToken() {
        JwtService jwtService = new JwtService(new ObjectMapper(), SECRET, 24);
        String token = jwtService.issue(new AppUser(1L, "bob", "hash", "Bob"));
        String tampered = token.substring(0, token.length() - 2) + "xx";

        ApiException error = assertThrows(ApiException.class, () -> jwtService.verify(tampered));
        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatus());
    }

    @Test
    void rejectsExpiredToken() {
        JwtService jwtService = new JwtService(new ObjectMapper(), SECRET, -1);
        String token = jwtService.issue(new AppUser(1L, "bob", "hash", "Bob"));

        ApiException error = assertThrows(ApiException.class, () -> jwtService.verify(token));
        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatus());
    }

    @Test
    void rejectsShortSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtService(new ObjectMapper(), "too-short", 24));
    }

    @Test
    void issuesAndVerifiesGuestToken() {
        JwtService jwtService = new JwtService(new ObjectMapper(), SECRET, 24);
        String token = jwtService.issueGuest("guest-123");

        JwtService.JwtPrincipal principal = jwtService.verify(token);
        assertTrue(principal.isGuest());
        assertEquals("guest-123", principal.guestId());
        assertEquals("GUEST", principal.ownerType());
        assertEquals("guest-123", principal.ownerKey());
        assertEquals(0L, principal.userId());
    }
}
