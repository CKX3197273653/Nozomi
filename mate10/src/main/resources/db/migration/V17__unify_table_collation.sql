-- V17: 全库表排序规则统一到 utf8mb4_unicode_ci
--
-- 背景(2026-11-26 空库验证 + SHOW CREATE TABLE 对照发现):
--   同一个仓库跑出来的库, 排序规则是混着的 ——
--     V1 / V2 建的表   → utf8mb4_unicode_ci
--     V12 / V13 建的表 → utf8mb4_0900_ai_ci     ← 迁移脚本里写死了 COLLATE
--   本地 mate10db 又是更早的手工建表(多数 0900_ai_ci)。
--   ⇒ 生产环境本身就是 7 张 unicode + 2 张 0900 混着, 不是"本地漂移"。
--
-- 为什么选 unicode_ci 而不是 0900:
--   deploy/docker-compose.yml 里 mysql 的命令行就是 --collation-server=utf8mb4_unicode_ci,
--   V1/V2 也是它 ⇒ 只需改 2 张表, 而不是改 7 张表 + 改 compose。
--
-- 危害(当前未触发, 属于埋雷):
--   两个排序规则不同的 varchar 列一旦互相比较 / JOIN, MySQL 报
--   Illegal mix of collations (1267)。目前 8 处 JOIN 全走数字 id, 所以没炸。
--
-- 幂等: 只对"当前不是 utf8mb4_unicode_ci"的表执行, 已一致的环境不会被无谓重建。
-- 不动 flyway_schema_history —— 那是 Flyway 自己的表, 保持它创建时的样子。

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `chat` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_record');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `chat_record` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_defect');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `qc_defect` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_production_param');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `qc_production_param` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `qc_report` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_root_cause');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `qc_root_cause` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_severity_log');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `qc_severity_log` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_employee');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `sys_employee` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := (SELECT TABLE_COLLATION FROM information_schema.TABLES
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user');
SET @ddl := IF(@c IS NOT NULL AND @c <> 'utf8mb4_unicode_ci',
    'ALTER TABLE `sys_user` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;