package edu.grades.identity;

import edu.grades.platform.Actor;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 登录账号持久化对象，密码哈希只保留在身份模块内部。 */
@Entity
@Table(name = "app_user")
class AppUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false, length = 16)
    private String role;

    @Column(name = "display_name", nullable = false, length = 64)
    private String displayName;

    @Column(nullable = false)
    private boolean enabled;

    protected AppUser() {
        // JPA 使用无参构造函数加载记录。
    }

    AppUser(String username, String passwordHash, String role, String displayName) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
        this.displayName = displayName;
        this.enabled = true;
    }

    String passwordHash() {
        return passwordHash;
    }

    boolean enabled() {
        return enabled;
    }

    void updateDisplayName(String displayName) {
        // 教师更正学生姓名时同步登录资料，用户名和密码保持不变。
        this.displayName = displayName;
    }

    void updatePassword(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    Actor actor() {
        // 对外仅暴露身份字段。
        return new Actor(id, username, role, displayName);
    }
}
