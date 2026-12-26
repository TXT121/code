#include "alarm_engine.h"
#include "app_config.h"
#include "flash_ring_queue.h"
#include "w25q64.h"
#include <string.h>

#define CONFIG_FLASH_MAGIC  0x5A5A1234UL

#pragma pack(push, 1)
typedef struct {
    uint32_t          magic;
    ThresholdConfig_t cfg;
    uint16_t          crc16;
} FlashStoredConfig_t;
#pragma pack(pop)

static ThresholdConfig_t s_cfg;
static uint16_t          s_l1_breach_sec[ENV_PARAM_COUNT];
static uint16_t          s_l2_breach_sec[ENV_PARAM_COUNT];
static AlarmLevel_t      s_confirmed_level[ENV_PARAM_COUNT];
static AlarmLevel_t      s_overall_level = ALARM_LEVEL_NONE;
static bool              s_muted = false;

static AlarmLevel_t eval_instant_level(const ParamThreshold_t *th, float val)
{
    if ((th->has_min && val < th->alarm_min) || val > th->alarm_max) {
        return ALARM_LEVEL_L2;
    }
    if ((th->has_min && val < th->warn_min) || val > th->warn_max) {
        return ALARM_LEVEL_L1;
    }
    return ALARM_LEVEL_NONE;
}

void AlarmEngine_InitDefault(void)
{
    memset(&s_cfg, 0, sizeof(s_cfg));

    s_cfg.params[ENV_PARAM_TEMP] = (ParamThreshold_t){
        1U, DEF_TEMP_WARN_MIN, DEF_TEMP_WARN_MAX, DEF_TEMP_ALARM_MIN, DEF_TEMP_ALARM_MAX
    };
    s_cfg.params[ENV_PARAM_HUMI] = (ParamThreshold_t){
        1U, DEF_HUMI_WARN_MIN, DEF_HUMI_WARN_MAX, DEF_HUMI_ALARM_MIN, DEF_HUMI_ALARM_MAX
    };
    s_cfg.params[ENV_PARAM_PM25] = (ParamThreshold_t){
        0U, 0.0f, DEF_PM25_WARN_MAX, 0.0f, DEF_PM25_ALARM_MAX
    };
    s_cfg.params[ENV_PARAM_HCHO] = (ParamThreshold_t){
        0U, 0.0f, DEF_HCHO_WARN_MAX, 0.0f, DEF_HCHO_ALARM_MAX
    };
    s_cfg.params[ENV_PARAM_CO2] = (ParamThreshold_t){
        0U, 0.0f, DEF_CO2_WARN_MAX, 0.0f, DEF_CO2_ALARM_MAX
    };
    s_cfg.params[ENV_PARAM_NOISE] = (ParamThreshold_t){
        0U, 0.0f, DEF_NOISE_WARN_MAX, 0.0f, DEF_NOISE_ALARM_MAX
    };

    s_cfg.report_interval_sec = DEFAULT_REPORT_INTERVAL_SEC;
    s_cfg.duration_sec        = DEFAULT_ALARM_DURATION_SEC;
    s_cfg.buzzer_enabled      = 1U;

    memset(s_l1_breach_sec, 0, sizeof(s_l1_breach_sec));
    memset(s_l2_breach_sec, 0, sizeof(s_l2_breach_sec));
    memset(s_confirmed_level, 0, sizeof(s_confirmed_level));
    s_overall_level = ALARM_LEVEL_NONE;
    s_muted = false;
}

bool AlarmEngine_LoadFromFlash(void)
{
    if (!W25Q64_Init()) {
        return false;
    }
    FlashStoredConfig_t stored;
    uint32_t addr = (uint32_t)FLASH_CONFIG_SECTOR_INDEX * FLASH_SECTOR_BYTES;
    if (!W25Q64_Read(addr, (uint8_t *)&stored, sizeof(stored))) {
        return false;
    }
    if (stored.magic != CONFIG_FLASH_MAGIC) {
        return false;
    }
    uint16_t crc = FlashQueue_CalcCRC16((const uint8_t *)&stored, offsetof(FlashStoredConfig_t, crc16));
    if (crc != stored.crc16) {
        return false;
    }
    if (stored.cfg.duration_sec == 0U || stored.cfg.report_interval_sec == 0U) {
        return false;
    }
    s_cfg = stored.cfg;
    return true;
}

bool AlarmEngine_SaveToFlash(void)
{
    if (!W25Q64_Init()) {
        return false;
    }
    uint32_t addr = (uint32_t)FLASH_CONFIG_SECTOR_INDEX * FLASH_SECTOR_BYTES;
    if (!W25Q64_EraseSector(addr)) {
        return false;
    }
    FlashStoredConfig_t stored;
    stored.magic = CONFIG_FLASH_MAGIC;
    stored.cfg   = s_cfg;
    stored.crc16 = FlashQueue_CalcCRC16((const uint8_t *)&stored, offsetof(FlashStoredConfig_t, crc16));
    return W25Q64_Write(addr, (const uint8_t *)&stored, sizeof(stored));
}

AlarmLevel_t AlarmEngine_Evaluate1s(const EnvSample_t *sample, bool warmup_active)
{
    if (sample == NULL) {
        return s_overall_level;
    }

    uint16_t win_sec = (s_cfg.duration_sec > 0U) ? s_cfg.duration_sec : 1U;
    AlarmLevel_t prev_overall = s_overall_level;
    AlarmLevel_t max_level = ALARM_LEVEL_NONE;

    for (uint8_t i = 0U; i < ENV_PARAM_COUNT; i++) {
        if ((sample->valid_mask & (1U << i)) == 0U) {
            continue;
        }
        /* 上电预热 180s 内屏蔽甲醛与 CO2 越限判定，消除刚通电化学极化误报 */
        if (warmup_active && (i == ENV_PARAM_HCHO || i == ENV_PARAM_CO2)) {
            s_l1_breach_sec[i] = 0U;
            s_l2_breach_sec[i] = 0U;
            s_confirmed_level[i] = ALARM_LEVEL_NONE;
            continue;
        }

        AlarmLevel_t inst = eval_instant_level(&s_cfg.params[i], sample->values[i]);
        if (inst == ALARM_LEVEL_L2) {
            if (s_l2_breach_sec[i] < 0xFFFFU) {
                s_l2_breach_sec[i]++;
            }
            if (s_l1_breach_sec[i] < 0xFFFFU) {
                s_l1_breach_sec[i]++;
            }
        } else if (inst == ALARM_LEVEL_L1) {
            s_l2_breach_sec[i] = 0U;
            if (s_l1_breach_sec[i] < 0xFFFFU) {
                s_l1_breach_sec[i]++;
            }
        } else {
            /* 一旦回落正常，立刻清零连续计数，彻底过滤单点毛刺 */
            s_l1_breach_sec[i] = 0U;
            s_l2_breach_sec[i] = 0U;
        }

        if (s_l2_breach_sec[i] >= win_sec) {
            s_confirmed_level[i] = ALARM_LEVEL_L2;
        } else if (s_l1_breach_sec[i] >= win_sec) {
            s_confirmed_level[i] = ALARM_LEVEL_L1;
        } else {
            s_confirmed_level[i] = ALARM_LEVEL_NONE;
        }

        if (s_confirmed_level[i] > max_level) {
            max_level = s_confirmed_level[i];
        }
    }

    s_overall_level = max_level;

    /* 恢复正常或由一级升级为二级告警时自动解除手动消音 */
    if (s_overall_level == ALARM_LEVEL_NONE ||
        (prev_overall < ALARM_LEVEL_L2 && s_overall_level == ALARM_LEVEL_L2)) {
        s_muted = false;
    }

    return s_overall_level;
}

void AlarmEngine_Mute(void)
{
    if (s_overall_level != ALARM_LEVEL_NONE) {
        s_muted = true;
    }
}

bool AlarmEngine_IsMuted(void)
{
    return s_muted;
}

AlarmLevel_t AlarmEngine_GetOverallLevel(void)
{
    return s_overall_level;
}

AlarmLevel_t AlarmEngine_GetParamLevel(EnvParamId_t id)
{
    if (id >= ENV_PARAM_COUNT) {
        return ALARM_LEVEL_NONE;
    }
    return s_confirmed_level[id];
}

uint16_t AlarmEngine_GetBreachSec(EnvParamId_t id)
{
    if (id >= ENV_PARAM_COUNT) {
        return 0U;
    }
    return s_l1_breach_sec[id];
}

ThresholdConfig_t *AlarmEngine_GetConfigMut(void)
{
    return &s_cfg;
}

const ThresholdConfig_t *AlarmEngine_GetConfig(void)
{
    return &s_cfg;
}

bool AlarmEngine_UpdateSingleParam(const char *function_id,
                                   bool has_warn_min, float warn_min,
                                   bool has_warn_max, float warn_max,
                                   bool has_alarm_min, float alarm_min,
                                   bool has_alarm_max, float alarm_max)
{
    static const char *const k_names[ENV_PARAM_COUNT] = {
        "temp", "humi", "pm25", "hcho", "co2", "noise"
    };
    if (function_id == NULL) {
        return false;
    }
    for (uint8_t i = 0U; i < ENV_PARAM_COUNT; i++) {
        if (strcmp(function_id, k_names[i]) == 0) {
            if (has_warn_min && s_cfg.params[i].has_min) {
                s_cfg.params[i].warn_min = warn_min;
            }
            if (has_warn_max) {
                s_cfg.params[i].warn_max = warn_max;
            }
            if (has_alarm_min && s_cfg.params[i].has_min) {
                s_cfg.params[i].alarm_min = alarm_min;
            }
            if (has_alarm_max) {
                s_cfg.params[i].alarm_max = alarm_max;
            }
            return true;
        }
    }
    return false;
}
