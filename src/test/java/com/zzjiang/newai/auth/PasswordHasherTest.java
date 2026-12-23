package com.zzjiang.newai.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher();

    @Test
    void hashesWithRandomSaltAndMatches() {
        String first = hasher.hash("secret123");
        String second = hasher.hash("secret123");

        assertNotEquals("secret123", first);
        assertNotEquals(first, second, "相同密码应生成不同盐值");
        assertTrue(hasher.matches("secret123", first));
        assertTrue(hasher.matches("secret123", second));
        assertFalse(hasher.matches("wrong-password", first));
        assertFalse(hasher.matches("secret123", "invalid-format"));
    }
}
