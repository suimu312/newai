package com.zzjiang.newai.auth;

import com.zzjiang.newai.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;

/**
 * 请求级登录态上下文：AuthFilter 校验 JWT 后写入，Controller 只从这里读取身份。
 */
public final class AuthContext {

    public static final String PRINCIPAL_ATTRIBUTE = "newai.auth.principal";

    private AuthContext() {
    }

    public static JwtService.JwtPrincipal requirePrincipal(HttpServletRequest request) {
        Object value = request.getAttribute(PRINCIPAL_ATTRIBUTE);
        if (value instanceof JwtService.JwtPrincipal principal) {
            return principal;
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "未登录或登录已过期");
    }

    /**
     * 任务、知识库等个人数据只允许正式登录用户访问，游客令牌会被拒绝。
     */
    public static long requireUserId(HttpServletRequest request) {
        JwtService.JwtPrincipal principal = requirePrincipal(request);
        if (principal.isGuest()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "请先登录账号后再使用该功能");
        }
        return principal.userId();
    }
}
