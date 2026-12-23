package com.zzjiang.newai.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.common.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

/**
 * 认证过滤器：除登录/注册外，所有 /api/** 请求必须携带有效的 Authorization: Bearer <token>。
 * 静态页面与旧版 /ai/chat 不拦截；校验通过后把用户信息写入 request attribute 供 Controller 读取。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final ObjectMapper objectMapper;

    public AuthFilter(JwtService jwtService, ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!requiresAuth(request, path)) {
            filterChain.doFilter(request, response);
            return;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            writeUnauthorized(response, "未登录或登录已过期");
            return;
        }
        try {
            JwtService.JwtPrincipal principal = jwtService.verify(header.substring("Bearer ".length()).trim());
            request.setAttribute(AuthContext.PRINCIPAL_ATTRIBUTE, principal);
            filterChain.doFilter(request, response);
        } catch (ApiException e) {
            writeUnauthorized(response, e.getMessage());
        }
    }

    private boolean requiresAuth(HttpServletRequest request, String path) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        if ("/api/auth/register".equals(path) || "/api/auth/login".equals(path)
                || "/api/auth/guest".equals(path) || "/api/health".equals(path) || "/api/metrics".equals(path)) {
            return false;
        }
        return "/api".equals(path) || path.startsWith("/api/");
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(Map.of("error", message)));
    }
}
