package edu.grades.identity;

import edu.grades.platform.Actor;
import edu.grades.platform.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/** 登录校验与受信任的内部建号入口。 */
@Service
public class AccountService {
    private final AppUserRepository users;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(10);
    private final String missingAccountHash = encoder.encode(UUID.randomUUID().toString());

    AccountService(AppUserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public boolean isEmpty() {
        return users.count() == 0;
    }

    @Transactional
    public Actor create(String username, String password, String role, String displayName) {
        // 账号与调用方的学生档案可一起提交；数据库负责用户名唯一性。
        return users.save(new AppUser(username, encoder.encode(password), role, displayName)).actor();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void updateDisplayName(long userId, String displayName) {
        // 必须加入学生档案的事务，保证两处姓名一起成功或一起回滚。
        AppUser user = users.findById(userId)
            .orElseThrow(() -> new IllegalStateException("学生档案缺少关联账号"));
        user.updateDisplayName(displayName);
    }

    @Transactional(readOnly = true)
    Actor authenticate(String username, String password) {
        AppUser user = users.findByUsername(username).orElse(null);
        // 无此账号时同样做一次 BCrypt 比对，失败文案与错误密码一致。
        String hash = user == null ? missingAccountHash : user.passwordHash();
        boolean matches = encoder.matches(password, hash);
        if (user == null || !matches || !user.enabled()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_INVALID_CREDENTIALS", "账号或密码不正确");
        }
        return user.actor();
    }

    @Transactional
    public void changePassword(Actor actor, String currentPassword, String newPassword) {
        AppUser user = users.findById(actor.id())
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "账号不存在"));
        if (!encoder.matches(currentPassword, user.passwordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "参数校验未通过",
                java.util.List.of(java.util.Map.of("field", "currentPassword", "reason", "当前密码不正确")));
        }
        if (encoder.matches(newPassword, user.passwordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "参数校验未通过",
                java.util.List.of(java.util.Map.of("field", "newPassword", "reason", "新密码不能与当前密码相同")));
        }
        user.updatePassword(encoder.encode(newPassword));
    }

    @Transactional(readOnly = true)
    Optional<Actor> findEnabledActor(long userId) {
        return users.findById(userId).filter(AppUser::enabled).map(AppUser::actor);
    }
}
