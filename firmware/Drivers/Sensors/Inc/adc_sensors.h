#ifndef ADC_SENSORS_H
#define ADC_SENSORS_H

#include "main.h"
#include "app_config.h"
#include <stdbool.h>
#include <stdint.h>

/**
 * @brief 启动 ADC1 + DMA 双通道循环采样（PA0=ZE08-CH2O, PA1=MAX9814）
 */
bool ADC_Sensors_StartDMA(void);

/**
 * @brief 纯计算接口：由 ZE08-CH2O ADC 均值与当前温度计算甲醛浓度 (mg/m3)
 */
float ADC_CalcHchoMgM3(uint16_t avg_adc, float temp_c);

/**
 * @brief 纯计算接口：由 MAX9814 交错 DMA 缓冲去除直流偏置后算 RMS 拟合声压级 dB(A)
 */
float ADC_CalcNoiseDbA(const uint16_t *interleaved_buf, uint16_t pair_count);

/**
 * @brief 从当前 DMA 缓冲区读取甲醛与噪声瞬时值
 */
bool ADC_Sensors_ReadHcho(float temp_c, float *hcho_mgm3_out);
bool ADC_Sensors_ReadNoise(float *noise_dba_out);

/* 暴露给单元测试注入样本 */
uint16_t *ADC_Sensors_GetDmaBuffer(void);

#endif /* ADC_SENSORS_H */
