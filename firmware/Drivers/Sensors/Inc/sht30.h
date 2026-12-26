#ifndef SHT30_H
#define SHT30_H

#include "main.h"
#include <stdbool.h>
#include <stdint.h>

#define SHT30_I2C_ADDR_8BIT     (0x44U << 1)
#define SHT30_I2C_ADDR_ALT_8BIT (0x45U << 1)

typedef struct {
    uint8_t detected_addr_7bit;
    uint8_t last_status;  /* 0=OK, 1=TX_ERR, 2=RX_ERR, 3=CRC_ERR */
    uint8_t last_hal_err; /* HAL status / I2C ErrorCode low byte */
} SHT30_Diag_t;

uint8_t SHT30_CalcCRC8(const uint8_t *data, uint8_t len);
bool    SHT30_ParseRaw(const uint8_t buf[6], float *temp_c, float *humi_rh);
bool    SHT30_Read(float *temp_c, float *humi_rh);
void    SHT30_GetDiag(SHT30_Diag_t *out);

#endif /* SHT30_H */
