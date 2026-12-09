package edu.grades.identity;

import edu.grades.platform.Actor;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 对外提供登录、当前身份与退出接口。 */
@RestController
@RequestMapping("/api/auth")
class AuthController {
    static final String SESSION_COOKIE = "GSMSESSION";

    private final AccountService accounts;
    private final SessionService sessions;
    private final boolean secureCookie;

    AuthController(AccountService accounts, SessionService sessions,
                   @Value("${grade.session-cookie-secure:false}") boolean secureCookie) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.secureCookie = secureCookie;
    }

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Actor> login(@Valid @RequestBody LoginRequest credentials, HttpServletRequest request) {
        Actor actor = accounts.authenticate(credentials.username(), credentials.password());
        // 登录成功后撤销当前浏览器旧会话，再发放新 Cookie。
        sessions.revoke(sessionToken(request));
        ResponseCookie cookie = sessionCookie(sessions.issue(actor), request).build();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(actor);
    }

    @GetMapping("/me")
    Actor me(Actor actor) {
        return actor;
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest request) {
        // 请求在 MVC 拦截器中完成认证，撤销后同一令牌立即失效。
        sessions.revoke(sessionToken(request));
        ResponseCookie expired = sessionCookie("", request).maxAge(0).build();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, expired.toString()).build();
    }

    private ResponseCookie.ResponseCookieBuilder sessionCookie(String value, HttpServletRequest request) {
        return ResponseCookie.from(SESSION_COOKIE, value)
                .httpOnly(true)
                .secure(secureCookie || request.isSecure())
                .sameSite("Lax")
                .path("/");
    }

    static String sessionToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (SESSION_COOKIE.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    record LoginRequest(
            @NotNull(message = "请输入账号") @Size(min = 4, max = 32, message = "账号须为 4—32 个字符")
            String username,
            @NotNull(message = "请输入密码") @Size(min = 6, max = 32, message = "密码须为 6—32 个字符")
            String password) {
    }
}
