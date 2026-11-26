-- ============================================================
-- V12: 根因结论侧表(每份报告一条档案, report_id 唯一)
-- 开发库已手工建过: IF NOT EXISTS 幂等跳过; 空库由 Flyway 自动创建
-- 结构照抄开发库 SHOW CREATE TABLE, 保证两库一致
-- ============================================================
CREATE TABLE IF NOT EXISTS `qc_root_cause` (
                                               `id` bigint NOT NULL AUTO_INCREMENT,
                                               `report_id` bigint NOT NULL,
                                               `report_no` varchar(100) NOT NULL,
    `result` longtext NOT NULL COMMENT '根因分析结果 JSON',
    `analyzed_at` datetime NOT NULL,
    `analyzed_by` bigint DEFAULT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_report_id` (`report_id`)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;