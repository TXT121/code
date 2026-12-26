#ifndef BSP_UART_H
#define BSP_UART_H

#include "main.h"
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

typedef enum {
    BSP_UART_ESP8266 = 0,   /* USART1: 115200bps */
    BSP_UART_PMS5003 = 1,   /* USART2: 9600bps */
    BSP_UART_MHZ19C  = 2,   /* USART3: 9600bps */
    BSP_UART_COUNT   = 3
} BspUartPort_t;

void BSP_UART_Init(void);

/* 在 UART 中断服务函数 (RxNE / IDLE) 中调用 */
void BSP_UART_RxByteFromISR(BspUartPort_t port, uint8_t byte);
void BSP_UART_RxBlockFromISR(BspUartPort_t port, const uint8_t *data, size_t len);
void BSP_UART_SetIdleFlagFromISR(BspUartPort_t port);

/* 主循环非阻塞读取与统计 */
bool   BSP_UART_ReadByte(BspUartPort_t port, uint8_t *byte_out);
size_t BSP_UART_Available(BspUartPort_t port);
void   BSP_UART_ClearRx(BspUartPort_t port);
bool   BSP_UART_ConsumeIdleFlag(BspUartPort_t port);

/* 发送接口 */
bool BSP_UART_Send(BspUartPort_t port, const uint8_t *data, uint16_t len, uint32_t timeout_ms);
bool BSP_UART_SendString(BspUartPort_t port, const char *str, uint32_t timeout_ms);

#endif /* BSP_UART_H */
