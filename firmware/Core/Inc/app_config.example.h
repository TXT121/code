#ifndef APP_CONFIG_H
#define APP_CONFIG_H

/**
 * @file    app_config.example.h
 * @brief   固件全局配置模板（复制为 app_config.h 后填入真实凭据，app_config.h 已被 .gitignore 忽略）
 */

/* ============================================================================
 * 1. 通信方案一键切换（方案 A: HTTP 直连 / 方案 B: OneNET MQTT 中转）
 * ==========================================================================*/
#define COMM_MODE_HTTP_DIRECT   1
#define COMM_MODE_ONENET_MQTT   2

/* 默认采用方案 B（OneNET Studio MQTT 云端）；改为 COMM_MODE_HTTP_DIRECT 即可一键切回方案 A（局域网直连） */
#ifndef APP_COMM_MODE
#define APP_COMM_MODE           COMM_MODE_ONENET_MQTT
#endif

/* ============================================================================
 * 2. Wi-Fi 与设备身份配置（需与后端 device 表 / OneNET 控制台一致）
 * ==========================================================================*/
#define APP_WIFI_SSID           "YOUR_WIFI_SSID"
#define APP_WIFI_PASSWORD       "YOUR_WIFI_PASSWORD"
#define APP_WIFI_ALT_SSID       "YOUR_BACKUP_WIFI_SSID"
#define APP_WIFI_ALT_PASSWORD   "YOUR_BACKUP_WIFI_PASSWORD"

#define APP_IOT_ID              "onenet-a302-001"
#define APP_DEVICE_NAME         "ENV-STM32-A302"
#define APP_PRODUCT_KEY         "ONENET_ENV_STM32_V1"

/* ============================================================================
 * 3. 方案 B：OneNET Studio MQTT 接入参数（mqtts.heclouds.com:1883）
 * ==========================================================================*/
#define ONENET_MQTT_HOST        "mqtts.heclouds.com"
#define ONENET_MQTT_PORT        1883U
#define ONENET_PRODUCT_ID       "YOUR_ONENET_PRODUCT_ID"
/* 使用 OneNET 官方 Token 生成工具按 HMAC-SHA1 生成设备级 Token */
#define ONENET_AUTH_TOKEN       "YOUR_ONENET_AUTH_TOKEN"
#define ONENET_KEEPALIVE_SEC    60U

/* ============================================================================
 * 4. 方案 A：ESP8266 局域网/公网 HTTP 直连后端参数
 * ==========================================================================*/
#define BACKEND_HTTP_HOST       "YOUR_BACKEND_HOST_IP"
#define BACKEND_HTTP_ALT_HOST   "YOUR_BACKUP_BACKEND_HOST_IP"
#define BACKEND_HTTP_PORT       8080U
#define BACKEND_HTTP_PATH       "/iot/onenet/notify"

/* ============================================================================
 * 5. 采样、防误报、断网缓存与系统时间参数
 * ==========================================================================*/
#define APP_FW_VERSION          "V1.0.0"

#define SENSOR_WARMUP_SEC           180U    /* 甲醛/CO2 上电预热 180s */
#define DEFAULT_REPORT_INTERVAL_SEC 5U      /* 默认上报周期 5s */
#define DEFAULT_ALARM_DURATION_SEC  10U     /* 连续越限防误报时间窗 10s */
#define FILTER_WINDOW_SIZE          3U      /* 3 点中值滤波窗口（兼顾去毛刺与 1~2s 快响应） */

#define FLASH_BACKFILL_BATCH_SIZE   5U      /* 单轮空闲窗口最多补传 5 条 */
#define FLASH_QUEUE_SECTOR_COUNT    128U    /* 前 128 个 4KB 扇区 = 512KB = 16384 条 */
#define FLASH_CONFIG_SECTOR_INDEX   128U    /* 第 128 号扇区 (0x080000) 存阈值配置 */

#define WIFI_CONNECT_TIMEOUT_MS     10000U
#define MQTT_CMD_TIMEOUT_MS         8000U
#define HTTP_CMD_TIMEOUT_MS         6000U
#define COMM_RECONNECT_BACKOFF_MS   5000U
#define SNTP_SYNC_TIMEOUT_MS        8000U

/* ============================================================================
 * 6. 模拟传感器校准常量（ZE08-CH2O & MAX9814）
 * ==========================================================================*/
#define ADC_RESOLUTION_MAX      4095.0f
#define ADC_DMA_PAIR_SAMPLES    32U

/* ZE08-CH2O DAC: 0.4V~2.0V 对应 0~5.0ppm（炜盛标准版），1ppm ≈ 1.34 mg/m3 (@20C) */
#define ZE08_VREF_V             3.27f
#define ZE08_ZERO_V             0.460f
#define ZE08_SPAN_V             1.6f
#define ZE08_MAX_PPM            5.0f
#define ZE08_PPM_TO_MGM3        1.34f
#define HCHO_TEMP_COMP_COEFF    0.005f  /* 温度漂移简易补偿系数 (每偏离 20C 修正 0.5%) */

/* MAX9814 (GAIN=VDD 40dB): 输出含 ~1.25V 直流偏置 */
#define MAX9814_DC_BIAS_V       1.25f
#define NOISE_REF_V_RMS         0.00631f
#define NOISE_CAL_OFFSET_DB     37.5f

/* ============================================================================
 * 7. 默认双级阈值（严格对齐 GB/T 18883-2022 与 EnvThingModelConstants.java）
 * ==========================================================================*/
#define DEF_TEMP_WARN_MIN       16.0f
#define DEF_TEMP_WARN_MAX       28.0f
#define DEF_TEMP_ALARM_MIN      12.0f
#define DEF_TEMP_ALARM_MAX      32.0f

#define DEF_HUMI_WARN_MIN       30.0f
#define DEF_HUMI_WARN_MAX       70.0f
#define DEF_HUMI_ALARM_MIN      20.0f
#define DEF_HUMI_ALARM_MAX      80.0f

#define DEF_PM25_WARN_MAX       50.0f
#define DEF_PM25_ALARM_MAX      75.0f

#define DEF_HCHO_WARN_MAX       0.060f
#define DEF_HCHO_ALARM_MAX      0.080f

#define DEF_CO2_WARN_MAX        1000.0f
#define DEF_CO2_ALARM_MAX       1500.0f

#define DEF_NOISE_WARN_MAX      55.0f
#define DEF_NOISE_ALARM_MAX     70.0f

#endif /* APP_CONFIG_H */
