-- 历史工单初始版本为 0，处理时原子递增，不重写已公布成绩。
ALTER TABLE grade_appeal ADD COLUMN revision INT UNSIGNED NOT NULL DEFAULT 0;
