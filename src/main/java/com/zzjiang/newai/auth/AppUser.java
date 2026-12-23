package com.zzjiang.newai.auth;

/**
 * 用户实体：对应 app_user 表，passwordHash 只在服务端使用，不会返回给前端。
 */
public record AppUser(long id, String username, String passwordHash, String displayName) {
}
