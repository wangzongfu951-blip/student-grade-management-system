-- 课程上课安排：教师维护时间、地点与周次，学生只读查看。
CREATE TABLE course_schedule (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  course_id    BIGINT UNSIGNED NOT NULL,
  weekday      TINYINT         NOT NULL COMMENT '1=周一 … 7=周日',
  start_period TINYINT         NOT NULL COMMENT '开始节次 1—12',
  end_period   TINYINT         NOT NULL COMMENT '结束节次，须不小于开始节次',
  location     VARCHAR(64)     NULL DEFAULT NULL COMMENT '上课地点',
  weeks        VARCHAR(32)     NULL DEFAULT NULL COMMENT '上课周次，如 1-16 周',
  PRIMARY KEY (id),
  KEY idx_schedule_course (course_id, weekday, start_period),
  CONSTRAINT fk_schedule_course FOREIGN KEY (course_id) REFERENCES course (id) ON DELETE CASCADE,
  CONSTRAINT ck_schedule_weekday CHECK (weekday BETWEEN 1 AND 7),
  CONSTRAINT ck_schedule_period CHECK (start_period BETWEEN 1 AND 12 AND end_period BETWEEN start_period AND 12)
) ENGINE=InnoDB COMMENT='课程上课安排';
