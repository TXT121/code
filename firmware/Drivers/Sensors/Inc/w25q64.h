#ifndef W25Q64_H
#define W25Q64_H

#include "main.h"
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define W25Q64_PAGE_SIZE        256U
#define W25Q64_SECTOR_SIZE      4096U
#define W25Q64_TOTAL_SECTORS    2048U
#define W25Q64_TOTAL_BYTES      (8UL * 1024UL * 1024UL)

bool     W25Q64_Init(void);
uint32_t W25Q64_ReadJedecID(void);
uint32_t W25Q64_GetCachedJedecID(void);
bool     W25Q64_EraseSector(uint32_t sector_addr);
bool     W25Q64_Read(uint32_t addr, uint8_t *buf, size_t len);
bool     W25Q64_Write(uint32_t addr, const uint8_t *buf, size_t len);

#ifdef HOST_UNIT_TEST
void     W25Q64_MockResetAllFF(void);
#endif

#endif /* W25Q64_H */
