-- ============================================================
-- V11: 生产参数补单位（四列，老数据靠 DEFAULT 自动补齐）
-- 幂等守卫沿用 V8/V9/V10 的 information_schema 风格
-- ============================================================

-- ① 温度单位
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME   = 'qc_production_param'
                 AND COLUMN_NAME  = 'temperature_unit');
SET @ddl := IF(@exist = 0,
    'ALTER TABLE qc_production_param ADD COLUMN `temperature_unit` VARCHAR(10) NOT NULL DEFAULT ''℃'' COMMENT ''温度单位''',
    'SELECT ''temperature_unit 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ② 压力单位
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME   = 'qc_production_param'
                 AND COLUMN_NAME  = 'pressure_unit');
SET @ddl := IF(@exist = 0,
    'ALTER TABLE qc_production_param ADD COLUMN `pressure_unit` VARCHAR(10) NOT NULL DEFAULT ''MPa'' COMMENT ''压力单位''',
    'SELECT ''pressure_unit 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ③ 湿度单位
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME   = 'qc_production_param'
                 AND COLUMN_NAME  = 'humidity_unit');
SET @ddl := IF(@exist = 0,
    'ALTER TABLE qc_production_param ADD COLUMN `humidity_unit` VARCHAR(10) NOT NULL DEFAULT ''%'' COMMENT ''湿度单位''',
    'SELECT ''humidity_unit 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ④ 速度单位
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE()
                 AND TABLE_NAME   = 'qc_production_param'
                 AND COLUMN_NAME  = 'speed_unit');
SET @ddl := IF(@exist = 0,
    'ALTER TABLE qc_production_param ADD COLUMN `speed_unit` VARCHAR(10) NOT NULL DEFAULT ''rpm'' COMMENT ''速度单位''',
    'SELECT ''speed_unit 已存在,跳过''');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;
