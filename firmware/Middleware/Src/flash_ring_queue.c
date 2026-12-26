#include "flash_ring_queue.h"
#include "main.h"
#include "w25q64.h"
#include <string.h>

#define FLASH_SCAN_CHUNK_RECORDS    16U

static bool             s_flash_ready = false;
static EnvFlashRecord_t s_scan_chunk[FLASH_SCAN_CHUNK_RECORDS];
static uint32_t         s_write_slot = 0U;
static uint32_t         s_read_slot = 0U;
static uint32_t         s_pending_count = 0U;
static uint32_t         s_next_seq = 1U;

uint16_t FlashQueue_CalcCRC16(const uint8_t *data, size_t len)
{
    uint16_t crc = 0xFFFFU;
    for (size_t i = 0U; i < len; i++) {
        crc ^= (uint16_t)data[i];
        for (uint8_t b = 0U; b < 8U; b++) {
            if (crc & 0x0001U) {
                crc = (uint16_t)((crc >> 1U) ^ 0xA001U);
            } else {
                crc = (uint16_t)(crc >> 1U);
            }
        }
    }
    return crc;
}

static uint32_t slot_to_addr(uint32_t slot_idx)
{
    return slot_idx * FLASH_RECORD_BYTES;
}

static bool is_valid_record(const EnvFlashRecord_t *rec)
{
    if (rec->magic != FLASH_QUEUE_MAGIC) {
        return false;
    }
    uint16_t calc = FlashQueue_CalcCRC16((const uint8_t *)rec, offsetof(EnvFlashRecord_t, crc16));
    return calc == rec->crc16;
}

static bool is_slot_erased(const EnvFlashRecord_t *rec)
{
    const uint8_t *p = (const uint8_t *)rec;
    for (size_t i = 0U; i < sizeof(EnvFlashRecord_t); i++) {
        if (p[i] != 0xFFU) {
            return false;
        }
    }
    return true;
}

static void record_to_sample(const EnvFlashRecord_t *rec, EnvSample_t *sample)
{
    memset(sample, 0, sizeof(*sample));
    sample->values[ENV_PARAM_TEMP]  = (float)rec->temp_x10 / 10.0f;
    sample->values[ENV_PARAM_HUMI]  = (float)rec->humi_x10 / 10.0f;
    sample->values[ENV_PARAM_PM25]  = (float)rec->pm25;
    sample->values[ENV_PARAM_HCHO]  = (float)rec->hcho_x1000 / 1000.0f;
    sample->values[ENV_PARAM_CO2]   = (float)rec->co2;
    sample->values[ENV_PARAM_NOISE] = (float)rec->noise_x10 / 10.0f;
    sample->valid_mask = 0x3FU;
    sample->timestamp_sec = rec->timestamp_sec;
    sample->alarm_level = rec->alarm_level;
}

bool FlashQueue_Init(void)
{
    s_flash_ready = false;
    s_write_slot = 0U;
    s_read_slot = 0U;
    s_pending_count = 0U;
    s_next_seq = 1U;

    if (!W25Q64_Init()) {
        return false;
    }

    uint32_t max_seq = 0U;
    uint32_t max_seq_slot = 0U;
    uint32_t min_pending_seq = 0xFFFFFFFFUL;
    uint32_t min_pending_slot = 0U;
    uint32_t pending = 0U;

    /* 分块扫描（16 条 = 512B 静态缓冲），避免在栈上分配 4KB 导致栈溢出 */
    const uint32_t chunks_per_sec = FLASH_RECORDS_PER_SEC / FLASH_SCAN_CHUNK_RECORDS;
    for (uint32_t sec = 0U; sec < FLASH_QUEUE_SECTOR_COUNT; sec++) {
        uint32_t sec_addr = sec * FLASH_SECTOR_BYTES;
        for (uint32_t ch = 0U; ch < chunks_per_sec; ch++) {
            uint32_t chunk_addr = sec_addr + ch * sizeof(s_scan_chunk);
            if (!W25Q64_Read(chunk_addr, (uint8_t *)s_scan_chunk, sizeof(s_scan_chunk))) {
                return false;
            }
            for (uint32_t i = 0U; i < FLASH_SCAN_CHUNK_RECORDS; i++) {
                uint32_t slot = sec * FLASH_RECORDS_PER_SEC + ch * FLASH_SCAN_CHUNK_RECORDS + i;
                const EnvFlashRecord_t *r = &s_scan_chunk[i];
                if (is_slot_erased(r) || !is_valid_record(r)) {
                    continue;
                }
                if (r->seq >= max_seq) {
                    max_seq = r->seq;
                    max_seq_slot = slot;
                }
                if (r->status == FLASH_STATUS_PENDING) {
                    pending++;
                    if (r->seq < min_pending_seq) {
                        min_pending_seq = r->seq;
                        min_pending_slot = slot;
                    }
                }
            }
        }
        HAL_IWDG_Refresh(&hiwdg);
    }

    if (max_seq > 0U) {
        s_next_seq = max_seq + 1U;
        s_write_slot = (max_seq_slot + 1U) % FLASH_QUEUE_CAPACITY;
        /* 若写指针跨入新扇区边界前已有遗留数据，确保下次写入先擦除 */
        s_pending_count = pending;
        s_read_slot = (pending > 0U) ? min_pending_slot : s_write_slot;
    }
    s_flash_ready = true;
    return true;
}

bool FlashQueue_Push(const EnvSample_t *sample)
{
    if (sample == NULL || !s_flash_ready) {
        return false;
    }

    /* 若即将写入一个扇区的第 0 条槽位，先执行 4KB 扇区擦除 */
    if ((s_write_slot % FLASH_RECORDS_PER_SEC) == 0U) {
        uint32_t sector_addr = slot_to_addr(s_write_slot);

        /* 分块统计本扇区内尚未补传的旧记录数，环形覆盖时同步推进读指针 */
        const uint32_t chunks_per_sec = FLASH_RECORDS_PER_SEC / FLASH_SCAN_CHUNK_RECORDS;
        uint32_t lost_pending = 0U;
        bool read_ok = true;
        for (uint32_t ch = 0U; ch < chunks_per_sec; ch++) {
            uint32_t chunk_addr = sector_addr + ch * sizeof(s_scan_chunk);
            if (!W25Q64_Read(chunk_addr, (uint8_t *)s_scan_chunk, sizeof(s_scan_chunk))) {
                read_ok = false;
                break;
            }
            for (uint32_t i = 0U; i < FLASH_SCAN_CHUNK_RECORDS; i++) {
                if (is_valid_record(&s_scan_chunk[i]) && s_scan_chunk[i].status == FLASH_STATUS_PENDING) {
                    lost_pending++;
                }
            }
        }
        if (read_ok && lost_pending > 0U) {
            if (s_pending_count >= lost_pending) {
                s_pending_count -= lost_pending;
            } else {
                s_pending_count = 0U;
            }
            if (s_read_slot >= s_write_slot &&
                s_read_slot < (s_write_slot + FLASH_RECORDS_PER_SEC)) {
                s_read_slot = (s_write_slot + FLASH_RECORDS_PER_SEC) % FLASH_QUEUE_CAPACITY;
            }
        }

        HAL_IWDG_Refresh(&hiwdg);
        bool erased = W25Q64_EraseSector(sector_addr);
        HAL_IWDG_Refresh(&hiwdg);
        if (!erased) {
            return false;
        }
    }

    EnvFlashRecord_t rec;
    memset(&rec, 0, sizeof(rec));
    rec.magic         = FLASH_QUEUE_MAGIC;
    rec.seq           = s_next_seq++;
    rec.timestamp_sec = sample->timestamp_sec;
    rec.temp_x10      = (int16_t)(sample->values[ENV_PARAM_TEMP] * 10.0f +
                                  (sample->values[ENV_PARAM_TEMP] >= 0.0f ? 0.5f : -0.5f));
    rec.humi_x10      = (uint16_t)(sample->values[ENV_PARAM_HUMI] * 10.0f + 0.5f);
    rec.pm25          = (uint16_t)(sample->values[ENV_PARAM_PM25] + 0.5f);
    rec.hcho_x1000    = (uint16_t)(sample->values[ENV_PARAM_HCHO] * 1000.0f + 0.5f);
    rec.co2           = (uint16_t)(sample->values[ENV_PARAM_CO2] + 0.5f);
    rec.noise_x10     = (uint16_t)(sample->values[ENV_PARAM_NOISE] * 10.0f + 0.5f);
    rec.alarm_level   = sample->alarm_level;
    rec.crc16         = FlashQueue_CalcCRC16((const uint8_t *)&rec, offsetof(EnvFlashRecord_t, crc16));
    rec.status        = FLASH_STATUS_PENDING;

    if (!W25Q64_Write(slot_to_addr(s_write_slot), (const uint8_t *)&rec, sizeof(rec))) {
        return false;
    }

    if (s_pending_count == 0U) {
        s_read_slot = s_write_slot;
    }
    s_write_slot = (s_write_slot + 1U) % FLASH_QUEUE_CAPACITY;
    s_pending_count++;
    return true;
}

bool FlashQueue_PeekOldest(EnvSample_t *sample_out, uint32_t *slot_idx_out)
{
    if (!s_flash_ready || sample_out == NULL || slot_idx_out == NULL || s_pending_count == 0U) {
        return false;
    }

    uint32_t scanned = 0U;
    uint32_t cur = s_read_slot;
    EnvFlashRecord_t rec;

    while (scanned < FLASH_QUEUE_CAPACITY) {
        if (!W25Q64_Read(slot_to_addr(cur), (uint8_t *)&rec, sizeof(rec))) {
            return false;
        }
        if (is_valid_record(&rec) && rec.status == FLASH_STATUS_PENDING) {
            s_read_slot = cur;
            record_to_sample(&rec, sample_out);
            *slot_idx_out = cur;
            return true;
        }
        cur = (cur + 1U) % FLASH_QUEUE_CAPACITY;
        scanned++;
        if (cur == s_write_slot && scanned > 0U) {
            break;
        }
    }

    s_pending_count = 0U;
    return false;
}

bool FlashQueue_MarkAcked(uint32_t slot_idx)
{
    if (!s_flash_ready || slot_idx >= FLASH_QUEUE_CAPACITY) {
        return false;
    }
    uint16_t acked = FLASH_STATUS_ACKED;
    uint32_t status_addr = slot_to_addr(slot_idx) + (uint32_t)offsetof(EnvFlashRecord_t, status);
    if (!W25Q64_Write(status_addr, (const uint8_t *)&acked, sizeof(acked))) {
        return false;
    }
    if (s_pending_count > 0U) {
        s_pending_count--;
    }
    if (slot_idx == s_read_slot) {
        s_read_slot = (s_read_slot + 1U) % FLASH_QUEUE_CAPACITY;
    }
    return true;
}

uint32_t FlashQueue_PendingCount(void)
{
    return s_pending_count;
}
