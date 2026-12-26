-- =============================================================================
-- 阶段 2：补全环境监测业务表结构、OneNET 设备扩展字段及初始化点位/设备/遥测种子数据
-- 执行库：ry-zzyl（兼容重复执行）
-- =============================================================================

USE `ry-zzyl`;

-- 1. 设备台账表（集成 OneNET 产品/鉴权/在线状态/上报周期字段）
CREATE TABLE IF NOT EXISTS `device` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `iot_id` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '物联网设备ID',
  `binding_location` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '绑定位置（room.id 或 floor.id）',
  `location_type` int DEFAULT NULL COMMENT '位置类型 0：移动节点 1：固定点位',
  `physical_location_type` int DEFAULT NULL COMMENT '物理位置类型 0楼栋 1房间',
  `device_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `nickname` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注名称',
  `product_key` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'OneNET 产品ID / ProductKey',
  `product_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '产品名称',
  `device_description` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '绑定点位描述',
  `have_entrance_guard` int NOT NULL DEFAULT '0' COMMENT '保留兼容字段',
  `auth_info` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'OneNET 设备密钥/鉴权Token',
  `status` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ONLINE' COMMENT '在线状态：ONLINE/OFFLINE/UNACTIVE',
  `protocol` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'MQTT' COMMENT '接入协议：MQTT/HTTP',
  `report_interval` int NOT NULL DEFAULT '5' COMMENT '上报周期（秒）',
  `last_online_time` datetime DEFAULT NULL COMMENT '最后心跳时间',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `create_by` bigint DEFAULT NULL COMMENT '创建人id',
  `update_by` bigint DEFAULT NULL COMMENT '更新人id',
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_device_name` (`device_name`) USING BTREE,
  KEY `idx_iot_id` (`iot_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci ROW_FORMAT=DYNAMIC COMMENT='环境监测设备台账';

-- 2. 设备采集历史数据表（增加联合索引 idx_iot_func_time 优化历史曲线查询）
CREATE TABLE IF NOT EXISTS `device_data` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `device_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `iot_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备ID',
  `nickname` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注名称',
  `product_key` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '所属产品ID',
  `product_name` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '产品名称',
  `function_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '物模型参数标识(temp/humi/pm25/hcho/co2/noise)',
  `access_location` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '接入位置',
  `location_type` int DEFAULT NULL COMMENT '位置类型 0：移动 1：固定',
  `physical_location_type` int DEFAULT NULL COMMENT '物理位置类型 0楼栋 1房间',
  `device_description` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '位置备注',
  `data_value` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '采集数值',
  `alarm_time` datetime DEFAULT NULL COMMENT '数据上报时间',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `create_by` bigint DEFAULT NULL COMMENT '创建人id',
  `update_by` bigint DEFAULT NULL COMMENT '更新人id',
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_iot_id_product_key` (`iot_id`,`product_key`(100)),
  KEY `idx_iot_func_time` (`iot_id`,`function_id`,`alarm_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci ROW_FORMAT=DYNAMIC COMMENT='环境传感器采集数据表';

-- 3. 补全阶段 4~5 所需骨架表（报警规则、报警数据、AI环境诊断、小程序端用户）
CREATE TABLE IF NOT EXISTS `alert_rule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_key` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '所属产品ID',
  `product_name` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '产品名称',
  `module_id` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '模块key',
  `module_name` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '模块名称',
  `function_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '功能名称',
  `function_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '功能标识',
  `iot_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '物联网设备id',
  `device_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `alert_data_type` int DEFAULT NULL COMMENT '报警数据类型',
  `alert_rule_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '告警规则名称',
  `operator` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '运算符',
  `value` float DEFAULT NULL COMMENT '阈值',
  `duration` int DEFAULT NULL COMMENT '持续周期',
  `alert_effective_period` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '报警生效时段',
  `alert_silent_period` int DEFAULT NULL COMMENT '报警沉默周期',
  `status` int DEFAULT NULL COMMENT '0 禁用 1启用',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `create_by` bigint DEFAULT NULL COMMENT '创建人id',
  `update_by` bigint DEFAULT NULL COMMENT '更新人id',
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci ROW_FORMAT=DYNAMIC;

CREATE TABLE IF NOT EXISTS `alert_data` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `iot_id` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '物联网设备id',
  `device_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '设备名称',
  `nickname` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '设备备注名称',
  `product_key` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '所属产品key',
  `product_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '产品名称',
  `function_id` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '功能标识符',
  `access_location` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '接入位置',
  `location_type` int DEFAULT NULL COMMENT '位置类型 0：移动 1：固定',
  `physical_location_type` int DEFAULT NULL COMMENT '物理位置类型 0楼栋 1房间',
  `device_description` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '位置备注',
  `data_value` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '数据值',
  `alert_rule_id` bigint NOT NULL COMMENT '报警规则id',
  `alert_reason` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '报警原因',
  `processing_result` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '处理结果',
  `processor_id` bigint DEFAULT NULL COMMENT '处理人id',
  `processor_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '处理人名称',
  `processing_time` datetime DEFAULT NULL COMMENT '处理时间',
  `type` int NOT NULL COMMENT '报警数据类型',
  `status` int NOT NULL COMMENT '状态，0：待处理，1：已处理',
  `user_id` bigint DEFAULT '0' COMMENT '接收人id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `create_by` bigint DEFAULT NULL COMMENT '创建人id',
  `update_by` bigint DEFAULT NULL COMMENT '更新人id',
  `remark` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci ROW_FORMAT=DYNAMIC COMMENT='报警数据';

CREATE TABLE IF NOT EXISTS `health_assessment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `elder_name` varchar(255) DEFAULT NULL COMMENT '点位名称',
  `id_card` varchar(255) DEFAULT NULL COMMENT '点位编号',
  `birth_date` datetime DEFAULT NULL,
  `age` int DEFAULT NULL,
  `gender` int DEFAULT NULL,
  `health_score` varchar(255) DEFAULT NULL COMMENT '环境评分',
  `risk_level` varchar(255) DEFAULT NULL COMMENT '风险等级',
  `suggestion_for_admission` int DEFAULT NULL,
  `nursing_level_name` varchar(255) DEFAULT NULL,
  `admission_status` int DEFAULT NULL,
  `total_check_date` varchar(64) DEFAULT NULL,
  `physical_exam_institution` varchar(255) DEFAULT NULL,
  `physical_report_url` varchar(255) DEFAULT NULL,
  `assessment_time` datetime DEFAULT NULL COMMENT '诊断时间',
  `report_summary` text COMMENT '诊断总结',
  `disease_risk` text,
  `abnormal_analysis` text,
  `system_score` varchar(255) DEFAULT NULL,
  `create_by` varchar(255) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(255) DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `remark` text,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI环境诊断记录表';

CREATE TABLE IF NOT EXISTS `family_member` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '手机号',
  `name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '名称',
  `avatar` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '头像',
  `open_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'OpenID',
  `gender` int DEFAULT NULL,
  `create_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `create_by` bigint DEFAULT NULL,
  `update_by` bigint DEFAULT NULL,
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL,
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci ROW_FORMAT=DYNAMIC COMMENT='小程序端管理员';

-- 4. 清理旧养老示例楼层/房间，写入室内环境监测点位种子数据
DELETE FROM `device_data`;
DELETE FROM `device`;
DELETE FROM `room`;
DELETE FROM `floor`;

INSERT INTO `floor` (`id`, `name`, `code`, `create_time`, `create_by`, `remark`) VALUES
(1, '学生公寓A栋', 1, NOW(), 1, '宿舍场景重点监测温湿度、CO2与夜间噪声'),
(2, '实训实验B栋', 2, NOW(), 1, '实训机房与嵌入式实验室重点监测温湿度、PM2.5与CO2'),
(3, '综合教学C栋', 3, NOW(), 1, '阶梯教室与教研室人员密集区重点监测CO2与噪声'),
(4, '创新科研D栋', 4, NOW(), 1, '新装修科研工位重点监测甲醛(HCHO)与空气质量');

INSERT INTO `room` (`id`, `code`, `sort`, `type_name`, `floor_id`, `create_time`, `is_deleted`, `create_by`, `remark`) VALUES
(101, 'A302', 1, '宿舍', 1, NOW(), 0, 1, '4人标准学生宿舍（南向通风）'),
(102, 'A305', 2, '宿舍', 1, NOW(), 0, 1, '4人标准学生宿舍（北向）'),
(201, 'B204', 1, '机房', 2, NOW(), 0, 1, '嵌入式与物联网实训机房（45工位）'),
(202, 'B301', 2, '实验室', 2, NOW(), 0, 1, '传感器标定与焊接实验室'),
(301, 'C101', 1, '教室', 3, NOW(), 0, 1, '多媒体阶梯教室（120座）'),
(302, 'C205', 2, '办公室', 3, NOW(), 0, 1, '物联网教研室办公室'),
(401, 'D405', 1, '实验室', 4, NOW(), 0, 1, '新装修创新实验室（重点监控甲醛）');

-- 5. 预置 4 台 OneNET STM32 环境监测终端台账
INSERT INTO `device` (`id`, `iot_id`, `binding_location`, `location_type`, `physical_location_type`, `device_name`, `nickname`, `product_key`, `product_name`, `device_description`, `have_entrance_guard`, `auth_info`, `status`, `protocol`, `report_interval`, `last_online_time`, `create_time`, `create_by`, `remark`) VALUES
(1, 'onenet-a302-001', '101', 1, 1, 'ENV-STM32-A302', 'A302宿舍主监测节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', '学生公寓A栋 / A302', 0, 'token_a302_stm32_01', 'ONLINE', 'MQTT', 5, NOW(), NOW(), 1, 'STM32F103C8T6 + ESP8266 宿舍节点'),
(2, 'onenet-b204-002', '201', 1, 1, 'ENV-STM32-B204', 'B204机房核心节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', '实训实验B栋 / B204', 0, 'token_b204_stm32_02', 'ONLINE', 'MQTT', 5, NOW(), NOW(), 1, '实训机房温度/CO2/噪声监测节点'),
(3, 'onenet-c101-003', '301', 1, 1, 'ENV-STM32-C101', 'C101阶梯教室节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', '综合教学C栋 / C101', 0, 'token_c101_stm32_03', 'ONLINE', 'MQTT', 5, NOW(), NOW(), 1, '阶梯教室二氧化碳密集监控节点'),
(4, 'onenet-d405-004', '401', 1, 1, 'ENV-STM32-D405', 'D405实验室甲醛节点', 'ONENET_ENV_AIR_PRO', '实验室高精度甲醛/CO2监测节点', '创新科研D栋 / D405', 0, 'token_d405_stm32_04', 'ONLINE', 'MQTT', 5, NOW(), NOW(), 1, '新装修实验室甲醛专项监测节点');

-- 6. 写入初始 6 类环境传感器遥测样本（用于设备详情实时状态与历史数据页验证）
INSERT INTO `device_data` (`device_name`, `iot_id`, `nickname`, `product_key`, `product_name`, `function_id`, `access_location`, `location_type`, `physical_location_type`, `device_description`, `data_value`, `alarm_time`, `create_time`, `create_by`) VALUES
('ENV-STM32-A302', 'onenet-a302-001', 'A302宿舍主监测节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'temp', '学生公寓A栋 / A302', 1, 1, '学生公寓A栋 / A302', '24.3', NOW(), NOW(), 1),
('ENV-STM32-A302', 'onenet-a302-001', 'A302宿舍主监测节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'humi', '学生公寓A栋 / A302', 1, 1, '学生公寓A栋 / A302', '52.4', NOW(), NOW(), 1),
('ENV-STM32-A302', 'onenet-a302-001', 'A302宿舍主监测节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'pm25', '学生公寓A栋 / A302', 1, 1, '学生公寓A栋 / A302', '28', NOW(), NOW(), 1),
('ENV-STM32-A302', 'onenet-a302-001', 'A302宿舍主监测节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'hcho', '学生公寓A栋 / A302', 1, 1, '学生公寓A栋 / A302', '0.034', NOW(), NOW(), 1),
('ENV-STM32-A302', 'onenet-a302-001', 'A302宿舍主监测节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'co2', '学生公寓A栋 / A302', 1, 1, '学生公寓A栋 / A302', '860', NOW(), NOW(), 1),
('ENV-STM32-A302', 'onenet-a302-001', 'A302宿舍主监测节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'noise', '学生公寓A栋 / A302', 1, 1, '学生公寓A栋 / A302', '44.5', NOW(), NOW(), 1),
('ENV-STM32-B204', 'onenet-b204-002', 'B204机房核心节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'temp', '实训实验B栋 / B204', 1, 1, '实训实验B栋 / B204', '28.8', NOW(), NOW(), 1),
('ENV-STM32-B204', 'onenet-b204-002', 'B204机房核心节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'humi', '实训实验B栋 / B204', 1, 1, '实训实验B栋 / B204', '44.2', NOW(), NOW(), 1),
('ENV-STM32-B204', 'onenet-b204-002', 'B204机房核心节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'pm25', '实训实验B栋 / B204', 1, 1, '实训实验B栋 / B204', '41', NOW(), NOW(), 1),
('ENV-STM32-B204', 'onenet-b204-002', 'B204机房核心节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'hcho', '实训实验B栋 / B204', 1, 1, '实训实验B栋 / B204', '0.048', NOW(), NOW(), 1),
('ENV-STM32-B204', 'onenet-b204-002', 'B204机房核心节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'co2', '实训实验B栋 / B204', 1, 1, '实训实验B栋 / B204', '1240', NOW(), NOW(), 1),
('ENV-STM32-B204', 'onenet-b204-002', 'B204机房核心节点', 'ONENET_ENV_STM32_V1', 'STM32 六参数室内环境监测终端', 'noise', '实训实验B栋 / B204', 1, 1, '实训实验B栋 / B204', '57.6', NOW(), NOW(), 1);
