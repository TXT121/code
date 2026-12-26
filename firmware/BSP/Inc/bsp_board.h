#ifndef BSP_BOARD_H
#define BSP_BOARD_H

#include "main.h"
#include "app_types.h"
#include <stdbool.h>
#include <stdint.h>

typedef enum {
    KEY_ID_NONE = 0,
    KEY_ID_K1   = 1, /* PB13: 切换页面 */
    KEY_ID_K2   = 2, /* PB14: 加 / 下一项 */
    KEY_ID_K3   = 3, /* PB15: 减 / 上一项 */
    KEY_ID_K4   = 4  /* PA11: 消音 / 立即上报 / 确认保存 */
} KeyId_t;

typedef enum {
    KEY_ACT_NONE = 0,
    KEY_ACT_SHORT_PRESS,
    KEY_ACT_LONG_PRESS
} KeyAction_t;

typedef struct {
    KeyId_t     id;
    KeyAction_t action;
} KeyEvent_t;

/**
 * @brief 初始化板级 GPIO 默认安全状态（双 SPI 片选全拉高、声光全部关闭）
 */
void BSP_Board_Init(void);

/**
 * @brief SPI1 互斥片选：选中 ST7735 TFT（先强制拉高 FLASH_CS 再拉低 TFT_CS）
 */
void BSP_SPI1_SelectTFT(void);
void BSP_SPI1_ReleaseTFT(void);

/**
 * @brief SPI1 互斥片选：选中 W25Q64 Flash（先强制拉高 TFT_CS 再拉低 FLASH_CS）
 */
void BSP_SPI1_SelectFlash(void);
void BSP_SPI1_ReleaseFlash(void);

/**
 * @brief 翻转 PC13 心跳运行灯
 */
void BSP_LED_RunToggle(void);

/**
 * @brief 100ms 节拍驱动声光报警外设
 * @param level          当前整机报警等级 (NONE/L1/L2)
 * @param buzzer_enabled 是否允许蜂鸣器发声
 * @param muted          是否处于人工消音状态
 */
void BSP_AlarmIO_Update100ms(AlarmLevel_t level, bool buzzer_enabled, bool muted);

/**
 * @brief 10ms 无阻塞按键扫描状态机（支持短按与 >800ms 长按）
 */
void BSP_Keys_Scan10ms(void);

/**
 * @brief 从按键事件环形队列弹出一个按键事件
 */
bool BSP_Keys_PopEvent(KeyEvent_t *ev);

#endif /* BSP_BOARD_H */
