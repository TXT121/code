#include "mhz19c.h"
#include "bsp_uart.h"
#include <stddef.h>

static const uint8_t k_mhz19c_read_cmd[MHZ19C_FRAME_LEN] = {
    0xFFU, 0x01U, 0x86U, 0x00U, 0x00U, 0x00U, 0x00U, 0x00U, 0x79U
};

static MHZ19C_Parser_t s_mhz_parser;
static uint16_t        s_mhz_latest_co2 = 400U;
static bool            s_mhz_has_valid = false;

uint8_t MHZ19C_CalcChecksum(const uint8_t frame[MHZ19C_FRAME_LEN])
{
    uint8_t sum = 0U;
    for (uint8_t i = 1U; i < 8U; i++) {
        sum = (uint8_t)(sum + frame[i]);
    }
    return (uint8_t)(0xFFU - sum + 1U);
}

void MHZ19C_ParserInit(MHZ19C_Parser_t *p)
{
    if (p != NULL) {
        p->idx = 0U;
    }
}

bool MHZ19C_FeedByte(MHZ19C_Parser_t *p, uint8_t byte, uint16_t *co2_ppm_out)
{
    if (p == NULL) {
        return false;
    }
    if (p->idx == 0U) {
        if (byte == 0xFFU) {
            p->buf[0] = byte;
            p->idx = 1U;
        }
        return false;
    }
    if (p->idx == 1U) {
        if (byte == 0x86U) {
            p->buf[1] = byte;
            p->idx = 2U;
        } else if (byte == 0xFFU) {
            p->buf[0] = 0xFFU;
            p->idx = 1U;
        } else {
            p->idx = 0U;
        }
        return false;
    }

    p->buf[p->idx++] = byte;
    if (p->idx < MHZ19C_FRAME_LEN) {
        return false;
    }
    p->idx = 0U;

    if (MHZ19C_CalcChecksum(p->buf) != p->buf[8]) {
        return false;
    }

    uint16_t co2 = (uint16_t)(((uint16_t)p->buf[2] << 8U) | p->buf[3]);
    if (co2 < 400U) {
        co2 = 400U;
    } else if (co2 > 5000U) {
        co2 = 5000U;
    }
    if (co2_ppm_out != NULL) {
        *co2_ppm_out = co2;
    }
    return true;
}

void MHZ19C_Init(void)
{
    MHZ19C_ParserInit(&s_mhz_parser);
    s_mhz_has_valid = false;
}

bool MHZ19C_RequestRead(void)
{
    return BSP_UART_Send(BSP_UART_MHZ19C, k_mhz19c_read_cmd, MHZ19C_FRAME_LEN, 20U);
}

bool MHZ19C_Poll(uint16_t *co2_ppm_out)
{
    uint8_t byte = 0U;
    bool got_new = false;
    uint16_t val = 0U;

    while (BSP_UART_ReadByte(BSP_UART_MHZ19C, &byte)) {
        if (MHZ19C_FeedByte(&s_mhz_parser, byte, &val)) {
            s_mhz_latest_co2 = val;
            s_mhz_has_valid = true;
            got_new = true;
        }
    }

    if (s_mhz_has_valid && co2_ppm_out != NULL) {
        *co2_ppm_out = s_mhz_latest_co2;
    }
    return got_new || s_mhz_has_valid;
}
