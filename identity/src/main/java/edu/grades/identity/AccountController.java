package edu.grades.identity;

import edu.grades.platform.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 本人资料与密码维护；账号由教师创建，不提供自助注册或找回。 */
@RestController
@RequestMapping("/api/account")
class AccountController {
    private final AccountService accounts;

    AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    record ProfileView(String username, String displayName, String role) {}

    @GetMapping
    ProfileView profile(Actor actor) {
        return new ProfileView(actor.username(), actor.displayName(), actor.role());
    }

    @PostMapping("/password")
    void changePassword(Actor actor, @Valid @RequestBody PasswordRequest request) {
        accounts.changePassword(actor, request.currentPassword(), request.newPassword());
    }

    record PasswordRequest(
            @NotBlank(message = "请输入当前密码") String currentPassword,
            @NotBlank(message = "请输入新密码")
            @Size(min = 6, max = 32, message = "新密码须为 6—32 个字符") String newPassword) {}
}
