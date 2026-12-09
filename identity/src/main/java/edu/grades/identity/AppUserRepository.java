package edu.grades.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** 按库内用户名唯一索引定位登录账号。 */
interface AppUserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByUsername(String username);
}
