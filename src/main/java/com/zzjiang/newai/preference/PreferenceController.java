package com.zzjiang.newai.preference;

import com.zzjiang.newai.auth.AuthContext;
import com.zzjiang.newai.preference.UserPreferenceService.UserPreference;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户 AI 偏好接口：登录用户可保存回复语言、风格与补充要求，后续 Agent 对话自动生效。
 */
@RestController
@RequestMapping("/api/preferences")
public class PreferenceController {

    private final UserPreferenceService preferenceService;

    public PreferenceController(UserPreferenceService preferenceService) {
        this.preferenceService = preferenceService;
    }

    @GetMapping
    public UserPreference get(HttpServletRequest request) {
        return preferenceService.get(AuthContext.requireUserId(request));
    }

    @PutMapping
    public UserPreference save(HttpServletRequest request, @RequestBody PreferenceRequest body) {
        long userId = AuthContext.requireUserId(request);
        return preferenceService.save(userId,
                body == null ? null : body.language(),
                body == null ? null : body.style(),
                body == null ? null : body.customPrompt());
    }

    public record PreferenceRequest(String language, String style, String customPrompt) {
    }
}
