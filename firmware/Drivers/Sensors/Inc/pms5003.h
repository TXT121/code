#ifndef PMS5003_H
#define PMS5003_H

#include <stdbool.h>
#include <stdint.h>

#define PMS5003_FRAME_LEN   32U

typedef struct {
    uint8_t  buf[PMS5003_FRAME_LEN];
    uint8_t  idx;
} PMS5003_Parser_t;

typedef struct {
    uint16_t pm1_0_cf1;
    uint16_t pm2_5_cf1;
    uint16_t pm10_cf1;
    uint16_t pm1_0_atm;
    uint16_t pm2_5_atm; /* 大气环境下 PM2.5（协议规范默认采用字段） */
    uint16_t pm10_atm;
} PMS5003_Data_t;

void PMS5003_ParserInit(PMS5003_Parser_t *p);
bool PMS5003_FeedByte(PMS5003_Parser_t *p, uint8_t byte, PMS5003_Data_t *out);
void PMS5003_Init(void);
bool PMS5003_Poll(uint16_t *pm25_out);

#endif /* PMS5003_H */
