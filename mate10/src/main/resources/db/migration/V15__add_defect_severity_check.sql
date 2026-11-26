-- ============================================================
-- V15: qc_defect.severity 加 CHECK 约束（只允许五级中文 + NULL）
--
-- 为什么加：severity_level 已是唯一判定口径（合格率只认它），
--   而 QcSeverityRules.count() 遇到认不出的等级会静默 continue ——
--   一行 'HIGH' 或 '中' 就能让一份真有缺陷的报告被判成「合格」。
--   写入侧已由 AiResultParser.normalizeSeverity 归一，这里是第二道保险，
--   防的是绕过它的路径（新增入口 / 手工 SQL / 将来别的生产者）。
--
-- 前置：V14 已把存量归一到五级中文（当前 21 行全部合法，否则本迁移会失败）
-- 幂等守卫（与 V8 / V13 同风格）
-- 注：MySQL 8.0.16+ 才真正强制 CHECK；项目用 mysql:8.0，满足
-- ============================================================

SET @exist := (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
               WHERE TABLE_SCHEMA    = DATABASE()
                 AND TABLE_NAME      = 'qc_defect'
                 AND CONSTRAINT_NAME = 'chk_qc_defect_severity');
SET @ddl := IF(@exist = 0,
    'ALTER TABLE qc_defect ADD CONSTRAINT `chk_qc_defect_severity` CHECK (`severity` IS NULL OR `severity` IN (''合格'',''轻微'',''一般'',''严重'',''致命''))',
    'SELECT ''chk_qc_defect_severity 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;