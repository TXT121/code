#include "sht30.h"

uint8_t SHT30_CalcCRC8(const uint8_t *data, uint8_t len)
{
    uint8_t crc = 0xFFU;
    for (uint8_t i = 0U; i < len; i++) {
        crc ^= data[i];
        for (uint8_t bit = 0U; bit < 8U; bit++) {
            if (crc & 0x80U) {
                crc = (uint8_t)((crc << 1U) ^ 0x31U);
            } else {
                crc = (uint8_t)(crc << 1U);
            }
        }
    }
    return crc;
}

bool SHT30_ParseRaw(const uint8_t buf[6], float *temp_c, float *humi_rh)
{
    if (buf == NULL || temp_c == NULL || humi_rh == NULL) {
        return false;
    }
    if (SHT30_CalcCRC8(&buf[0], 2U) != buf[2] || SHT30_CalcCRC8(&buf[3], 2U) != buf[5]) {
        return false;
    }

    uint16_t raw_t = (uint16_t)(((uint16_t)buf[0] << 8U) | buf[1]);
    uint16_t raw_h = (uint16_t)(((uint16_t)buf[3] << 8U) | buf[4]);

    float t = -45.0f + 175.0f * ((float)raw_t / 65535.0f);
    float h = 100.0f * ((float)raw_h / 65535.0f);

    if (t < -10.0f) {
        t = -10.0f;
    } else if (t > 60.0f) {
        t = 60.0f;
    }
    if (h < 10.0f) {
        h = 10.0f;
    } else if (h > 95.0f) {
        h = 95.0f;
    }

    *temp_c = t;
    *humi_rh = h;
    return true;
}

static SHT30_Diag_t s_diag = { 0U, 1U, 0U };

void SHT30_GetDiag(SHT30_Diag_t *out)
{
    if (out != NULL) {
        *out = s_diag;
    }
}

#ifndef HOST_UNIT_TEST

/* STM32F103 硬件 I2C1 存在 ES096 2.14.7 SR2.BUSY=1 锁死缺陷，改用开漏软件 I2C (PB6=SCL, PB7=SDA) */
static bool    s_sw_i2c_ready = false;
static uint8_t s_active_addr_7bit = (uint8_t)(SHT30_I2C_ADDR_8BIT >> 1U);

static void sw_i2c_delay(void)
{
    for (volatile uint32_t d = 0U; d < 80U; d++) {}
}

static void sw_i2c_scl(bool high)
{
    HAL_GPIO_WritePin(SHT30_SCL_GPIO_Port, SHT30_SCL_Pin, high ? GPIO_PIN_SET : GPIO_PIN_RESET);
}

static void sw_i2c_sda(bool high)
{
    HAL_GPIO_WritePin(SHT30_SDA_GPIO_Port, SHT30_SDA_Pin, high ? GPIO_PIN_SET : GPIO_PIN_RESET);
}

static bool sw_i2c_read_scl(void)
{
    return HAL_GPIO_ReadPin(SHT30_SCL_GPIO_Port, SHT30_SCL_Pin) == GPIO_PIN_SET;
}

static bool sw_i2c_read_sda(void)
{
    return HAL_GPIO_ReadPin(SHT30_SDA_GPIO_Port, SHT30_SDA_Pin) == GPIO_PIN_SET;
}

static void sw_i2c_wait_scl_high(void)
{
    uint32_t guard = 2000U;
    while (!sw_i2c_read_scl() && guard > 0U) {
        guard--;
    }
}

static void sw_i2c_start(void)
{
    sw_i2c_sda(true);
    sw_i2c_scl(true);
    sw_i2c_wait_scl_high();
    sw_i2c_delay();
    sw_i2c_sda(false);
    sw_i2c_delay();
    sw_i2c_scl(false);
    sw_i2c_delay();
}

static void sw_i2c_stop(void)
{
    sw_i2c_sda(false);
    sw_i2c_delay();
    sw_i2c_scl(true);
    sw_i2c_wait_scl_high();
    sw_i2c_delay();
    sw_i2c_sda(true);
    sw_i2c_delay();
}

static void sw_i2c_bus_clear(void)
{
    sw_i2c_sda(true);
    for (uint8_t i = 0U; i < 9U; i++) {
        sw_i2c_scl(false);
        sw_i2c_delay();
        sw_i2c_scl(true);
        sw_i2c_delay();
    }
    sw_i2c_stop();
}

static void sw_i2c_init(void)
{
    GPIO_InitTypeDef GPIO_InitStruct = {0};

    (void)HAL_I2C_DeInit(&hi2c1);
    __HAL_RCC_I2C1_CLK_DISABLE();
    __HAL_RCC_GPIOB_CLK_ENABLE();

    HAL_GPIO_WritePin(GPIOB, SHT30_SCL_Pin | SHT30_SDA_Pin, GPIO_PIN_SET);
    GPIO_InitStruct.Pin = SHT30_SCL_Pin | SHT30_SDA_Pin;
    GPIO_InitStruct.Mode = GPIO_MODE_OUTPUT_OD;
    GPIO_InitStruct.Pull = GPIO_NOPULL;
    GPIO_InitStruct.Speed = GPIO_SPEED_FREQ_HIGH;
    HAL_GPIO_Init(GPIOB, &GPIO_InitStruct);

    sw_i2c_bus_clear();
    s_sw_i2c_ready = true;
}

static bool sw_i2c_write_byte(uint8_t byte)
{
    for (uint8_t i = 0U; i < 8U; i++) {
        sw_i2c_sda((byte & 0x80U) != 0U);
        byte = (uint8_t)(byte << 1U);
        sw_i2c_delay();
        sw_i2c_scl(true);
        sw_i2c_wait_scl_high();
        sw_i2c_delay();
        sw_i2c_scl(false);
        sw_i2c_delay();
    }

    /* 释放 SDA 读取第 9 位 ACK */
    sw_i2c_sda(true);
    sw_i2c_delay();
    sw_i2c_scl(true);
    sw_i2c_wait_scl_high();
    sw_i2c_delay();
    bool ack = !sw_i2c_read_sda();
    sw_i2c_scl(false);
    sw_i2c_delay();
    return ack;
}

static uint8_t sw_i2c_read_byte(bool send_ack)
{
    uint8_t val = 0U;

    sw_i2c_sda(true);
    for (uint8_t i = 0U; i < 8U; i++) {
        val = (uint8_t)(val << 1U);
        sw_i2c_delay();
        sw_i2c_scl(true);
        sw_i2c_wait_scl_high();
        sw_i2c_delay();
        if (sw_i2c_read_sda()) {
            val |= 0x01U;
        }
        sw_i2c_scl(false);
        sw_i2c_delay();
    }

    /* 发送 ACK (SDA=0) 或 NACK (SDA=1) 后释放 SDA */
    sw_i2c_sda(!send_ack);
    sw_i2c_delay();
    sw_i2c_scl(true);
    sw_i2c_wait_scl_high();
    sw_i2c_delay();
    sw_i2c_scl(false);
    sw_i2c_delay();
    sw_i2c_sda(true);
    return val;
}

static bool sht30_try_addr_cmd(uint8_t addr_7bit,
                               uint8_t cmd_hi,
                               uint8_t cmd_lo,
                               float *temp_c,
                               float *humi_rh)
{
    uint8_t rx[6] = { 0 };

    sw_i2c_start();
    if (!sw_i2c_write_byte((uint8_t)(addr_7bit << 1U))) {
        sw_i2c_stop();
        s_diag.last_status = 1U;
        s_diag.last_hal_err = 0x04U;
        return false;
    }
    if (!sw_i2c_write_byte(cmd_hi)) {
        sw_i2c_stop();
        s_diag.last_status = 1U;
        s_diag.last_hal_err = 0x11U;
        return false;
    }
    if (!sw_i2c_write_byte(cmd_lo)) {
        sw_i2c_stop();
        s_diag.last_status = 1U;
        s_diag.last_hal_err = 0x12U;
        return false;
    }
    sw_i2c_stop();

    HAL_Delay(20U);

    sw_i2c_start();
    if (!sw_i2c_write_byte((uint8_t)((addr_7bit << 1U) | 0x01U))) {
        sw_i2c_stop();
        s_diag.last_status = 2U;
        s_diag.last_hal_err = 0x04U;
        return false;
    }
    for (uint8_t i = 0U; i < 6U; i++) {
        rx[i] = sw_i2c_read_byte(i < 5U);
    }
    sw_i2c_stop();

    if (!SHT30_ParseRaw(rx, temp_c, humi_rh)) {
        s_diag.last_status = 3U;
        s_diag.last_hal_err = 0x00U;
        return false;
    }

    s_diag.detected_addr_7bit = addr_7bit;
    s_diag.last_status = 0U;
    s_diag.last_hal_err = 0U;
    return true;
}

static uint8_t sw_i2c_scan_first_addr(void)
{
    for (uint8_t addr = 0x08U; addr <= 0x77U; addr++) {
        sw_i2c_start();
        bool ack = sw_i2c_write_byte((uint8_t)(addr << 1U));
        sw_i2c_stop();
        if (ack) {
            return addr;
        }
    }
    return 0U;
}

bool SHT30_Read(float *temp_c, float *humi_rh)
{
    if (!s_sw_i2c_ready) {
        sw_i2c_init();
    }
    if (!sw_i2c_read_scl() || !sw_i2c_read_sda()) {
        sw_i2c_bus_clear();
    }

    uint8_t alt_addr = (s_active_addr_7bit == 0x44U) ? 0x45U : 0x44U;
    uint8_t candidates[2] = { s_active_addr_7bit, alt_addr };

    for (uint8_t i = 0U; i < 2U; i++) {
        uint8_t addr = candidates[i];
        /* 优先使用无时钟拉伸高重复性命令 0x24 0x00 */
        if (sht30_try_addr_cmd(addr, 0x24U, 0x00U, temp_c, humi_rh)) {
            s_active_addr_7bit = addr;
            return true;
        }
        /* 若地址已 ACK 但数据/CRC 异常，补试一次时钟拉伸命令 0x2C 0x06 */
        if (!(s_diag.last_status == 1U && s_diag.last_hal_err == 0x04U)) {
            if (sht30_try_addr_cmd(addr, 0x2CU, 0x06U, temp_c, humi_rh)) {
                s_active_addr_7bit = addr;
                return true;
            }
        }
    }

    s_diag.detected_addr_7bit = sw_i2c_scan_first_addr();
    return false;
}

#else

bool SHT30_Read(float *temp_c, float *humi_rh)
{
    uint8_t cmd[2] = { 0x24U, 0x00U };
    uint8_t rx[6] = { 0 };

    if (HAL_I2C_Master_Transmit(&hi2c1, SHT30_I2C_ADDR_8BIT, cmd, 2U, 50U) != HAL_OK) {
        s_diag.last_status = 1U;
        return false;
    }
    HAL_Delay(20U);
    if (HAL_I2C_Master_Receive(&hi2c1, SHT30_I2C_ADDR_8BIT, rx, 6U, 50U) != HAL_OK) {
        s_diag.last_status = 2U;
        return false;
    }
    if (!SHT30_ParseRaw(rx, temp_c, humi_rh)) {
        s_diag.last_status = 3U;
        return false;
    }
    s_diag.detected_addr_7bit = (uint8_t)(SHT30_I2C_ADDR_8BIT >> 1U);
    s_diag.last_status = 0U;
    return true;
}

#endif /* HOST_UNIT_TEST */
