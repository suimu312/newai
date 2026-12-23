package com.zzjiang.newai.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 轻量 JWT 服务（HS256）：
 * - 登录用户：subject = userId，附带 username / displayName；
 * - 游客：subject = "guest:<guestId>"，只允许访问会话与 AI 接口，不能访问任务/知识库；
 * - 校验签名（常量时间比较）、算法与过期时间。
 */
@Service
public class JwtService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final ObjectMapper objectMapper;
    private final byte[] secret;
    private final long ttlSeconds;

    public JwtService(ObjectMapper objectMapper,
                      @Value("${app.security.jwt-secret}") String secret,
                      @Value("${app.security.jwt-ttl-hours:168}") long ttlHours) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("app.security.jwt-secret 至少需要 32 字节，请设置 JWT_SECRET 环境变量");
        }
        this.objectMapper = objectMapper;
        this.secret = bytes;
        this.ttlSeconds = ttlHours * 3600L;
    }

    public String issue(AppUser user) {
        Map<String, Object> payload = basePayload(String.valueOf(user.id()));
        payload.put("username", user.username());
        payload.put("displayName", user.displayName());
        return sign(payload);
    }

    /**
     * 游客令牌：guestId 由服务端生成的 UUID，前端无法伪造或指定他人 guestId。
     */
    public String issueGuest(String guestId) {
        Map<String, Object> payload = basePayload("guest:" + guestId);
        payload.put("guestId", guestId);
        payload.put("username", "guest");
        payload.put("displayName", "游客");
        return sign(payload);
    }

    private Map<String, Object> basePayload(String subject) {
        long now = Instant.now().getEpochSecond();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("iss", "newai");
        payload.put("sub", subject);
        payload.put("iat", now);
        payload.put("exp", now + ttlSeconds);
        return payload;
    }

    private String sign(Map<String, Object> payload) {
        try {
            Map<String, Object> header = new LinkedHashMap<>();
            header.put("alg", "HS256");
            header.put("typ", "JWT");
            String signingInput = encodePart(objectMapper.writeValueAsBytes(header))
                    + "." + encodePart(objectMapper.writeValueAsBytes(payload));
            return signingInput + "." + encodePart(hmac(signingInput));
        } catch (Exception e) {
            throw new IllegalStateException("JWT 签发失败", e);
        }
    }

    public JwtPrincipal verify(String token) {
        if (token == null || token.isBlank()) {
            throw unauthorized("未登录或登录已过期");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw unauthorized("登录凭证无效，请重新登录");
        }
        try {
            String signingInput = parts[0] + "." + parts[1];
            byte[] expected = hmac(signingInput);
            byte[] actual = DECODER.decode(parts[2]);
            if (!MessageDigest.isEqual(expected, actual)) {
                throw unauthorized("登录凭证无效，请重新登录");
            }
            JsonNode header = objectMapper.readTree(DECODER.decode(parts[0]));
            if (!"HS256".equals(header.path("alg").asText())) {
                throw unauthorized("不支持的签名算法");
            }
            JsonNode payload = objectMapper.readTree(DECODER.decode(parts[1]));
            long exp = payload.path("exp").asLong(0);
            if (exp <= Instant.now().getEpochSecond()) {
                throw unauthorized("登录已过期，请重新登录");
            }
            String subject = payload.path("sub").asText("");
            if (subject.startsWith("guest:")) {
                String guestId = payload.path("guestId").asText(subject.substring("guest:".length()));
                if (guestId.isBlank()) {
                    throw unauthorized("游客凭证无效");
                }
                return new JwtPrincipal(0L, guestId, "guest", "游客");
            }
            long userId = Long.parseLong(subject);
            String username = payload.path("username").asText("");
            String displayName = payload.path("displayName").asText(username);
            return new JwtPrincipal(userId, null, username, displayName);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw unauthorized("登录凭证无效，请重新登录");
        }
    }

    public long ttlSeconds() {
        return ttlSeconds;
    }

    private byte[] hmac(String input) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret, HMAC_ALGORITHM));
            return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("JWT 签名失败", e);
        }
    }

    private static String encodePart(byte[] bytes) {
        return ENCODER.encodeToString(bytes);
    }

    private static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, message);
    }

    /**
     * @param userId   登录用户 id；游客为 0
     * @param guestId  游客 id；登录用户为 null
     */
    public record JwtPrincipal(long userId, String guestId, String username, String displayName) {
        public boolean isGuest() {
            return guestId != null;
        }

        public String ownerType() {
            return isGuest() ? "GUEST" : "USER";
        }

        public String ownerKey() {
            return isGuest() ? guestId : String.valueOf(userId);
        }
    }
}
