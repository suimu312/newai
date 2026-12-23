package com.zzjiang.newai.auth;

/**
 * 鉴权接口的请求/响应模型（字段校验在 AuthService 中完成，避免额外校验依赖）。
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(String username, String password, String displayName) {
    }

    public record LoginRequest(String username, String password) {
    }

    public record UserView(long id, String username, String displayName) {
        public static UserView from(AppUser user) {
            return new UserView(user.id(), user.username(), user.displayName());
        }
    }

    public record AuthResponse(String token, UserView user) {
    }
}
