-- V16: chat 的两个时间列对齐 V1 的定义
--
-- 背景(2026-11-26 空库验证发现):
--   mate10db 的 V1 从未执行(baseline 跳过了 V1), chat 是手工建表 → 两列没有任何默认值;
--   而新机器/生产由 V1 建出来的带 DEFAULT CURRENT_TIMESTAMP(updateTime 还带 ON UPDATE)。
--   今天不修也能跑(代码里 ChatServiceImpl:31-32 手工赋值, 库里 67 条零 NULL),
--   但两套环境行为分叉: 将来任何新增插入路径漏赋值 → 新库自动填时间, 老库得 NULL,
--   而且只有老环境会坏 → 属于"只会在生产暴露"的坑。
--
-- 只改 默认值 / 自动更新 / 列注释; 类型与可空性(datetime NULL)保持不动。
-- 幂等: 沿用 V8~V15 的 information_schema 守卫风格, 已是 CURRENT_TIMESTAMP 则跳过。

SET @need := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE()
                AND TABLE_NAME = 'chat'
                AND COLUMN_NAME IN ('createTime', 'updateTime')
                AND (COLUMN_DEFAULT IS NULL OR COLUMN_DEFAULT <> 'CURRENT_TIMESTAMP'));

SET @ddl := IF(@need > 0,
    'ALTER TABLE `chat`
       MODIFY COLUMN `createTime` datetime DEFAULT CURRENT_TIMESTAMP COMMENT ''创建时间'',
       MODIFY COLUMN `updateTime` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT ''更新时间''',
    'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;