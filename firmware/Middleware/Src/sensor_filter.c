#include "sensor_filter.h"
#include <stddef.h>

static uint16_t s_warmup_rem_sec = SENSOR_WARMUP_SEC;

void SensorFilter_Init(SensorFilter_t *f)
{
    if (f == NULL) {
        return;
    }
    for (uint8_t i = 0U; i < FILTER_WINDOW_SIZE; i++) {
        f->win[i] = 0.0f;
    }
    f->head = 0U;
    f->count = 0U;
}

float SensorFilter_Update(SensorFilter_t *f, float sample)
{
    if (f == NULL) {
        return sample;
    }

    f->win[f->head] = sample;
    f->head = (uint8_t)((f->head + 1U) % FILTER_WINDOW_SIZE);
    if (f->count < FILTER_WINDOW_SIZE) {
        f->count++;
    }

    if (f->count <= 2U) {
        float sum = 0.0f;
        for (uint8_t i = 0U; i < f->count; i++) {
            sum += f->win[i];
        }
        return sum / (float)f->count;
    }

    /* 拷贝窗口做插入排序，剔除 1 个最大值和 1 个最小值后求均值 */
    float sorted[FILTER_WINDOW_SIZE];
    for (uint8_t i = 0U; i < f->count; i++) {
        sorted[i] = f->win[i];
    }
    for (uint8_t i = 1U; i < f->count; i++) {
        float key = sorted[i];
        int8_t j = (int8_t)(i - 1U);
        while (j >= 0 && sorted[j] > key) {
            sorted[j + 1] = sorted[j];
            j--;
        }
        sorted[j + 1] = key;
    }

    float sum = 0.0f;
    for (uint8_t i = 1U; i < (uint8_t)(f->count - 1U); i++) {
        sum += sorted[i];
    }
    return sum / (float)(f->count - 2U);
}

float SensorFilter_GetLast(const SensorFilter_t *f)
{
    if (f == NULL || f->count == 0U) {
        return 0.0f;
    }
    uint8_t last_idx = (f->head == 0U) ? (uint8_t)(FILTER_WINDOW_SIZE - 1U) : (uint8_t)(f->head - 1U);
    return f->win[last_idx];
}

void Warmup_Init(uint16_t warmup_sec)
{
    s_warmup_rem_sec = warmup_sec;
}

void Warmup_Tick1s(void)
{
    if (s_warmup_rem_sec > 0U) {
        s_warmup_rem_sec--;
    }
}

bool Warmup_IsActive(void)
{
    return s_warmup_rem_sec > 0U;
}

uint16_t Warmup_RemainingSec(void)
{
    return s_warmup_rem_sec;
}
