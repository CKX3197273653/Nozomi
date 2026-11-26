-- ============================================================
-- V13: 五级判定 + 人工覆盖审计 + 报废事实
--   ① qc_report.machine_severity / machine_severity_rule  机器判定及其规则码
--   ② qc_report.severity_override*                        人工覆盖痕迹(谁/何时/为什么)
--   ③ qc_report.scrap                                     事实: 零件是否不可用/整批报废
--   ④ qc_severity_log                                     追加式审计表(缺陷快照 + before/after)
--
-- 不变式: severity_level = 覆盖过 ? 人工值 : machine_severity
--         人工覆盖永不写 machine_severity; 重跑只刷新 machine_*, 不推翻人工结果
--
-- 注: machine_severity 不在 SQL 里回填 —— 分级规则只在 QcSeverityRules 一份,
--     SQL 再抄一遍必然漂移; 存量报告由"重算接口"用 Java 补。
-- 幂等守卫(与 V8~V10 同风格)
-- ============================================================

-- ① 机器判定等级
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'machine_severity');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `machine_severity` VARCHAR(16) DEFAULT NULL COMMENT ''机器判定等级(合格/轻微/一般/严重/致命)''', 'SELECT ''qc_report.machine_severity 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ② 命中的规则码(审计: 为什么是致命)
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'machine_severity_rule');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `machine_severity_rule` VARCHAR(32) DEFAULT NULL COMMENT ''命中的规则码(如 SEVERE_GE_2)''', 'SELECT ''qc_report.machine_severity_rule 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ③ 是否已被人工覆盖
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'severity_override');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `severity_override` TINYINT(1) NOT NULL DEFAULT 0 COMMENT ''是否已被人工覆盖: 0-否 1-是''', 'SELECT ''qc_report.severity_override 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ④ 覆盖人
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'severity_override_by');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `severity_override_by` VARCHAR(64) DEFAULT NULL COMMENT ''覆盖人(用户名/工号)''', 'SELECT ''qc_report.severity_override_by 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ⑤ 覆盖时间
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'severity_override_time');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `severity_override_time` DATETIME DEFAULT NULL COMMENT ''覆盖时间(服务端时间)''', 'SELECT ''qc_report.severity_override_time 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ⑥ 覆盖理由(必填,非空由接口层校验)
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'severity_override_reason');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `severity_override_reason` VARCHAR(500) DEFAULT NULL COMMENT ''覆盖理由''', 'SELECT ''qc_report.severity_override_reason 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ⑦ 事实: 零件是否不可用/整批报废(直通"致命")
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'scrap');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `scrap` TINYINT(1) NOT NULL DEFAULT 0 COMMENT ''事实: 零件是否不可用/整批报废: 0-否 1-是''', 'SELECT ''qc_report.scrap 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ⑧ 追加式审计表: 只 INSERT, 永不 UPDATE/DELETE
CREATE TABLE IF NOT EXISTS `qc_severity_log` (
                                                 `id`                    bigint       NOT NULL AUTO_INCREMENT,
                                                 `report_id`             bigint       NOT NULL COMMENT '报告 ID',
                                                 `report_no`             varchar(100) DEFAULT NULL COMMENT '报告编号(冗余,便于审计查询)',
                                                 `change_type`           varchar(16)  NOT NULL COMMENT 'MACHINE-机器判定 OVERRIDE-人工覆盖 RESET-撤销覆盖 BACKFILL-存量回填',
                                                 `old_severity`          varchar(16)  DEFAULT NULL COMMENT '变更前(最终生效值)',
                                                 `new_severity`          varchar(16)  DEFAULT NULL COMMENT '变更后(最终生效值)',
                                                 `machine_severity`      varchar(16)  DEFAULT NULL COMMENT '当时的机器判定',
                                                 `machine_severity_rule` varchar(32)  DEFAULT NULL COMMENT '当时命中的规则码',
                                                 `defect_snapshot`       json         DEFAULT NULL COMMENT '判定时的缺陷快照(各等级计数+明细)',
                                                 `reason`                varchar(500) DEFAULT NULL COMMENT '覆盖/重置理由',
                                                 `operator`              varchar(64)  DEFAULT NULL COMMENT '操作人(AI 写入时记 SYSTEM)',
                                                 `create_time`           datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                                 PRIMARY KEY (`id`),
                                                 KEY `idx_report_time` (`report_id`, `create_time`),
                                                 KEY `idx_report_no` (`report_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;