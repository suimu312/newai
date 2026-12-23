package com.zzjiang.newai.auth;

import com.zzjiang.newai.auth.AuthDtos.AuthResponse;
import com.zzjiang.newai.auth.AuthDtos.LoginRequest;
import com.zzjiang.newai.auth.AuthDtos.RegisterRequest;
import com.zzjiang.newai.auth.AuthDtos.UserView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final JwtService jwtService;

    public AuthController(AuthService authService, JwtService jwtService) {
        this.authService = authService;
        this.jwtService = jwtService;
    }

    @PostMapping("/register")
    public AuthResponse register(@RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /**
     * 游客会话：服务端生成独立 guestId 并签发短期游客 JWT，游客只能访问会话和 AI 对话，不能访问任务/知识库。
     */
    @PostMapping("/guest")
    public GuestResponse guest() {
        String guestId = UUID.randomUUID().toString();
        return new GuestResponse(jwtService.issueGuest(guestId), guestId);
    }

    @GetMapping("/me")
    public UserView me(HttpServletRequest request) {
        return authService.me(AuthContext.requireUserId(request));
    }

    public record GuestResponse(String token, String guestId) {
    }
}
