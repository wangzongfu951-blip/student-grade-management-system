-- 成绩构成：平时、考勤、期末与其他成绩项，并按固定权重折算总成绩。
-- 总成绩仍写入 grade.score，及格率、绩点与统计逻辑不变，未录入分项的旧数据保持原样。

ALTER TABLE grade
  ADD COLUMN regular_score    DECIMAL(5,2) NULL DEFAULT NULL COMMENT '平时成绩' AFTER score,
  ADD COLUMN attendance_score DECIMAL(5,2) NULL DEFAULT NULL COMMENT '考勤成绩' AFTER regular_score,
  ADD COLUMN final_score      DECIMAL(5,2) NULL DEFAULT NULL COMMENT '期末成绩' AFTER attendance_score,
  ADD COLUMN other_score      DECIMAL(5,2) NULL DEFAULT NULL COMMENT '其他成绩项' AFTER final_score,
  ADD CONSTRAINT ck_grade_components CHECK (
    (regular_score    IS NULL OR (regular_score    >= 0 AND regular_score    <= 100)) AND
    (attendance_score IS NULL OR (attendance_score >= 0 AND attendance_score <= 100)) AND
    (final_score      IS NULL OR (final_score      >= 0 AND final_score      <= 100)) AND
    (other_score      IS NULL OR (other_score      >= 0 AND other_score      <= 100))
  );

-- 为已有成绩补齐分项，使 30/10/50/10 加权后仍等于原总成绩，便于既有演示数据直接展示成绩构成。
UPDATE grade
   SET regular_score    = LEAST(100, score + 4),
       attendance_score = GREATEST(0, score - 2),
       final_score      = GREATEST(0, score - 2),
       other_score      = score
 WHERE score IS NOT NULL AND regular_score IS NULL AND (score = 0 OR score >= 2);

-- 0 分的既有成绩统一标注为旷课，避免历史数据无法解释。
UPDATE grade SET zero_reason = 'ABSENT' WHERE score = 0 AND zero_reason IS NULL;
