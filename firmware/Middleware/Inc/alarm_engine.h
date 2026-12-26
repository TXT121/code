#ifndef ALARM_ENGINE_H
#define ALARM_ENGINE_H

#include "app_types.h"
#include <stdbool.h>
#include <stdint.h>

void AlarmEngine_InitDefault(void);
bool AlarmEngine_LoadFromFlash(void);
bool AlarmEngine_SaveToFlash(void);

/**
 * @brief 1s 周期执行双级阈值 + 10s 持续时间窗防误报状态机评估
 */
AlarmLevel_t AlarmEngine_Evaluate1s(const EnvSample_t *sample, bool warmup_active);

void         AlarmEngine_Mute(void);
bool         AlarmEngine_IsMuted(void);
AlarmLevel_t AlarmEngine_GetOverallLevel(void);
AlarmLevel_t AlarmEngine_GetParamLevel(EnvParamId_t id);
uint16_t     AlarmEngine_GetBreachSec(EnvParamId_t id);

ThresholdConfig_t *AlarmEngine_GetConfigMut(void);
const ThresholdConfig_t *AlarmEngine_GetConfig(void);

bool AlarmEngine_UpdateSingleParam(const char *function_id,
                                   bool has_warn_min, float warn_min,
                                   bool has_warn_max, float warn_max,
                                   bool has_alarm_min, float alarm_min,
                                   bool has_alarm_max, float alarm_max);

#endif /* ALARM_ENGINE_H */
