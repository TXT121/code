#ifndef __MAIN_H
#define __MAIN_H

#ifdef __cplusplus
extern "C" {
#endif

#ifdef HOST_UNIT_TEST
#include "host_hal_mock.h"
#else
#include "stm32f1xx_hal.h"
#endif

/* ============================================================================
 * STM32F103C8T6 / CBT6 零冲突硬件引脚定义
 * 对齐《硬件端设计BOM引脚与联调计划.md》第四章引脚映射表
 * ==========================================================================*/

/* ADC1 模拟输入: PA0 -> ZE08-CH2O (IN0), PA1 -> MAX9814 (IN1) */
#define ADC_HCHO_Pin            GPIO_PIN_0
#define ADC_HCHO_GPIO_Port      GPIOA
#define ADC_NOISE_Pin           GPIO_PIN_1
#define ADC_NOISE_GPIO_Port     GPIOA

/* USART2: PA2 (TX), PA3 (RX) -> PMS5003 PM2.5 (9600bps, 3.3V TTL) */
#define PMS_TX_Pin              GPIO_PIN_2
#define PMS_TX_GPIO_Port        GPIOA
#define PMS_RX_Pin              GPIO_PIN_3
#define PMS_RX_GPIO_Port        GPIOA

/* SPI1 共用总线: PA5 (SCK), PA6 (MISO), PA7 (MOSI) */
#define SPI1_SCK_Pin            GPIO_PIN_5
#define SPI1_SCK_GPIO_Port      GPIOA
#define SPI1_MISO_Pin           GPIO_PIN_6
#define SPI1_MISO_GPIO_Port     GPIOA
#define SPI1_MOSI_Pin           GPIO_PIN_7
#define SPI1_MOSI_GPIO_Port     GPIOA

/* SPI1 互斥双片选 + ST7735 控制脚 */
#define TFT_CS_Pin              GPIO_PIN_4
#define TFT_CS_GPIO_Port        GPIOA
#define TFT_DC_Pin              GPIO_PIN_0
#define TFT_DC_GPIO_Port        GPIOB
#define TFT_RES_Pin             GPIO_PIN_1
#define TFT_RES_GPIO_Port       GPIOB
#define TFT_BLK_Pin             GPIO_PIN_8
#define TFT_BLK_GPIO_Port       GPIOA

#define FLASH_CS_Pin            GPIO_PIN_12
#define FLASH_CS_GPIO_Port      GPIOB

/* I2C1: PB6 (SCL), PB7 (SDA) -> SHT30 温湿度 (100kHz, 0x44) */
#define SHT30_SCL_Pin           GPIO_PIN_6
#define SHT30_SCL_GPIO_Port     GPIOB
#define SHT30_SDA_Pin           GPIO_PIN_7
#define SHT30_SDA_GPIO_Port     GPIOB

/* USART1: PA9 (TX), PA10 (RX), PA12 (ESP_RST) -> ESP8266 Wi-Fi (115200bps) */
#define ESP_TX_Pin              GPIO_PIN_9
#define ESP_TX_GPIO_Port        GPIOA
#define ESP_RX_Pin              GPIO_PIN_10
#define ESP_RX_GPIO_Port        GPIOA
#define ESP_RST_Pin             GPIO_PIN_12
#define ESP_RST_GPIO_Port       GPIOA

/* USART3: PB10 (TX), PB11 (RX) -> MH-Z19C CO2 (9600bps, 3.3V TTL) */
#define MHZ_TX_Pin              GPIO_PIN_10
#define MHZ_TX_GPIO_Port        GPIOB
#define MHZ_RX_Pin              GPIO_PIN_11
#define MHZ_RX_GPIO_Port        GPIOB

/* 4 路独立按键 (内部上拉输入，低电平按下) */
#define KEY1_Pin                GPIO_PIN_13
#define KEY1_GPIO_Port          GPIOB
#define KEY2_Pin                GPIO_PIN_14
#define KEY2_GPIO_Port          GPIOB
#define KEY3_Pin                GPIO_PIN_15
#define KEY3_GPIO_Port          GPIOB
#define KEY4_Pin                GPIO_PIN_11
#define KEY4_GPIO_Port          GPIOA

/* 声光报警与运行指示灯 (推挽输出) */
#define BEEP_Pin                GPIO_PIN_5
#define BEEP_GPIO_Port          GPIOB
#define LED_YELLOW_Pin          GPIO_PIN_8
#define LED_YELLOW_GPIO_Port    GPIOB
#define LED_RED_Pin             GPIO_PIN_9
#define LED_RED_GPIO_Port       GPIOB
#define LED_RUN_Pin             GPIO_PIN_13
#define LED_RUN_GPIO_Port       GPIOC

/* 外设句柄声明（由 CubeMX / Core/Src/main.c 实例化） */
extern ADC_HandleTypeDef  hadc1;
extern DMA_HandleTypeDef  hdma_adc1;
extern I2C_HandleTypeDef  hi2c1;
extern SPI_HandleTypeDef  hspi1;
extern TIM_HandleTypeDef  htim2;
extern UART_HandleTypeDef huart1;
extern UART_HandleTypeDef huart2;
extern UART_HandleTypeDef huart3;
extern IWDG_HandleTypeDef hiwdg;

void Error_Handler(void);

#ifdef __cplusplus
}
#endif

#endif /* __MAIN_H */
