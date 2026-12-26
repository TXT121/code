#ifndef MHZ19C_H
#define MHZ19C_H

#include <stdbool.h>
#include <stdint.h>

#define MHZ19C_FRAME_LEN    9U

typedef struct {
    uint8_t buf[MHZ19C_FRAME_LEN];
    uint8_t idx;
} MHZ19C_Parser_t;

uint8_t MHZ19C_CalcChecksum(const uint8_t frame[MHZ19C_FRAME_LEN]);
void    MHZ19C_ParserInit(MHZ19C_Parser_t *p);
bool    MHZ19C_FeedByte(MHZ19C_Parser_t *p, uint8_t byte, uint16_t *co2_ppm_out);

void    MHZ19C_Init(void);
bool    MHZ19C_RequestRead(void);
bool    MHZ19C_Poll(uint16_t *co2_ppm_out);

#endif /* MHZ19C_H */
