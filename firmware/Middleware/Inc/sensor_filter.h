#ifndef SENSOR_FILTER_H
#define SENSOR_FILTER_H

#include "app_config.h"
#include "app_types.h"
#include <stdbool.h>
#include <stdint.h>

typedef struct {
    float   win[FILTER_WINDOW_SIZE];
    uint8_t head;
    uint8_t count;
} SensorFilter_t;

void  SensorFilter_Init(SensorFilter_t *f);
float SensorFilter_Update(SensorFilter_t *f, float sample);
float SensorFilter_GetLast(const SensorFilter_t *f);

/* 开机 180s 预热状态管理（用于屏蔽 ZE08-CH2O 与 MH-Z19C 初期化学极化虚高） */
void     Warmup_Init(uint16_t warmup_sec);
void     Warmup_Tick1s(void);
bool     Warmup_IsActive(void);
uint16_t Warmup_RemainingSec(void);

#endif /* SENSOR_FILTER_H */
