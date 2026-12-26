#include "pms5003.h"
#include "bsp_uart.h"
#include <stddef.h>

static PMS5003_Parser_t s_pms_parser;
static PMS5003_Data_t   s_pms_latest;
static bool             s_pms_has_valid = false;

void PMS5003_ParserInit(PMS5003_Parser_t *p)
{
    if (p != NULL) {
        p->idx = 0U;
    }
}

bool PMS5003_FeedByte(PMS5003_Parser_t *p, uint8_t byte, PMS5003_Data_t *out)
{
    if (p == NULL) {
        return false;
    }

    if (p->idx == 0U) {
        if (byte == 0x42U) {
            p->buf[0] = byte;
            p->idx = 1U;
        }
        return false;
    }
    if (p->idx == 1U) {
        if (byte == 0x4DU) {
            p->buf[1] = byte;
            p->idx = 2U;
        } else if (byte == 0x42U) {
            p->buf[0] = 0x42U;
            p->idx = 1U;
        } else {
            p->idx = 0U;
        }
        return false;
    }

    p->buf[p->idx++] = byte;
    if (p->idx < PMS5003_FRAME_LEN) {
        return false;
    }

    p->idx = 0U;

    uint16_t frame_len = (uint16_t)(((uint16_t)p->buf[2] << 8U) | p->buf[3]);
    if (frame_len != 28U) {
        return false;
    }

    uint16_t sum = 0U;
    for (uint8_t i = 0U; i < 30U; i++) {
        sum = (uint16_t)(sum + p->buf[i]);
    }
    uint16_t expected_sum = (uint16_t)(((uint16_t)p->buf[30] << 8U) | p->buf[31]);
    if (sum != expected_sum) {
        return false;
    }

    if (out != NULL) {
        out->pm1_0_cf1 = (uint16_t)(((uint16_t)p->buf[4] << 8U) | p->buf[5]);
        out->pm2_5_cf1 = (uint16_t)(((uint16_t)p->buf[6] << 8U) | p->buf[7]);
        out->pm10_cf1  = (uint16_t)(((uint16_t)p->buf[8] << 8U) | p->buf[9]);
        out->pm1_0_atm = (uint16_t)(((uint16_t)p->buf[10] << 8U) | p->buf[11]);
        out->pm2_5_atm = (uint16_t)(((uint16_t)p->buf[12] << 8U) | p->buf[13]);
        out->pm10_atm  = (uint16_t)(((uint16_t)p->buf[14] << 8U) | p->buf[15]);
        if (out->pm2_5_atm > 500U) {
            out->pm2_5_atm = 500U;
        }
    }
    return true;
}

void PMS5003_Init(void)
{
    PMS5003_ParserInit(&s_pms_parser);
    s_pms_has_valid = false;
}

bool PMS5003_Poll(uint16_t *pm25_out)
{
    uint8_t byte = 0U;
    bool got_new = false;
    PMS5003_Data_t parsed;

    while (BSP_UART_ReadByte(BSP_UART_PMS5003, &byte)) {
        if (PMS5003_FeedByte(&s_pms_parser, byte, &parsed)) {
            s_pms_latest = parsed;
            s_pms_has_valid = true;
            got_new = true;
        }
    }

    if (s_pms_has_valid && pm25_out != NULL) {
        *pm25_out = s_pms_latest.pm2_5_atm;
    }
    return got_new || s_pms_has_valid;
}
