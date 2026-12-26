#include "w25q64.h"
#include "bsp_board.h"
#include <string.h>

#define W25Q_CMD_WRITE_ENABLE   0x06U
#define W25Q_CMD_READ_SR1       0x05U
#define W25Q_CMD_READ_DATA      0x03U
#define W25Q_CMD_PAGE_PROGRAM   0x02U
#define W25Q_CMD_SECTOR_ERASE   0x20U
#define W25Q_CMD_JEDEC_ID       0x9FU
#define W25Q_CMD_RELEASE_PD     0xABU

static uint32_t s_cached_jedec_id = 0UL;

uint32_t W25Q64_GetCachedJedecID(void)
{
    return s_cached_jedec_id;
}

#ifdef HOST_UNIT_TEST

/* 主机测试模拟 8MB NOR Flash：严格模拟 0xFF 擦除态与仅允许 1->0 写入特性 */
static uint8_t s_mock_flash[W25Q64_TOTAL_BYTES];
static bool    s_mock_initialized = false;

void W25Q64_MockResetAllFF(void)
{
    memset(s_mock_flash, 0xFF, sizeof(s_mock_flash));
    s_mock_initialized = true;
}

bool W25Q64_Init(void)
{
    if (!s_mock_initialized) {
        W25Q64_MockResetAllFF();
    }
    s_cached_jedec_id = W25Q64_ReadJedecID();
    return true;
}

uint32_t W25Q64_ReadJedecID(void)
{
    return 0xEF4017UL; /* Winbond W25Q64 */
}

bool W25Q64_EraseSector(uint32_t sector_addr)
{
    if (!s_mock_initialized) {
        W25Q64_MockResetAllFF();
    }
    uint32_t aligned = sector_addr & ~(W25Q64_SECTOR_SIZE - 1U);
    if (aligned + W25Q64_SECTOR_SIZE > W25Q64_TOTAL_BYTES) {
        return false;
    }
    memset(&s_mock_flash[aligned], 0xFF, W25Q64_SECTOR_SIZE);
    return true;
}

bool W25Q64_Read(uint32_t addr, uint8_t *buf, size_t len)
{
    if (!s_mock_initialized) {
        W25Q64_MockResetAllFF();
    }
    if (buf == NULL || addr + len > W25Q64_TOTAL_BYTES) {
        return false;
    }
    memcpy(buf, &s_mock_flash[addr], len);
    return true;
}

bool W25Q64_Write(uint32_t addr, const uint8_t *buf, size_t len)
{
    if (!s_mock_initialized) {
        W25Q64_MockResetAllFF();
    }
    if (buf == NULL || addr + len > W25Q64_TOTAL_BYTES) {
        return false;
    }
    for (size_t i = 0U; i < len; i++) {
        /* NOR Flash 硬件物理特性：写操作只能将 bit 从 1 置 0 */
        s_mock_flash[addr + i] &= buf[i];
    }
    return true;
}

#else

static uint8_t w25q_spi_txrx(uint8_t tx)
{
    uint8_t rx = 0xFFU;
    HAL_SPI_TransmitReceive(&hspi1, &tx, &rx, 1U, 20U);
    return rx;
}

static bool w25q_wait_busy(uint32_t timeout_ms)
{
    uint32_t start = HAL_GetTick();
    uint8_t sr1 = 0x01U;

    do {
        BSP_SPI1_SelectFlash();
        w25q_spi_txrx(W25Q_CMD_READ_SR1);
        sr1 = w25q_spi_txrx(0xFFU);
        BSP_SPI1_ReleaseFlash();
        if ((sr1 & 0x01U) == 0U) {
            return true;
        }
    } while ((HAL_GetTick() - start) < timeout_ms);

    return false;
}

static void w25q_write_enable(void)
{
    BSP_SPI1_SelectFlash();
    w25q_spi_txrx(W25Q_CMD_WRITE_ENABLE);
    BSP_SPI1_ReleaseFlash();
}

static bool w25q_page_program(uint32_t addr, const uint8_t *buf, uint16_t len)
{
    w25q_write_enable();

    uint8_t hdr[4] = {
        W25Q_CMD_PAGE_PROGRAM,
        (uint8_t)((addr >> 16U) & 0xFFU),
        (uint8_t)((addr >> 8U) & 0xFFU),
        (uint8_t)(addr & 0xFFU)
    };

    BSP_SPI1_SelectFlash();
    for (uint8_t i = 0U; i < 4U; i++) {
        (void)w25q_spi_txrx(hdr[i]);
    }
    for (uint16_t i = 0U; i < len; i++) {
        (void)w25q_spi_txrx(buf[i]);
    }
    BSP_SPI1_ReleaseFlash();

    return w25q_wait_busy(50U);
}

bool W25Q64_Init(void)
{
    BSP_SPI1_ReleaseFlash();
    HAL_Delay(15U); /* 等待 W25QXX 上电稳定 tPUW */

    BSP_SPI1_SelectFlash();
    (void)w25q_spi_txrx(W25Q_CMD_RELEASE_PD);
    BSP_SPI1_ReleaseFlash();
    HAL_Delay(1U);

    uint32_t id = W25Q64_ReadJedecID();
    s_cached_jedec_id = id;
    return (id != 0x000000UL && id != 0xFFFFFFUL);
}

uint32_t W25Q64_ReadJedecID(void)
{
    uint8_t id[3];

    BSP_SPI1_SelectFlash();
    (void)w25q_spi_txrx(W25Q_CMD_JEDEC_ID);
    id[0] = w25q_spi_txrx(0xFFU);
    id[1] = w25q_spi_txrx(0xFFU);
    id[2] = w25q_spi_txrx(0xFFU);
    BSP_SPI1_ReleaseFlash();

    uint32_t jedec = ((uint32_t)id[0] << 16U) | ((uint32_t)id[1] << 8U) | (uint32_t)id[2];
    s_cached_jedec_id = jedec;
    return jedec;
}

bool W25Q64_EraseSector(uint32_t sector_addr)
{
    uint32_t aligned = sector_addr & ~(W25Q64_SECTOR_SIZE - 1U);
    if (aligned + W25Q64_SECTOR_SIZE > W25Q64_TOTAL_BYTES) {
        return false;
    }

    w25q_write_enable();

    uint8_t hdr[4] = {
        W25Q_CMD_SECTOR_ERASE,
        (uint8_t)((aligned >> 16U) & 0xFFU),
        (uint8_t)((aligned >> 8U) & 0xFFU),
        (uint8_t)(aligned & 0xFFU)
    };

    BSP_SPI1_SelectFlash();
    for (uint8_t i = 0U; i < 4U; i++) {
        (void)w25q_spi_txrx(hdr[i]);
    }
    BSP_SPI1_ReleaseFlash();

    return w25q_wait_busy(500U);
}

bool W25Q64_Read(uint32_t addr, uint8_t *buf, size_t len)
{
    if (buf == NULL || len == 0U || (addr + len) > W25Q64_TOTAL_BYTES) {
        return false;
    }

    uint8_t hdr[4] = {
        W25Q_CMD_READ_DATA,
        (uint8_t)((addr >> 16U) & 0xFFU),
        (uint8_t)((addr >> 8U) & 0xFFU),
        (uint8_t)(addr & 0xFFU)
    };

    BSP_SPI1_SelectFlash();
    for (uint8_t i = 0U; i < 4U; i++) {
        (void)w25q_spi_txrx(hdr[i]);
    }
    memset(buf, 0xFF, len);
    (void)HAL_SPI_TransmitReceive(&hspi1, buf, buf, (uint16_t)len, 100U);
    BSP_SPI1_ReleaseFlash();
    return true;
}

bool W25Q64_Write(uint32_t addr, const uint8_t *buf, size_t len)
{
    if (buf == NULL || len == 0U || (addr + len) > W25Q64_TOTAL_BYTES) {
        return false;
    }

    size_t offset = 0U;
    while (offset < len) {
        uint32_t cur_addr = addr + (uint32_t)offset;
        uint16_t page_rem = (uint16_t)(W25Q64_PAGE_SIZE - (cur_addr % W25Q64_PAGE_SIZE));
        uint16_t chunk = (uint16_t)((len - offset) < page_rem ? (len - offset) : page_rem);
        if (!w25q_page_program(cur_addr, &buf[offset], chunk)) {
            return false;
        }
        offset += chunk;
    }
    return true;
}

#endif /* HOST_UNIT_TEST */
