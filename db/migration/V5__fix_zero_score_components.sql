-- 修正 0 分成绩的分项：V4 的加权回填会把 0 分折算成 1 分，这里统一归零，保证展示与总成绩一致。
UPDATE grade
   SET regular_score = 0, attendance_score = 0, final_score = 0, other_score = 0
 WHERE score = 0
   AND (regular_score > 0 OR attendance_score > 0 OR final_score > 0 OR other_score > 0);
