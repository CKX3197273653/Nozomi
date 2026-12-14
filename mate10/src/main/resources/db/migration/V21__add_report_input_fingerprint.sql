-- ============================================================
-- V21: qc_report 加输入指纹（a4-5：同一输入不重复分析）
--
-- 三列各管一件事：
--   ① input_fingerprint      sha256(文件字节 + 生效prompt + 解析器版本 + 模型标识)，64 hex
--   ② input_fingerprint_ver  口径标识，如 b1|p1|open_ai:deepseek-chat
--   ③ input_fingerprint_at   什么时候算的（审计：这条短信用的是哪个口径）
--
-- 为什么放 MySQL 而不是 Redis：
--   短路的判据是「这份报告当前的结果，是不是这次输入的产物」—— 结果在 MySQL。
--   指纹若放 Redis，会出现「Redis 有指纹、而 MySQL 的结果被改过 / 报告被归档」的
--   跨存储不一致；而且 TTL 过期或 FLUSH 之后指纹消失 → 全量重算 → AI 账单与消息
--   队列同时挨打。缓存可以丢，判断依据不能丢。
--
-- 为什么 ver 是 VARCHAR(64) 而不是 32：
--   实测 b1|p1|ollama:deepseek-r1:latest           = 31 字符，32 只差 1 个；
--   模型名稍长 b1|p1|ollama:deepseek-coder-v2:16b  = 36，直接超。
--   超了在严格模式报错（分析失败）、非严格模式静默截断（两行 ver 变成一样的，
--   事后审计会失真）。
--
-- 幂等守卫（与 V8 / V13 / V15 同风格）：
--   MySQL 8 不支持 ALTER TABLE ... ADD COLUMN IF NOT EXISTS（那是 MariaDB 语法），
--   故用 information_schema 判断 + PREPARE，保证重复执行影响 0 行。
-- ============================================================

-- ① 输入指纹本体
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'input_fingerprint');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `input_fingerprint` VARCHAR(64) DEFAULT NULL COMMENT ''输入指纹 sha256(文件字节+prompt+解析器版本+模型)，NULL=未计算''', 'SELECT ''qc_report.input_fingerprint 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ② 口径标识(用于批量作废旧口径: UPDATE qc_report SET input_fingerprint=NULL WHERE input_fingerprint_ver LIKE 'b1%')
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'input_fingerprint_ver');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `input_fingerprint_ver` VARCHAR(64) DEFAULT NULL COMMENT ''口径标识 b1|p1|open_ai:deepseek-chat，用于批量作废旧口径''', 'SELECT ''qc_report.input_fingerprint_ver 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ③ 指纹计算时间(服务端时间,审计用)
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'qc_report' AND COLUMN_NAME = 'input_fingerprint_at');
SET @ddl := IF(@exist = 0, 'ALTER TABLE qc_report ADD COLUMN `input_fingerprint_at` DATETIME DEFAULT NULL COMMENT ''输入指纹计算时间(审计口径来源)''', 'SELECT ''qc_report.input_fingerprint_at 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;
