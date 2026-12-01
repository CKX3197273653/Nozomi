-- ============================================================
-- V19: 给 sys_user.phone 补唯一索引
--
-- 为什么要加：
--   手机号是"这个人"的标识（将来找回密码/短信验证靠它），不是描述性字段，
--   和 username / email 一样必须唯一。目前 phone 只有代码层校验，
--   两个请求并发提交时都能通过校验 → 会写出重复手机号，代码拦不住。
--   加数据库唯一索引才是真正的兜底。
--
-- ⚠️ 执行前先自查（有脏数据会让本次迁移失败 → 应用启动失败）：
--    SELECT phone, COUNT(*) c FROM sys_user
--     WHERE phone IS NOT NULL AND phone <> ''
--     GROUP BY phone HAVING c > 1;
--    预期 0 行。若不为 0，先人工合并/清理，别让迁移替你删数据。
--
-- 唯一索引对 NULL 不生效 → 「不填手机号」仍允许多人，不会误伤。
-- ============================================================

-- ① 先把空串归一成 NULL。
--    唯一索引对 '' 生效、对 NULL 不生效：若库里残留 ''，第二个人再填空串就会撞索引报 500。
UPDATE `sys_user` SET `phone` = NULL WHERE `phone` = '';

-- ② 幂等补索引（MySQL 8 不支持 ADD UNIQUE ... IF NOT EXISTS，只能用 information_schema 守卫）
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = DATABASE()
                      AND TABLE_NAME   = 'sys_user'
                      AND INDEX_NAME   = 'uk_phone');
SET @ddl := IF(@idx_exists = 0,
    'ALTER TABLE `sys_user` ADD UNIQUE KEY `uk_phone` (`phone`)',
    'DO 0');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;