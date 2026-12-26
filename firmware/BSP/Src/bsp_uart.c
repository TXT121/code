#include "bsp_uart.h"
#include <string.h>

#define UART1_RX_BUF_SIZE   1024U
#define UART2_RX_BUF_SIZE   128U
#define UART3_RX_BUF_SIZE   64U

typedef struct {
    uint8_t          *buf;
    uint16_t          size;
    volatile uint16_t head;
    volatile uint16_t tail;
    volatile uint8_t  idle_flag;
    UART_HandleTypeDef *huart;
} UartRingCtx_t;

static uint8_t s_uart1_buf[UART1_RX_BUF_SIZE];
static uint8_t s_uart2_buf[UART2_RX_BUF_SIZE];
static uint8_t s_uart3_buf[UART3_RX_BUF_SIZE];

static UartRingCtx_t s_uarts[BSP_UART_COUNT] = {
    { s_uart1_buf, UART1_RX_BUF_SIZE, 0U, 0U, 0U, &huart1 },
    { s_uart2_buf, UART2_RX_BUF_SIZE, 0U, 0U, 0U, &huart2 },
    { s_uart3_buf, UART3_RX_BUF_SIZE, 0U, 0U, 0U, &huart3 }
};

void BSP_UART_Init(void)
{
    for (uint8_t i = 0U; i < BSP_UART_COUNT; i++) {
        s_uarts[i].head = 0U;
        s_uarts[i].tail = 0U;
        s_uarts[i].idle_flag = 0U;
    }
}

void BSP_UART_RxByteFromISR(BspUartPort_t port, uint8_t byte)
{
    if (port >= BSP_UART_COUNT) {
        return;
    }
    UartRingCtx_t *ctx = &s_uarts[port];
    uint16_t next = (uint16_t)((ctx->head + 1U) % ctx->size);
    if (next != ctx->tail) {
        ctx->buf[ctx->head] = byte;
        ctx->head = next;
    }
}

void BSP_UART_RxBlockFromISR(BspUartPort_t port, const uint8_t *data, size_t len)
{
    if (data == NULL || port >= BSP_UART_COUNT) {
        return;
    }
    for (size_t i = 0U; i < len; i++) {
        BSP_UART_RxByteFromISR(port, data[i]);
    }
}

void BSP_UART_SetIdleFlagFromISR(BspUartPort_t port)
{
    if (port < BSP_UART_COUNT) {
        s_uarts[port].idle_flag = 1U;
    }
}

bool BSP_UART_ReadByte(BspUartPort_t port, uint8_t *byte_out)
{
    if (port >= BSP_UART_COUNT || byte_out == NULL) {
        return false;
    }
    UartRingCtx_t *ctx = &s_uarts[port];
    if (ctx->head == ctx->tail) {
        return false;
    }
    *byte_out = ctx->buf[ctx->tail];
    ctx->tail = (uint16_t)((ctx->tail + 1U) % ctx->size);
    return true;
}

size_t BSP_UART_Available(BspUartPort_t port)
{
    if (port >= BSP_UART_COUNT) {
        return 0U;
    }
    UartRingCtx_t *ctx = &s_uarts[port];
    uint16_t h = ctx->head;
    uint16_t t = ctx->tail;
    return (h >= t) ? (size_t)(h - t) : (size_t)(ctx->size - t + h);
}

void BSP_UART_ClearRx(BspUartPort_t port)
{
    if (port >= BSP_UART_COUNT) {
        return;
    }
    s_uarts[port].tail = s_uarts[port].head;
    s_uarts[port].idle_flag = 0U;
}

bool BSP_UART_ConsumeIdleFlag(BspUartPort_t port)
{
    if (port >= BSP_UART_COUNT) {
        return false;
    }
    if (s_uarts[port].idle_flag) {
        s_uarts[port].idle_flag = 0U;
        return true;
    }
    return false;
}

bool BSP_UART_Send(BspUartPort_t port, const uint8_t *data, uint16_t len, uint32_t timeout_ms)
{
    if (port >= BSP_UART_COUNT || data == NULL || len == 0U) {
        return false;
    }
    return HAL_UART_Transmit(s_uarts[port].huart, (uint8_t *)data, len, timeout_ms) == HAL_OK;
}

bool BSP_UART_SendString(BspUartPort_t port, const char *str, uint32_t timeout_ms)
{
    if (str == NULL) {
        return false;
    }
    size_t len = strlen(str);
    if (len == 0U || len > 0xFFFFU) {
        return false;
    }
    return BSP_UART_Send(port, (const uint8_t *)str, (uint16_t)len, timeout_ms);
}
