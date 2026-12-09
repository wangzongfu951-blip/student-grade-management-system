-- 课程性质、0 分原因、历史分组快照及成绩异议工单。
-- 全部为增量变更：既有课程默认必修，既有成绩保持未标注原因，既有成员回填当前班级名称快照。

-- -------------------------------------------------------------
-- 1. 课程性质：必修 / 选修
-- -------------------------------------------------------------
ALTER TABLE course
  ADD COLUMN category VARCHAR(16) NOT NULL DEFAULT 'REQUIRED' COMMENT 'REQUIRED=必修，ELECTIVE=选修' AFTER credits,
  ADD CONSTRAINT ck_course_category CHECK (category IN ('REQUIRED', 'ELECTIVE'));

-- 让演示数据同时具备两类课程，便于展示统计与筛选。
UPDATE course SET category = 'ELECTIVE' WHERE code IN ('CS203', 'CS302');

-- -------------------------------------------------------------
-- 2. 0 分原因：仅在教师录入 0 分时由本人选择
-- -------------------------------------------------------------
ALTER TABLE grade
  ADD COLUMN zero_reason VARCHAR(16) NULL DEFAULT NULL
    COMMENT 'ABSENT=旷课，LEAVE=缺勤，EARLY_LEAVE=早退，OTHER=其他原因' AFTER score,
  ADD CONSTRAINT ck_grade_zero_reason CHECK (
    zero_reason IS NULL OR zero_reason IN ('ABSENT', 'LEAVE', 'EARLY_LEAVE', 'OTHER')
  );

-- -------------------------------------------------------------
-- 3. 历史分组快照：转班或班级改名都不影响成员加入时的分组名称
-- -------------------------------------------------------------
ALTER TABLE enrollment
  ADD COLUMN group_class_name VARCHAR(64) NULL DEFAULT NULL COMMENT '加入时的班级名称快照' AFTER group_class_id;

UPDATE enrollment e
  JOIN class_group cg ON cg.id = e.group_class_id
   SET e.group_class_name = cg.name
 WHERE e.group_class_name IS NULL;

-- -------------------------------------------------------------
-- 4. 成绩异议工单
-- -------------------------------------------------------------
-- 通知类别新增成绩异议处理结果。
ALTER TABLE notification DROP CHECK ck_notification_category;
ALTER TABLE notification
  ADD CONSTRAINT ck_notification_category
  CHECK (category IN ('GRADE_FAILED', 'COURSE_NOTICE', 'GRADE_APPEAL'));

CREATE TABLE grade_appeal (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  course_id   BIGINT UNSIGNED NOT NULL,
  student_id  BIGINT UNSIGNED NOT NULL,
  sheet_id    BIGINT UNSIGNED NOT NULL,
  score       DECIMAL(5,2)    NULL DEFAULT NULL COMMENT '提交时的成绩快照',
  reason      VARCHAR(500)    NOT NULL,
  status      VARCHAR(16)     NOT NULL DEFAULT 'PENDING'
                              COMMENT 'PENDING=待处理，PROCESSING=处理中，RESOLVED=已调整，REJECTED=维持原成绩',
  reply       VARCHAR(500)    NULL DEFAULT NULL,
  handled_by  BIGINT UNSIGNED NULL DEFAULT NULL,
  handled_at  DATETIME        NULL DEFAULT NULL,
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  open_key    VARCHAR(48)     GENERATED ALWAYS AS (
                IF(status IN ('PENDING', 'PROCESSING'), CONCAT(sheet_id, '-', student_id), NULL)
              ) STORED COMMENT '同一成绩册同一学生只允许一条未结案工单',
  PRIMARY KEY (id),
  UNIQUE KEY uk_appeal_open (open_key),
  KEY idx_appeal_course (course_id, status, created_at),
  KEY idx_appeal_student (student_id, created_at),
  CONSTRAINT fk_appeal_course  FOREIGN KEY (course_id)  REFERENCES course (id),
  CONSTRAINT fk_appeal_student FOREIGN KEY (student_id) REFERENCES student (id),
  CONSTRAINT fk_appeal_sheet   FOREIGN KEY (sheet_id)   REFERENCES grade_sheet (id),
  CONSTRAINT fk_appeal_handler FOREIGN KEY (handled_by) REFERENCES app_user (id),
  CONSTRAINT ck_appeal_status  CHECK (status IN ('PENDING', 'PROCESSING', 'RESOLVED', 'REJECTED'))
) ENGINE=InnoDB COMMENT='成绩异议工单';
