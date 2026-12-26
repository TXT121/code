#ifndef APP_TYPES_H
#define APP_TYPES_H

#include <stdint.h>
#include <stdbool.h>

/**
 * @brief 6 类环境物模型参数索引（严格对应 OneNET functionId）
 */
typedef enum {
    ENV_PARAM_TEMP  = 0,    /* temp  (℃) */
    ENV_PARAM_HUMI  = 1,    /* humi  (%RH) */
    ENV_PARAM_PM25  = 2,    /* pm25  (ug/m3) */
    ENV_PARAM_HCHO  = 3,    /* hcho  (mg/m3) */
    ENV_PARAM_CO2   = 4,    /* co2   (ppm) */
    ENV_PARAM_NOISE = 5,    /* noise (dB(A)) */
    ENV_PARAM_COUNT = 6
} EnvParamId_t;

/**
 * @brief 本地双级报警状态
 */
typedef enum {
    ALARM_LEVEL_NONE = 0,   /* 正常 */
    ALARM_LEVEL_L1   = 1,   /* 一级预警（黄灯慢闪） */
    ALARM_LEVEL_L2   = 2    /* 二级告警（红灯快闪 + 蜂鸣器） */
} AlarmLevel_t;

/**
 * @brief 单帧环境采样快照（含 6 路滤波后数值、有效掩码、Unix 秒时间戳）
 */
typedef struct {
    float    values[ENV_PARAM_COUNT];
    uint8_t  valid_mask;    /* bit0..bit5 对应 ENV_PARAM_TEMP..NOISE */
    uint32_t timestamp_sec; /* Unix 秒级时间戳（未校时则使用开机运行相对秒） */
    uint8_t  warmup_active; /* 1=处于 180s 预热期内 */
    uint8_t  alarm_level;   /* 整机最高确认告警级别 */
} EnvSample_t;

/**
 * @brief 单参数双级阈值描述
 */
typedef struct {
    uint8_t has_min;        /* 1=启用下限检查（温湿度），0=仅检查上限 */
    float   warn_min;
    float   warn_max;
    float   alarm_min;
    float   alarm_max;
} ParamThreshold_t;

/**
 * @brief 全局阈值与控制配置（支持 Flash 掉电保存及 OneNET 下行动态更新）
 */
typedef struct {
    ParamThreshold_t params[ENV_PARAM_COUNT];
    uint16_t         report_interval_sec;
    uint16_t         duration_sec;      /* 连续越限防误报时间窗（默认 10s） */
    uint8_t          buzzer_enabled;    /* 1=允许蜂鸣器联动 */
} ThresholdConfig_t;

/**
 * @brief 通信状态机枚举
 */
typedef enum {
    COMM_STATE_INIT = 0,
    COMM_STATE_WIFI_CONNECTING,
    COMM_STATE_SNTP_SYNCING,
    COMM_STATE_CLOUD_CONNECTING,
    COMM_STATE_ONLINE,
    COMM_STATE_OFFLINE_BACKOFF
} CommState_t;

/**
 * @brief ST7735 UI 页面枚举
 */
typedef enum {
    UI_PAGE_REALTIME  = 0,  /* 实时 6 参数监控与报警横幅 */
    UI_PAGE_THRESHOLD = 1,  /* 本地阈值查看与加减调参 */
    UI_PAGE_SYSTEM    = 2,  /* 通信状态、Flash 队列、包统计 */
    UI_PAGE_COUNT     = 3
} UiPage_t;

/**
 * @brief 系统运行统计与通信状态快照（供 UI 展示）
 */
typedef struct {
    CommState_t comm_state;
    uint8_t     wifi_connected;
    uint8_t     cloud_connected;
    uint8_t     rtc_synced;
    uint8_t     warmup_active;
    uint16_t    warmup_rem_sec;
    uint32_t    uptime_sec;
    uint32_t    unix_sec;
    uint32_t    flash_pending;
    uint32_t    tx_packets;
    uint32_t    tx_ok_packets;
    uint32_t    tx_fail_packets;
    uint32_t    rx_cmd_count;
} SystemStatus_t;

#endif /* APP_TYPES_H */
