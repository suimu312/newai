package com.zzjiang.newai.auth;

import com.zzjiang.newai.auth.AuthDtos.AuthResponse;
import com.zzjiang.newai.auth.AuthDtos.LoginRequest;
import com.zzjiang.newai.auth.AuthDtos.RegisterRequest;
import com.zzjiang.newai.auth.AuthDtos.UserView;
import com.zzjiang.newai.common.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/**
 * 注册 / 登录 / 当前用户查询。密码使用 PBKDF2 哈希存储，登录成功签发 JWT。
 */
@Service
public class AuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("[A-Za-z0-9_]{3,30}");

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordHasher passwordHasher, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.jwtService = jwtService;
    }

    public AuthResponse register(RegisterRequest request) {
        if (request == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请求体不能为空");
        }
        String username = request.username() == null ? "" : request.username().trim();
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "用户名需为 3-30 位字母、数字或下划线");
        }
        String password = request.password() == null ? "" : request.password();
        if (password.length() < 6 || password.length() > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "密码长度需为 6-72 位");
        }
        String displayName = request.displayName() == null || request.displayName().isBlank()
                ? username
                : request.displayName().trim();
        if (displayName.length() > 80) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "昵称最多 80 个字符");
        }
        if (userRepository.findByUsername(username).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "用户名已被注册");
        }
        AppUser user;
        try {
            user = userRepository.insert(username, passwordHasher.hash(password), displayName);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "用户名已被注册");
        }
        return new AuthResponse(jwtService.issue(user), UserView.from(user));
    }

    public AuthResponse login(LoginRequest request) {
        if (request == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请求体不能为空");
        }
        String username = request.username() == null ? "" : request.username().trim();
        String password = request.password() == null ? "" : request.password();
        AppUser user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "用户名或密码错误"));
        if (!passwordHasher.matches(password, user.passwordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        }
        return new AuthResponse(jwtService.issue(user), UserView.from(user));
    }

    public UserView me(long userId) {
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "用户不存在或已注销"));
        return UserView.from(user);
    }
}
