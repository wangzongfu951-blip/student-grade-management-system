-- =============================================================
--  高校学生成绩管理系统 · 建表脚本
--  MySQL 8.0.16+ / InnoDB / utf8mb4
--  执行：mysql -uroot -p < schema.sql
--  说明：本脚本只建结构，不含账号密码（密码须由应用以 BCrypt 生成），
--        种子数据见《02-数据模型.md》第 5 节，由应用首次启动写入。
-- =============================================================

DROP DATABASE IF EXISTS grade_mgmt;
CREATE DATABASE grade_mgmt
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;
USE grade_mgmt;

-- -------------------------------------------------------------
-- 1. 账号
-- -------------------------------------------------------------
CREATE TABLE app_user (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  username      VARCHAR(32)     NOT NULL COMMENT '教师工号 / 学生学号',
  password_hash VARCHAR(100)    NOT NULL COMMENT 'BCrypt，禁止明文或 MD5',
  role          VARCHAR(16)     NOT NULL COMMENT 'TEACHER / STUDENT',
  display_name  VARCHAR(64)     NOT NULL,
  enabled       TINYINT(1)      NOT NULL DEFAULT 1,
  created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_username (username),
  CONSTRAINT ck_user_role CHECK (role IN ('TEACHER','STUDENT'))
) ENGINE=InnoDB COMMENT='登录账号';

-- -------------------------------------------------------------
-- 2. 班级（软删除 + 生成列唯一，保证删掉同名班后可再建）
-- -------------------------------------------------------------
CREATE TABLE class_group (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  name        VARCHAR(64)     NOT NULL,
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at  DATETIME        NULL DEFAULT NULL COMMENT '非空=已删除',
  name_active VARCHAR(64)     GENERATED ALWAYS AS (IF(deleted_at IS NULL, name, NULL)) STORED
                              COMMENT '仅未删除行取名称，供唯一索引使用',
  PRIMARY KEY (id),
  UNIQUE KEY uk_class_name_active (name_active),
  KEY idx_class_deleted (deleted_at)
) ENGINE=InnoDB COMMENT='行政班级目录（全局共享）';

-- -------------------------------------------------------------
-- 3. 学生档案（current_class_id 可空，但转班不影响历史成绩）
-- -------------------------------------------------------------
CREATE TABLE student (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id          BIGINT UNSIGNED NOT NULL,
  student_no       VARCHAR(32)     NOT NULL,
  name             VARCHAR(64)     NOT NULL,
  current_class_id BIGINT UNSIGNED NULL DEFAULT NULL,
  created_at       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_student_no (student_no),
  UNIQUE KEY uk_student_user (user_id),
  KEY idx_student_class (current_class_id),
  CONSTRAINT fk_student_user  FOREIGN KEY (user_id)          REFERENCES app_user (id),
  CONSTRAINT fk_student_class FOREIGN KEY (current_class_id) REFERENCES class_group (id)
) ENGINE=InnoDB COMMENT='学生档案';

-- -------------------------------------------------------------
-- 4. 课程（归属单一教师）
-- -------------------------------------------------------------
CREATE TABLE course (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  code       VARCHAR(32)     NOT NULL,
  name       VARCHAR(128)    NOT NULL,
  teacher_id BIGINT UNSIGNED NOT NULL,
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_course_teacher_code (teacher_id, code),
  CONSTRAINT fk_course_teacher FOREIGN KEY (teacher_id) REFERENCES app_user (id)
) ENGINE=InnoDB COMMENT='课程';

-- -------------------------------------------------------------
-- 5. 课程班级单元（成绩册的粒度）
-- -------------------------------------------------------------
CREATE TABLE course_class (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  course_id      BIGINT UNSIGNED NOT NULL,
  class_group_id BIGINT UNSIGNED NOT NULL,
  created_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_cc (course_id, class_group_id),
  CONSTRAINT fk_cc_course FOREIGN KEY (course_id)      REFERENCES course (id),
  CONSTRAINT fk_cc_class  FOREIGN KEY (class_group_id) REFERENCES class_group (id)
) ENGINE=InnoDB COMMENT='某课程下的一个班级分组';

-- -------------------------------------------------------------
-- 6. 课程成员（group_class_id 是加入时的班级快照，转班不改）
-- -------------------------------------------------------------
CREATE TABLE enrollment (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  course_id      BIGINT UNSIGNED NOT NULL,
  student_id     BIGINT UNSIGNED NOT NULL,
  group_class_id BIGINT UNSIGNED NOT NULL COMMENT '加入时的班级快照，写入后不变',
  status         VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / REMOVED',
  joined_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  removed_at     DATETIME        NULL DEFAULT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_enroll (course_id, student_id),
  KEY idx_enroll_sheet (course_id, group_class_id, status),
  KEY idx_enroll_student (student_id, status),
  CONSTRAINT fk_enroll_course  FOREIGN KEY (course_id)      REFERENCES course (id),
  CONSTRAINT fk_enroll_student FOREIGN KEY (student_id)     REFERENCES student (id),
  CONSTRAINT fk_enroll_class   FOREIGN KEY (group_class_id) REFERENCES class_group (id),
  CONSTRAINT ck_enroll_status  CHECK (status IN ('ACTIVE','REMOVED'))
) ENGINE=InnoDB COMMENT='课程成员';

-- -------------------------------------------------------------
-- 7. 成绩册（状态与版本号的唯一载体）
-- -------------------------------------------------------------
CREATE TABLE grade_sheet (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  course_id      BIGINT UNSIGNED NOT NULL,
  class_group_id BIGINT UNSIGNED NOT NULL,
  status         VARCHAR(16)     NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / CONFIRMED',
  version        INT             NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  confirmed_at   DATETIME        NULL DEFAULT NULL,
  confirmed_by   BIGINT UNSIGNED NULL DEFAULT NULL,
  created_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_sheet (course_id, class_group_id),
  CONSTRAINT fk_sheet_course  FOREIGN KEY (course_id)      REFERENCES course (id),
  CONSTRAINT fk_sheet_class   FOREIGN KEY (class_group_id) REFERENCES class_group (id),
  CONSTRAINT fk_sheet_confirm FOREIGN KEY (confirmed_by)   REFERENCES app_user (id),
  CONSTRAINT ck_sheet_status  CHECK (status IN ('DRAFT','CONFIRMED'))
) ENGINE=InnoDB COMMENT='一门课一个班一张成绩册';

-- -------------------------------------------------------------
-- 8. 成绩（score 为 NULL 表示未录入，0 是真实 0 分）
-- -------------------------------------------------------------
CREATE TABLE grade (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  sheet_id    BIGINT UNSIGNED NOT NULL,
  student_id  BIGINT UNSIGNED NOT NULL,
  score       DECIMAL(5,2)    NULL DEFAULT NULL COMMENT 'NULL=未录入；0=真实 0 分',
  updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  updated_by  BIGINT UNSIGNED NULL DEFAULT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_grade (sheet_id, student_id),
  KEY idx_grade_student (student_id),
  CONSTRAINT fk_grade_sheet   FOREIGN KEY (sheet_id)   REFERENCES grade_sheet (id),
  CONSTRAINT fk_grade_student FOREIGN KEY (student_id) REFERENCES student (id),
  CONSTRAINT ck_grade_range   CHECK (score IS NULL OR (score >= 0 AND score <= 100))
) ENGINE=InnoDB COMMENT='成绩明细';

-- -------------------------------------------------------------
-- 9. 审计留痕
-- -------------------------------------------------------------
CREATE TABLE audit_log (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  actor_user_id BIGINT UNSIGNED NOT NULL,
  action        VARCHAR(32)     NOT NULL COMMENT 'SHEET_CONFIRM/MEMBER_REMOVE/CLASS_DELETE/CLASS_RENAME/STUDENT_MOVE_CLASS',
  target_type   VARCHAR(32)     NOT NULL,
  target_id     BIGINT UNSIGNED NOT NULL,
  detail        JSON            NULL,
  created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_audit_time (created_at),
  KEY idx_audit_target (target_type, target_id),
  CONSTRAINT fk_audit_actor FOREIGN KEY (actor_user_id) REFERENCES app_user (id)
) ENGINE=InnoDB COMMENT='关键操作留痕（不记录密码与令牌）';

-- =============================================================
-- 自检：执行后应得到 9 张表
-- SELECT table_name FROM information_schema.tables
--  WHERE table_schema='grade_mgmt' ORDER BY table_name;
-- =============================================================
