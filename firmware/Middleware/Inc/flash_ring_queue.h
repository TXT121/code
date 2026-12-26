#ifndef FLASH_RING_QUEUE_H
#define FLASH_RING_QUEUE_H

#include "app_config.h"
#include "app_types.h"
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define FLASH_QUEUE_MAGIC       0xAA55U
#define FLASH_STATUS_PENDING    0xFFFFU
#define FLASH_STATUS_ACKED      0xFF00U

#define FLASH_SECTOR_BYTES      4096U
#define FLASH_RECORD_BYTES      32U
#define FLASH_RECORDS_PER_SEC   (FLASH_SECTOR_BYTES / FLASH_RECORD_BYTES) /* 128 */
#define FLASH_QUEUE_CAPACITY    (FLASH_QUEUE_SECTOR_COUNT * FLASH_RECORDS_PER_SEC) /* 16384 */

/**
 * @brief 32 字节定长 Flash 存储结构体（严格 32B 对齐）
 *        注意：crc16 仅校验前 28 字节，末尾 status 通过 NOR 1->0 特性就地标已补传，无需擦除扇区
 */
#pragma pack(push, 1)
typedef struct {
    uint16_t magic;         /* 0xAA55 */
    uint32_t seq;           /* 严格递增序号 */
    uint32_t timestamp_sec; /* 采集时刻时间戳 */
    int16_t  temp_x10;      /* 温度 * 10 */
    uint16_t humi_x10;      /* 湿度 * 10 */
    uint16_t pm25;          /* PM2.5 整数 */
    uint16_t hcho_x1000;    /* 甲醛 * 1000 */
    uint16_t co2;           /* CO2 整数 */
    uint16_t noise_x10;     /* 噪声 * 10 */
    uint8_t  alarm_level;   /* 告警级别 */
    uint8_t  reserved[5];   /* 保留填充至 28 字节 */
    uint16_t crc16;         /* 覆盖 bytes[0..27] 的 CRC16-Modbus */
    uint16_t status;        /* 0xFFFF=待补传, 0xFF00=已补传 */
} EnvFlashRecord_t;
#pragma pack(pop)

/* 编译期强约束结构体必须精确等于 32 字节 */
typedef char EnvFlashRecord_SizeCheck[(sizeof(EnvFlashRecord_t) == FLASH_RECORD_BYTES) ? 1 : -1];

uint16_t FlashQueue_CalcCRC16(const uint8_t *data, size_t len);

bool     FlashQueue_Init(void);
bool     FlashQueue_Push(const EnvSample_t *sample);
bool     FlashQueue_PeekOldest(EnvSample_t *sample_out, uint32_t *slot_idx_out);
bool     FlashQueue_MarkAcked(uint32_t slot_idx);
uint32_t FlashQueue_PendingCount(void);

#endif /* FLASH_RING_QUEUE_H */
