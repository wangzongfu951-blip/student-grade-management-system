-- 学期归档、课程学分与通知中心。成绩仍归属成绩册，通过课程确定学期。
CREATE TABLE academic_term (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  code VARCHAR(24) NOT NULL,
  name VARCHAR(64) NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  makeup_at DATETIME NULL COMMENT '该学期下一次补考时间',
  is_current TINYINT(1) NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_term_code (code),
  CONSTRAINT ck_term_dates CHECK (end_date > start_date)
) ENGINE=InnoDB COMMENT='学期与补考安排';

INSERT INTO academic_term (code, name, start_date, end_date, makeup_at, is_current) VALUES
('2025-2026-1', '2025—2026 学年 第一学期', '2025-09-01', '2026-01-18', '2026-03-02 09:00:00', 0),
('2025-2026-2', '2025—2026 学年 第二学期', '2026-02-23', '2026-07-12', '2026-08-31 09:00:00', 0),
('2026-2027-1', '2026—2027 学年 第一学期', '2026-08-31', '2027-01-17', '2027-03-01 09:00:00', 1);

ALTER TABLE course
  ADD COLUMN term_id BIGINT UNSIGNED NULL AFTER id,
  ADD COLUMN credits DECIMAL(3,1) NOT NULL DEFAULT 3.0 AFTER name,
  ADD CONSTRAINT fk_course_term FOREIGN KEY (term_id) REFERENCES academic_term(id),
  ADD CONSTRAINT ck_course_credits CHECK (credits >= 0.5 AND credits <= 20.0),
  ADD KEY idx_course_term (term_id);

UPDATE course SET term_id = (SELECT id FROM academic_term WHERE code = '2025-2026-2') WHERE term_id IS NULL;
ALTER TABLE course MODIFY COLUMN term_id BIGINT UNSIGNED NOT NULL;

CREATE TABLE notification (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  recipient_user_id BIGINT UNSIGNED NOT NULL,
  category VARCHAR(24) NOT NULL,
  title VARCHAR(128) NOT NULL,
  content VARCHAR(1000) NOT NULL,
  course_id BIGINT UNSIGNED NULL,
  sheet_id BIGINT UNSIGNED NULL,
  makeup_at DATETIME NULL,
  read_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  dedupe_key VARCHAR(160) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_notification_dedupe (recipient_user_id, dedupe_key),
  KEY idx_notification_recipient (recipient_user_id, id),
  CONSTRAINT fk_notification_recipient FOREIGN KEY (recipient_user_id) REFERENCES app_user(id),
  CONSTRAINT fk_notification_course FOREIGN KEY (course_id) REFERENCES course(id),
  CONSTRAINT fk_notification_sheet FOREIGN KEY (sheet_id) REFERENCES grade_sheet(id),
  CONSTRAINT ck_notification_category CHECK (category IN ('GRADE_FAILED', 'COURSE_NOTICE'))
) ENGINE=InnoDB COMMENT='成绩预警、补考与课程通知';
