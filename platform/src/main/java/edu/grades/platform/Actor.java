package edu.grades.platform;

import org.springframework.http.HttpStatus;

/** 服务端从当前会话解析出的身份。 */
public record Actor(long id, String username, String role, String displayName) {
    public void requireRole(String requiredRole) {
        if (!requiredRole.equals(role)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "AUTH_FORBIDDEN_ROLE", "无权使用该功能");
        }
    }
}
