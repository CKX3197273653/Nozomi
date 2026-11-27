-- V18: 表注释对齐 V1 / V2 里的原文
--
-- 背景: 本地 mate10db 是早先手工建的表, 当初没写 COMMENT →
--       information_schema.TABLES.TABLE_COMMENT 是空的, 而新库有注释。
--       sys_employee 更特殊: 手工版写的是"员工名册（注册校验用）", V2 原文是"员工工号名册"。
--
-- 纯元数据操作(ALTER TABLE ... COMMENT 是 INSTANT, 不重建表、不动数据),
-- 目的是让"两个环境 describe 出来一模一样", 以后对比结构时不必再人工过滤这条噪音。
-- 幂等: 注释已经一致就跳过。

SET @cmt := (SELECT TABLE_COMMENT FROM information_schema.TABLES
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat');
SET @ddl := IF(IFNULL(@cmt, '') <> '聊天会话表',
    'ALTER TABLE `chat` COMMENT = ''聊天会话表''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @cmt := (SELECT TABLE_COMMENT FROM information_schema.TABLES
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_defect');
SET @ddl := IF(IFNULL(@cmt, '') <> '缺陷表',
    'ALTER TABLE `qc_defect` COMMENT = ''缺陷表''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @cmt := (SELECT TABLE_COMMENT FROM information_schema.TABLES
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_production_param');
SET @ddl := IF(IFNULL(@cmt, '') <> '生产参数表',
    'ALTER TABLE `qc_production_param` COMMENT = ''生产参数表''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @cmt := (SELECT TABLE_COMMENT FROM information_schema.TABLES
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report');
SET @ddl := IF(IFNULL(@cmt, '') <> '质检报告表',
    'ALTER TABLE `qc_report` COMMENT = ''质检报告表''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @cmt := (SELECT TABLE_COMMENT FROM information_schema.TABLES
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user');
SET @ddl := IF(IFNULL(@cmt, '') <> '用户账号表',
    'ALTER TABLE `sys_user` COMMENT = ''用户账号表''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @cmt := (SELECT TABLE_COMMENT FROM information_schema.TABLES
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_employee');
SET @ddl := IF(IFNULL(@cmt, '') <> '员工工号名册',
    'ALTER TABLE `sys_employee` COMMENT = ''员工工号名册''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;