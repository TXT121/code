#include "adc_sensors.h"
#include <math.h>
#include <stddef.h>

static uint16_t s_adc_dma_buf[ADC_DMA_PAIR_SAMPLES * 2U];

bool ADC_Sensors_StartDMA(void)
{
    if (HAL_ADCEx_Calibration_Start(&hadc1) != HAL_OK) {
        return false;
    }
    return HAL_ADC_Start_DMA(&hadc1, (uint32_t *)s_adc_dma_buf, ADC_DMA_PAIR_SAMPLES * 2U) == HAL_OK;
}

float ADC_CalcHchoMgM3(uint16_t avg_adc, float temp_c)
{
    float voltage = ((float)avg_adc / ADC_RESOLUTION_MAX) * ZE08_VREF_V;
    float ppm = (voltage - ZE08_ZERO_V) / ZE08_SPAN_V * ZE08_MAX_PPM;
    if (ppm < 0.0f) {
        ppm = 0.0f;
    } else if (ppm > ZE08_MAX_PPM) {
        ppm = ZE08_MAX_PPM;
    }

    /* 1 ppm ≈ 1.34 mg/m3 @20C，结合 SHT30 温度做电化学温漂微调 */
    float comp = 1.0f + HCHO_TEMP_COMP_COEFF * (temp_c - 20.0f);
    if (comp < 0.85f) {
        comp = 0.85f;
    } else if (comp > 1.15f) {
        comp = 1.15f;
    }

    float mgm3 = ppm * ZE08_PPM_TO_MGM3 * comp;
    if (mgm3 < 0.0f) {
        mgm3 = 0.0f;
    } else if (mgm3 > 2.00f) {
        mgm3 = 2.00f;
    }
    return mgm3;
}

float ADC_CalcNoiseDbA(const uint16_t *interleaved_buf, uint16_t pair_count)
{
    if (interleaved_buf == NULL || pair_count == 0U) {
        return 30.0f;
    }

    /* 先计算通道 1（PA1）实际直流偏置均值，自适应消除 1.25V 偏置漂移 */
    float sum_v = 0.0f;
    for (uint16_t i = 0U; i < pair_count; i++) {
        uint16_t raw = interleaved_buf[i * 2U + 1U];
        sum_v += ((float)raw / ADC_RESOLUTION_MAX) * ZE08_VREF_V;
    }
    float mean_v = sum_v / (float)pair_count;
    if (mean_v < 0.2f) {
        mean_v = MAX9814_DC_BIAS_V;
    }

    float sum_sq = 0.0f;
    for (uint16_t i = 0U; i < pair_count; i++) {
        uint16_t raw = interleaved_buf[i * 2U + 1U];
        float v = ((float)raw / ADC_RESOLUTION_MAX) * ZE08_VREF_V;
        float ac = v - mean_v;
        sum_sq += ac * ac;
    }

    float v_rms = sqrtf(sum_sq / (float)pair_count);
    if (v_rms < 0.0005f) {
        v_rms = 0.0005f;
    }

    float db = NOISE_CAL_OFFSET_DB + 20.0f * log10f(v_rms / NOISE_REF_V_RMS);
    if (db < 30.0f) {
        db = 30.0f;
    } else if (db > 100.0f) {
        db = 100.0f;
    }
    return db;
}

bool ADC_Sensors_ReadHcho(float temp_c, float *hcho_mgm3_out)
{
    if (hcho_mgm3_out == NULL) {
        return false;
    }
    uint32_t sum = 0U;
    for (uint16_t i = 0U; i < ADC_DMA_PAIR_SAMPLES; i++) {
        sum += s_adc_dma_buf[i * 2U];
    }
    uint16_t avg_adc = (uint16_t)(sum / ADC_DMA_PAIR_SAMPLES);
    *hcho_mgm3_out = ADC_CalcHchoMgM3(avg_adc, temp_c);
    return true;
}

bool ADC_Sensors_ReadNoise(float *noise_dba_out)
{
    if (noise_dba_out == NULL) {
        return false;
    }
    *noise_dba_out = ADC_CalcNoiseDbA(s_adc_dma_buf, ADC_DMA_PAIR_SAMPLES);
    return true;
}

uint16_t *ADC_Sensors_GetDmaBuffer(void)
{
    return s_adc_dma_buf;
}
