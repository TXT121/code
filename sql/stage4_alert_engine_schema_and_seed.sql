-- =============================================================================
-- 阶段 4：双级阈值预警规则扩展、Redis 滑动窗字段、16 条 GB/T 18883-2022 规则及 Quartz 巡检任务
-- 执行库：ry-zzyl（幂等可重复执行）
-- =============================================================================

USE `ry-zzyl`;

-- 1. 幂等为 alert_rule 补充 alert_level 与 window_seconds 字段
SET @has_rule_level := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'alert_rule' AND COLUMN_NAME = 'alert_level'
);
SET @sql_rule_level := IF(
  @has_rule_level = 0,
  'ALTER TABLE `alert_rule` ADD COLUMN `alert_level` tinyint NOT NULL DEFAULT 1 COMMENT ''预警级别：1一级预警 2二级告警'' AFTER `alert_data_type`',
  'SELECT 1'
);
PREPARE stmt FROM @sql_rule_level;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_rule_win := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'alert_rule' AND COLUMN_NAME = 'window_seconds'
);
SET @sql_rule_win := IF(
  @has_rule_win = 0,
  'ALTER TABLE `alert_rule` ADD COLUMN `window_seconds` int NOT NULL DEFAULT 10 COMMENT ''滑动时间窗口（秒），防误报默认10s'' AFTER `duration`',
  'SELECT 1'
);
PREPARE stmt FROM @sql_rule_win;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. 幂等为 alert_data 补充 alert_level 字段
SET @has_data_level := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'alert_data' AND COLUMN_NAME = 'alert_level'
);
SET @sql_data_level := IF(
  @has_data_level = 0,
  'ALTER TABLE `alert_data` ADD COLUMN `alert_level` tinyint NOT NULL DEFAULT 1 COMMENT ''预警级别：1一级预警 2二级告警'' AFTER `type`',
  'SELECT 1'
);
PREPARE stmt FROM @sql_data_level;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. 幂等写入 16 条《室内空气质量标准》（GB/T 18883—2022）双级阈值规则（先按标志 remark 清理再写入）
DELETE FROM `alert_rule` WHERE `remark` = 'GB/T 18883-2022 预设标准规则';

INSERT INTO `alert_rule`
  (`product_key`, `product_name`, `module_id`, `module_name`, `function_name`, `function_id`,
   `iot_id`, `device_name`, `alert_data_type`, `alert_level`, `alert_rule_name`,
   `operator`, `value`, `duration`, `window_seconds`, `alert_effective_period`, `alert_silent_period`,
   `status`, `create_time`, `update_time`, `create_by`, `remark`)
VALUES
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '环境温度(℃)', 'temp', '-1', '全部设备', 1, 1, '温度高温一级预警', '>', 28, 2, 10, '00:00:00~23:59:59', 10, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '环境温度(℃)', 'temp', '-1', '全部设备', 1, 1, '温度低温一级预警', '<', 16, 2, 10, '00:00:00~23:59:59', 10, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '环境温度(℃)', 'temp', '-1', '全部设备', 1, 2, '温度高温二级告警', '>', 32, 2, 10, '00:00:00~23:59:59', 5,  1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '环境温度(℃)', 'temp', '-1', '全部设备', 1, 2, '温度低温二级告警', '<', 12, 2, 10, '00:00:00~23:59:59', 5,  1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),

  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '相对湿度(%RH)', 'humi', '-1', '全部设备', 1, 1, '高湿一级预警', '>', 70, 2, 10, '00:00:00~23:59:59', 10, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '相对湿度(%RH)', 'humi', '-1', '全部设备', 1, 1, '干燥低湿一级预警', '<', 30, 2, 10, '00:00:00~23:59:59', 10, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '相对湿度(%RH)', 'humi', '-1', '全部设备', 1, 2, '高湿二级告警', '>', 80, 2, 10, '00:00:00~23:59:59', 5,  1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '相对湿度(%RH)', 'humi', '-1', '全部设备', 1, 2, '极干低湿二级告警', '<', 20, 2, 10, '00:00:00~23:59:59', 5,  1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),

  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '细颗粒物 PM2.5(μg/m³)', 'pm25', '-1', '全部设备', 1, 1, 'PM2.5超标一级预警', '>', 50, 2, 10, '00:00:00~23:59:59', 10, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '细颗粒物 PM2.5(μg/m³)', 'pm25', '-1', '全部设备', 1, 2, 'PM2.5严重污染二级告警', '>', 75, 2, 10, '00:00:00~23:59:59', 5, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),

  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '甲醛 HCHO(mg/m³)', 'hcho', '-1', '全部设备', 1, 1, '甲醛浓度一级预警', '>', 0.06, 2, 10, '00:00:00~23:59:59', 10, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '甲醛 HCHO(mg/m³)', 'hcho', '-1', '全部设备', 1, 2, '甲醛超标二级告警', '>', 0.08, 2, 10, '00:00:00~23:59:59', 5, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),

  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '二氧化碳 CO2(ppm)', 'co2', '-1', '全部设备', 1, 1, 'CO2通风不足一级预警', '>', 1000, 2, 10, '00:00:00~23:59:59', 10, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '二氧化碳 CO2(ppm)', 'co2', '-1', '全部设备', 1, 2, 'CO2严重缺氧二级告警', '>', 1500, 2, 10, '00:00:00~23:59:59', 5, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),

  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '环境噪声(dB(A))', 'noise', '-1', '全部设备', 1, 1, '环境噪声超限一级预警', '>', 55, 2, 10, '00:00:00~23:59:59', 10, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则'),
  ('ALL', '全部环境监测终端', 'env', '6类室内环境传感器', '环境噪声(dB(A))', 'noise', '-1', '全部设备', 1, 2, '环境噪声强扰民二级告警', '>', 70, 2, 10, '00:00:00~23:59:59', 5, 1, NOW(), NOW(), 1, 'GB/T 18883-2022 预设标准规则');

-- 4. 幂等注册 Quartz 60s 离线巡检任务与兜底告警任务
DELETE FROM `sys_job` WHERE `invoke_target` IN ('alertJob.checkOfflineDevices', 'alertJob.deviceDataAlertFilter');

INSERT INTO `sys_job`
  (`job_name`, `job_group`, `invoke_target`, `cron_expression`, `misfire_policy`, `concurrent`, `status`, `create_by`, `create_time`, `remark`)
VALUES
  ('环境节点60s离线巡检', 'SYSTEM', 'alertJob.checkOfflineDevices', '0/30 * * * * ?', '3', '1', '0', 'admin', NOW(), '每30秒扫描Redis心跳ZSet，超60s未上报自动标记OFFLINE并触发离线告警'),
  ('环境快照兜底告警巡检', 'SYSTEM', 'alertJob.deviceDataAlertFilter', '0/30 * * * * ?', '3', '1', '1', 'admin', NOW(), '实时上报已毫秒级触发评估，本任务作为Redis快照兜底扫描（默认暂停）');
