-- V14: qc_defect.severity 归一到中文五级
--
-- 为什么必须做：severity_level 已是唯一判定口径（合格率只认它，total_defects 降级为纯计数），
-- 而 QcSeverityRules.count() 遇到认不出的等级会静默 continue —— 一行 '中' 就能让
-- 一份真有缺陷的报告被判成「合格」。所以这一列只允许 合格/轻微/一般/严重/致命 五个值。
--
-- 幂等：按 UPPER(TRIM(severity)) 精确匹配别名，中文行原样不动，重复执行无副作用。

UPDATE qc_defect SET severity = '致命' WHERE UPPER(TRIM(severity)) IN ('FATAL', 'CRITICAL');
UPDATE qc_defect SET severity = '严重' WHERE UPPER(TRIM(severity)) IN ('SEVERE', 'HIGH');
UPDATE qc_defect SET severity = '一般' WHERE UPPER(TRIM(severity)) IN ('GENERAL', 'MEDIUM', 'WARNING');
UPDATE qc_defect SET severity = '轻微' WHERE UPPER(TRIM(severity)) IN ('MINOR', 'LOW');

-- 缺陷的等级不可能是「合格」，这是矛盾数据。按「一般」处理而不是置空：
-- 置 NULL 会让它被 count() 跳过（等于假装没这个缺陷），按一般至少不会低估严重度。
UPDATE qc_defect SET severity = '一般' WHERE UPPER(TRIM(severity)) IN ('QUALIFIED', 'NONE', 'NORMAL');

-- 空串/全空格 = 没填，置 NULL（否则 GROUP BY severity 会多出一个空桶）
UPDATE qc_defect SET severity = NULL WHERE severity IS NOT NULL AND TRIM(severity) = '';