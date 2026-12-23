package com.zzjiang.newai.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.auth.AuthDtos.AuthResponse;
import com.zzjiang.newai.auth.AuthDtos.LoginRequest;
import com.zzjiang.newai.auth.AuthDtos.RegisterRequest;
import com.zzjiang.newai.common.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AuthServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    private UserRepository userRepository;
    private PasswordHasher passwordHasher;
    private JwtService jwtService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordHasher = new PasswordHasher();
        jwtService = new JwtService(new ObjectMapper(), SECRET, 24);
        authService = new AuthService(userRepository, passwordHasher, jwtService);
    }

    @Test
    void registerHashesPasswordAndIssuesToken() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.empty());
        when(userRepository.insert(anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> new AppUser(5L, invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));

        AuthResponse response = authService.register(new RegisterRequest("alice", "secret123", "Alice"));

        assertEquals("alice", response.user().username());
        assertEquals("Alice", response.user().displayName());
        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(userRepository).insert(eq("alice"), hashCaptor.capture(), eq("Alice"));
        assertNotEquals("secret123", hashCaptor.getValue());
        assertTrue(passwordHasher.matches("secret123", hashCaptor.getValue()));
        assertEquals(5L, jwtService.verify(response.token()).userId());
    }

    @Test
    void registerRejectsDuplicateUsername() {
        when(userRepository.findByUsername("alice"))
                .thenReturn(Optional.of(new AppUser(1L, "alice", "hash", "Alice")));

        ApiException error = assertThrows(ApiException.class,
                () -> authService.register(new RegisterRequest("alice", "secret123", null)));
        assertEquals(HttpStatus.CONFLICT, error.getStatus());
    }

    @Test
    void registerValidatesUsernameAndPassword() {
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ApiException.class,
                        () -> authService.register(new RegisterRequest("ab", "secret123", null))).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ApiException.class,
                        () -> authService.register(new RegisterRequest("alice", "123", null))).getStatus());
    }

    @Test
    void loginVerifiesPassword() {
        String hash = passwordHasher.hash("secret123");
        when(userRepository.findByUsername("alice"))
                .thenReturn(Optional.of(new AppUser(9L, "alice", hash, "Alice")));

        AuthResponse response = authService.login(new LoginRequest("alice", "secret123"));
        assertEquals(9L, jwtService.verify(response.token()).userId());

        ApiException wrong = assertThrows(ApiException.class,
                () -> authService.login(new LoginRequest("alice", "wrong")));
        assertEquals(HttpStatus.UNAUTHORIZED, wrong.getStatus());
    }
}
