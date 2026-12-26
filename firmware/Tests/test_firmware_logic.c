#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <string.h>

#include "main.h"
#include "app_config.h"
#include "app_types.h"
#include "bsp_board.h"
#include "bsp_uart.h"
#include "bsp_soft_rtc.h"
#include "sht30.h"
#include "pms5003.h"
#include "mhz19c.h"
#include "adc_sensors.h"
#include "w25q64.h"
#include "esp8266.h"
#include "sensor_filter.h"
#include "alarm_engine.h"
#include "flash_ring_queue.h"
#include "cloud_protocol.h"
#include "app_ui.h"
#include "app_comm.h"
#include "app_scheduler.h"

/* ============================================================================
 * HAL Mock 实现（含 SPI1 TFT_CS & FLASH_CS 双片选互斥冲突检测）
 * ==========================================================================*/
ADC_HandleTypeDef  hadc1;
DMA_HandleTypeDef  hdma_adc1;
I2C_HandleTypeDef  hi2c1;
SPI_HandleTypeDef  hspi1;
TIM_HandleTypeDef  htim2;
UART_HandleTypeDef huart1;
UART_HandleTypeDef huart2;
UART_HandleTypeDef huart3;
IWDG_HandleTypeDef hiwdg;

static uint32_t s_mock_tick_ms = 0U;
static GPIO_PinState s_tft_cs_state = GPIO_PIN_SET;
static GPIO_PinState s_flash_cs_state = GPIO_PIN_SET;
static uint32_t s_cs_conflict_count = 0U;
static GPIO_PinState s_key_states[4] = {
    GPIO_PIN_SET, GPIO_PIN_SET, GPIO_PIN_SET, GPIO_PIN_SET
};

static char s_uart1_tx_capture[2048];
static size_t s_uart1_tx_len = 0U;
static uint32_t s_iwdg_refresh_cnt = 0U;
static uint32_t s_idle_cb_cnt = 0U;

static void mock_idle_cb(void)
{
    s_idle_cb_cnt++;
}

void HostMock_Reset(void)
{
    s_mock_tick_ms = 0U;
    s_tft_cs_state = GPIO_PIN_SET;
    s_flash_cs_state = GPIO_PIN_SET;
    s_cs_conflict_count = 0U;
    s_iwdg_refresh_cnt = 0U;
    s_idle_cb_cnt = 0U;
    for (int i = 0; i < 4; i++) {
        s_key_states[i] = GPIO_PIN_SET;
    }
    s_uart1_tx_len = 0U;
    s_uart1_tx_capture[0] = '\0';
}

void HostMock_SetTick(uint32_t ms) { s_mock_tick_ms = ms; }
void HostMock_AdvanceTick(uint32_t ms) { s_mock_tick_ms += ms; }
uint32_t HostMock_GetCsConflictCount(void) { return s_cs_conflict_count; }

void HostMock_SetKeyState(GPIO_TypeDef *port, uint16_t pin, GPIO_PinState state)
{
    if (port == KEY1_GPIO_Port && pin == KEY1_Pin) s_key_states[0] = state;
    else if (port == KEY2_GPIO_Port && pin == KEY2_Pin) s_key_states[1] = state;
    else if (port == KEY3_GPIO_Port && pin == KEY3_Pin) s_key_states[2] = state;
    else if (port == KEY4_GPIO_Port && pin == KEY4_Pin) s_key_states[3] = state;
}

uint32_t HAL_GetTick(void) { return s_mock_tick_ms; }
void HAL_Delay(uint32_t delay_ms) { s_mock_tick_ms += delay_ms; }

void HAL_GPIO_WritePin(GPIO_TypeDef *port, uint16_t pin, GPIO_PinState state)
{
    if (port == TFT_CS_GPIO_Port && pin == TFT_CS_Pin) {
        s_tft_cs_state = state;
    } else if (port == FLASH_CS_GPIO_Port && pin == FLASH_CS_Pin) {
        s_flash_cs_state = state;
    }
    if (s_tft_cs_state == GPIO_PIN_RESET && s_flash_cs_state == GPIO_PIN_RESET) {
        s_cs_conflict_count++;
    }
}

void HAL_GPIO_TogglePin(GPIO_TypeDef *port, uint16_t pin)
{
    (void)port;
    (void)pin;
}

GPIO_PinState HAL_GPIO_ReadPin(GPIO_TypeDef *port, uint16_t pin)
{
    if (port == KEY1_GPIO_Port && pin == KEY1_Pin) return s_key_states[0];
    if (port == KEY2_GPIO_Port && pin == KEY2_Pin) return s_key_states[1];
    if (port == KEY3_GPIO_Port && pin == KEY3_Pin) return s_key_states[2];
    if (port == KEY4_GPIO_Port && pin == KEY4_Pin) return s_key_states[3];
    return GPIO_PIN_SET;
}

HAL_StatusTypeDef HAL_I2C_Master_Transmit(I2C_HandleTypeDef *hi2c, uint16_t dev_addr, uint8_t *pData, uint16_t size, uint32_t timeout)
{
    (void)hi2c; (void)dev_addr; (void)pData; (void)size; (void)timeout;
    return HAL_OK;
}

HAL_StatusTypeDef HAL_I2C_Master_Receive(I2C_HandleTypeDef *hi2c, uint16_t dev_addr, uint8_t *pData, uint16_t size, uint32_t timeout)
{
    (void)hi2c; (void)dev_addr; (void)pData; (void)size; (void)timeout;
    return HAL_OK;
}

HAL_StatusTypeDef HAL_SPI_Transmit(SPI_HandleTypeDef *hspi, uint8_t *pData, uint16_t size, uint32_t timeout)
{
    (void)hspi; (void)pData; (void)size; (void)timeout;
    return HAL_OK;
}

HAL_StatusTypeDef HAL_SPI_Receive(SPI_HandleTypeDef *hspi, uint8_t *pData, uint16_t size, uint32_t timeout)
{
    (void)hspi; (void)pData; (void)size; (void)timeout;
    return HAL_OK;
}

HAL_StatusTypeDef HAL_SPI_TransmitReceive(SPI_HandleTypeDef *hspi, uint8_t *pTxData, uint8_t *pRxData, uint16_t size, uint32_t timeout)
{
    (void)hspi; (void)pTxData; (void)pRxData; (void)size; (void)timeout;
    return HAL_OK;
}

HAL_StatusTypeDef HAL_UART_Transmit(UART_HandleTypeDef *huart, uint8_t *pData, uint16_t size, uint32_t timeout)
{
    (void)timeout;
    if (huart == &huart1 && pData != NULL) {
        size_t copy_len = size;
        if (s_uart1_tx_len + copy_len >= sizeof(s_uart1_tx_capture)) {
            copy_len = sizeof(s_uart1_tx_capture) - 1U - s_uart1_tx_len;
        }
        memcpy(&s_uart1_tx_capture[s_uart1_tx_len], pData, copy_len);
        s_uart1_tx_len += copy_len;
        s_uart1_tx_capture[s_uart1_tx_len] = '\0';
    }
    return HAL_OK;
}

HAL_StatusTypeDef HAL_ADCEx_Calibration_Start(ADC_HandleTypeDef *hadc) { (void)hadc; return HAL_OK; }
HAL_StatusTypeDef HAL_ADC_Start_DMA(ADC_HandleTypeDef *hadc, uint32_t *pData, uint32_t length) { (void)hadc; (void)pData; (void)length; return HAL_OK; }
HAL_StatusTypeDef HAL_TIM_Base_Start_IT(TIM_HandleTypeDef *htim) { (void)htim; return HAL_OK; }
HAL_StatusTypeDef HAL_IWDG_Refresh(IWDG_HandleTypeDef *hiwdg)
{
    (void)hiwdg;
    s_iwdg_refresh_cnt++;
    return HAL_OK;
}

/* ============================================================================
 * 单元测试用例
 * ==========================================================================*/
static void test_sht30_crc_and_parse(void)
{
    /* SHT30 数据手册典型报文：BE EF -> CRC, 约 25.0C / 50.0%RH */
    uint16_t raw_t = (uint16_t)((25.0f + 45.0f) / 175.0f * 65535.0f + 0.5f);
    uint16_t raw_h = (uint16_t)(50.0f / 100.0f * 65535.0f + 0.5f);
    uint8_t buf[6];
    buf[0] = (uint8_t)(raw_t >> 8U);
    buf[1] = (uint8_t)(raw_t & 0xFFU);
    buf[2] = SHT30_CalcCRC8(&buf[0], 2U);
    buf[3] = (uint8_t)(raw_h >> 8U);
    buf[4] = (uint8_t)(raw_h & 0xFFU);
    buf[5] = SHT30_CalcCRC8(&buf[3], 2U);

    float t = 0.0f, h = 0.0f;
    assert(SHT30_ParseRaw(buf, &t, &h) == true);
    assert(fabsf(t - 25.0f) < 0.05f);
    assert(fabsf(h - 50.0f) < 0.05f);

    /* 损坏 CRC 应被拒绝 */
    buf[2] ^= 0x01U;
    assert(SHT30_ParseRaw(buf, &t, &h) == false);
    printf("[PASS] test_sht30_crc_and_parse\n");
}

static void test_pms5003_stream_parser(void)
{
    uint8_t frame[PMS5003_FRAME_LEN] = {0};
    frame[0] = 0x42U;
    frame[1] = 0x4DU;
    frame[2] = 0x00U;
    frame[3] = 28U;
    /* pm2_5_atm 在字节 12..13，设 37 ug/m3 */
    frame[12] = 0x00U;
    frame[13] = 37U;
    uint16_t sum = 0U;
    for (int i = 0; i < 30; i++) {
        sum = (uint16_t)(sum + frame[i]);
    }
    frame[30] = (uint8_t)(sum >> 8U);
    frame[31] = (uint8_t)(sum & 0xFFU);

    PMS5003_Parser_t parser;
    PMS5003_ParserInit(&parser);
    PMS5003_Data_t out;

    /* 先喂入杂散字节 */
    assert(PMS5003_FeedByte(&parser, 0xAAU, &out) == false);
    assert(PMS5003_FeedByte(&parser, 0x42U, &out) == false);
    assert(PMS5003_FeedByte(&parser, 0x99U, &out) == false);

    bool ok = false;
    for (uint32_t i = 0U; i < PMS5003_FRAME_LEN; i++) {
        ok = PMS5003_FeedByte(&parser, frame[i], &out);
    }
    assert(ok == true);
    assert(out.pm2_5_atm == 37U);

    /* 篡改校验和应拒收 */
    frame[31] ^= 0xFFU;
    ok = false;
    for (uint32_t i = 0U; i < PMS5003_FRAME_LEN; i++) {
        ok = PMS5003_FeedByte(&parser, frame[i], &out);
    }
    assert(ok == false);
    printf("[PASS] test_pms5003_stream_parser\n");
}

static void test_mhz19c_parser(void)
{
    uint8_t frame[MHZ19C_FRAME_LEN] = {
        0xFFU, 0x86U, 0x03U, 0x5CU, 0x40U, 0x00U, 0x00U, 0x00U, 0x00U
    }; /* 0x035C = 860 ppm */
    frame[8] = MHZ19C_CalcChecksum(frame);

    MHZ19C_Parser_t p;
    MHZ19C_ParserInit(&p);
    uint16_t co2 = 0U;
    bool ok = false;
    for (uint32_t i = 0U; i < MHZ19C_FRAME_LEN; i++) {
        ok = MHZ19C_FeedByte(&p, frame[i], &co2);
    }
    assert(ok == true);
    assert(co2 == 860U);

    frame[8] ^= 0x55U;
    ok = false;
    for (uint32_t i = 0U; i < MHZ19C_FRAME_LEN; i++) {
        ok = MHZ19C_FeedByte(&p, frame[i], &co2);
    }
    assert(ok == false);
    printf("[PASS] test_mhz19c_parser\n");
}

static void test_adc_sensors_math(void)
{
    /* ZE08-CH2O: 0.4V -> 0.000 mg/m3; 1.0ppm -> 1.34 mg/m3 @20C */
    uint16_t adc_zero = (uint16_t)(ZE08_ZERO_V / ZE08_VREF_V * ADC_RESOLUTION_MAX + 0.5f);
    assert(ADC_CalcHchoMgM3(adc_zero, 20.0f) < 0.01f);

    float v_1ppm = ZE08_ZERO_V + (1.0f / ZE08_MAX_PPM) * ZE08_SPAN_V;
    uint16_t adc_mid = (uint16_t)(v_1ppm / ZE08_VREF_V * ADC_RESOLUTION_MAX + 0.5f);
    float mg = ADC_CalcHchoMgM3(adc_mid, 20.0f);
    assert(fabsf(mg - 1.34f) < 0.02f);

    /* MAX9814: 在 1.25V 直流偏置上叠加低幅与高幅交流，高幅 dB 应显著更高 */
    uint16_t buf_low[64];
    uint16_t buf_high[64];
    for (int i = 0; i < 32; i++) {
        float sign = (i % 2 == 0) ? 1.0f : -1.0f;
        float v_low = 1.25f + sign * 0.00631f;
        float v_high = 1.25f + sign * 0.0631f; /* +20 dB */
        buf_low[i * 2] = 0;
        buf_low[i * 2 + 1] = (uint16_t)(v_low / 3.3f * 4095.0f + 0.5f);
        buf_high[i * 2] = 0;
        buf_high[i * 2 + 1] = (uint16_t)(v_high / 3.3f * 4095.0f + 0.5f);
    }
    float db_low = ADC_CalcNoiseDbA(buf_low, 32U);
    float db_high = ADC_CalcNoiseDbA(buf_high, 32U);
    assert(fabsf((db_high - db_low) - 20.0f) < 1.0f);
    printf("[PASS] test_adc_sensors_math (db_low=%.1f, db_high=%.1f)\n", db_low, db_high);
}

static void test_filter_and_10s_alarm_fsm(void)
{
    SensorFilter_t f;
    SensorFilter_Init(&f);
    /* 注入正常值 + 1 个极大毛刺，3 点中值滤波应彻底屏蔽 999.0 */
    (void)SensorFilter_Update(&f, 24.0f);
    (void)SensorFilter_Update(&f, 999.0f);
    float out = SensorFilter_Update(&f, 24.2f);
    assert(fabsf(out - 24.2f) < 0.05f);

    AlarmEngine_InitDefault();
    EnvSample_t s;
    memset(&s, 0, sizeof(s));
    s.valid_mask = 0x3FU;
    s.values[ENV_PARAM_TEMP]  = 24.0f;
    s.values[ENV_PARAM_HUMI]  = 50.0f;
    s.values[ENV_PARAM_PM25]  = 25.0f;
    s.values[ENV_PARAM_HCHO]  = 0.150f; /* 二级超标 */
    s.values[ENV_PARAM_CO2]   = 1800.0f;/* 二级超标 */
    s.values[ENV_PARAM_NOISE] = 45.0f;

    /* 1. 预热期内屏蔽甲醛/CO2 误报 */
    for (int i = 0; i < 15; i++) {
        assert(AlarmEngine_Evaluate1s(&s, true) == ALARM_LEVEL_NONE);
    }

    /* 2. 预热结束：PM2.5 连续 9 秒越限，第 10 秒回落 -> 0 误报 */
    s.values[ENV_PARAM_HCHO] = 0.03f;
    s.values[ENV_PARAM_CO2]  = 800.0f;
    s.values[ENV_PARAM_PM25] = 85.0f;
    for (int i = 0; i < 9; i++) {
        assert(AlarmEngine_Evaluate1s(&s, false) == ALARM_LEVEL_NONE);
    }
    s.values[ENV_PARAM_PM25] = 30.0f;
    assert(AlarmEngine_Evaluate1s(&s, false) == ALARM_LEVEL_NONE);
    assert(AlarmEngine_GetBreachSec(ENV_PARAM_PM25) == 0U);

    /* 3. 连续 10s 一级预警 -> 第 10 秒确认 L1 */
    s.values[ENV_PARAM_CO2] = 1200.0f;
    for (int i = 0; i < 9; i++) {
        assert(AlarmEngine_Evaluate1s(&s, false) == ALARM_LEVEL_NONE);
    }
    assert(AlarmEngine_Evaluate1s(&s, false) == ALARM_LEVEL_L1);

    /* 4. 手动消音后，若升级为 L2 应自动解除消音 */
    AlarmEngine_Mute();
    assert(AlarmEngine_IsMuted() == true);
    s.values[ENV_PARAM_CO2] = 1650.0f;
    for (int i = 0; i < 9; i++) {
        assert(AlarmEngine_Evaluate1s(&s, false) == ALARM_LEVEL_L1);
    }
    assert(AlarmEngine_Evaluate1s(&s, false) == ALARM_LEVEL_L2);
    assert(AlarmEngine_IsMuted() == false);

    printf("[PASS] test_filter_and_10s_alarm_fsm\n");
}

static void test_flash_queue_360_and_wraparound(void)
{
    W25Q64_MockResetAllFF();
    assert(FlashQueue_Init() == true);
    assert(FlashQueue_PendingCount() == 0U);

    /* 实验 3 场景：断网 30min 每 5s 产生 1 帧，共 360 帧（跨越 2.8 个 4KB 扇区） */
    for (uint32_t i = 0; i < 360U; i++) {
        EnvSample_t s;
        memset(&s, 0, sizeof(s));
        s.values[ENV_PARAM_TEMP]  = 24.5f;
        s.values[ENV_PARAM_HUMI]  = 51.2f;
        s.values[ENV_PARAM_PM25]  = (float)(20U + (i % 50U));
        s.values[ENV_PARAM_HCHO]  = 0.035f;
        s.values[ENV_PARAM_CO2]   = (float)(800U + i);
        s.values[ENV_PARAM_NOISE] = 45.0f;
        s.timestamp_sec = 1733664000UL + i * 5UL;
        assert(FlashQueue_Push(&s) == true);
    }
    assert(FlashQueue_PendingCount() == 360U);

    /* 模拟掉电重启，重新扫描 Flash 恢复读写指针与未补传条数 */
    assert(FlashQueue_Init() == true);
    assert(FlashQueue_PendingCount() == 360U);

    /* 模拟断网恢复后按顺序补传 360 条并逐条 Ack */
    for (uint32_t i = 0; i < 360U; i++) {
        EnvSample_t rec;
        uint32_t slot = 0U;
        assert(FlashQueue_PeekOldest(&rec, &slot) == true);
        assert(rec.timestamp_sec == 1733664000UL + i * 5UL);
        assert((uint16_t)(rec.values[ENV_PARAM_CO2] + 0.5f) == (uint16_t)(800U + i));
        assert(FlashQueue_MarkAcked(slot) == true);
    }
    assert(FlashQueue_PendingCount() == 0U);

    /* 重启再次校验已全数标 Ack，无重复补传 */
    assert(FlashQueue_Init() == true);
    assert(FlashQueue_PendingCount() == 0U);

    /* 阈值配置扇区读写掉电持久化校验 */
    AlarmEngine_InitDefault();
    AlarmEngine_GetConfigMut()->params[ENV_PARAM_CO2].warn_max = 950.0f;
    assert(AlarmEngine_SaveToFlash() == true);
    AlarmEngine_InitDefault();
    assert(fabsf(AlarmEngine_GetConfig()->params[ENV_PARAM_CO2].warn_max - 1000.0f) < 0.1f);
    assert(AlarmEngine_LoadFromFlash() == true);
    assert(fabsf(AlarmEngine_GetConfig()->params[ENV_PARAM_CO2].warn_max - 950.0f) < 0.1f);

    printf("[PASS] test_flash_queue_360_and_wraparound\n");
}

static void test_sntp_and_cloud_protocol(void)
{
    uint32_t unix_sec = 0U;
    assert(BSP_SoftRTC_ParseSntpTime("+CIPSNTPTIME:Tue Dec 08 20:15:00 2026", 8, &unix_sec) == true);
    /* 2026-12-08 12:15:00 UTC 应大于 2024-01-01 且精确对齐 */
    assert(unix_sec > 1796000000UL && unix_sec < 1800000000UL);

    EnvSample_t s;
    memset(&s, 0, sizeof(s));
    s.values[ENV_PARAM_TEMP]  = 24.3f;
    s.values[ENV_PARAM_HUMI]  = 52.4f;
    s.values[ENV_PARAM_PM25]  = 28.0f;
    s.values[ENV_PARAM_HCHO]  = 0.034f;
    s.values[ENV_PARAM_CO2]   = 860.0f;
    s.values[ENV_PARAM_NOISE] = 44.5f;
    s.timestamp_sec = 1733664000UL;

    char json[512];
    int n1 = CloudProto_BuildHttpNotifyJson(json, sizeof(json), &s, true,
                                            APP_IOT_ID, APP_DEVICE_NAME, APP_PRODUCT_KEY);
    assert(n1 > 0);
    assert(strstr(json, "\"iotId\":\"onenet-a302-001\"") != NULL);
    assert(strstr(json, "\"timestamp\":1733664000000") != NULL);
    assert(strstr(json, "\"hcho\":0.034") != NULL);

    int n2 = CloudProto_BuildOneNetPostJson(json, sizeof(json), 42U, &s, true);
    assert(n2 > 0);
    assert(strstr(json, "\"version\":\"1.0\"") != NULL);
    assert(strstr(json, "\"co2\":{\"value\":860,\"time\":1733664000000}") != NULL);

    /* 解析 OneNET 平铺格式下行阈值指令 */
    AlarmEngine_InitDefault();
    const char *dl_flat = "{\"id\":\"1733664000001\",\"version\":\"1.0\","
                          "\"params\":{\"tempWarnHigh\":29.5,\"co2WarnHigh\":900,"
                          "\"co2AlarmHigh\":1400,\"reportInterval\":10}}";
    char msg_id[32] = {0};
    ThresholdConfig_t *cfg = AlarmEngine_GetConfigMut();
    assert(CloudProto_ParseDownlinkThreshold(dl_flat, cfg, msg_id, sizeof(msg_id)) == true);
    assert(strcmp(msg_id, "1733664000001") == 0);
    assert(fabsf(cfg->params[ENV_PARAM_TEMP].warn_max - 29.5f) < 0.01f);
    assert(fabsf(cfg->params[ENV_PARAM_CO2].warn_max - 900.0f) < 0.1f);
    assert(cfg->report_interval_sec == 10U);

    /* 解析后台 DeviceThresholdCmdDto 格式 */
    const char *dl_dto = "{\"id\":\"cmd-88\",\"functionId\":\"hcho\",\"warnMax\":0.05,\"alarmMax\":0.07,\"buzzerEnabled\":false}";
    assert(CloudProto_ParseDownlinkThreshold(dl_dto, cfg, msg_id, sizeof(msg_id)) == true);
    assert(strcmp(msg_id, "cmd-88") == 0);
    assert(fabsf(cfg->params[ENV_PARAM_HCHO].warn_max - 0.05f) < 0.001f);
    assert(fabsf(cfg->params[ENV_PARAM_HCHO].alarm_max - 0.07f) < 0.001f);
    assert(cfg->buzzer_enabled == 0U);

    char reply[128];
    assert(CloudProto_BuildOneNetSetReplyJson(reply, sizeof(reply), msg_id, 200, "success") > 0);
    assert(strstr(reply, "\"id\":\"cmd-88\",\"code\":200") != NULL);

    printf("[PASS] test_sntp_and_cloud_protocol\n");
}

static void test_spi_mutex_and_esp_urc(void)
{
    HostMock_Reset();
    BSP_Board_Init();
    BSP_SPI1_SelectTFT();
    BSP_SPI1_SelectFlash();
    BSP_SPI1_SelectTFT();
    BSP_SPI1_ReleaseTFT();
    assert(HostMock_GetCsConflictCount() == 0U);

    /* 验证 ESP8266 异步 URC +MQTTSUBRECV 捕获不会丢失 */
    BSP_UART_Init();
    const char *urc = "\r\n+MQTTSUBRECV:0,\"$sys/ONENET_ENV_STM32_V1/ENV-STM32-A302/thing/property/set\",48,{\"id\":\"99\",\"params\":{\"co2WarnHigh\":850}}\r\n";
    BSP_UART_RxBlockFromISR(BSP_UART_ESP8266, (const uint8_t *)urc, strlen(urc));

    char topic[128] = {0}, payload[256] = {0};
    assert(ESP8266_PollMqttMessage(topic, sizeof(topic), payload, sizeof(payload)) == true);
    assert(strstr(topic, "thing/property/set") != NULL);
    assert(strstr(payload, "\"co2WarnHigh\":850") != NULL);

    /* 验证原生 MQTT 3.1.1 二进制 +IPD PUBLISH 解码（含 0x00 高字节长度）与 post/reply 忽略 */
    ESP8266_SetMqttTcpModeForTest(true);
    const char *mtopic = "$sys/TEST_PRODUCT_ID/ENV-STM32-A302/thing/property/set";
    const char *mpay   = "{\"id\":\"77\",\"version\":\"1.0\",\"params\":{\"co2WarnHigh\":950}}";
    uint16_t mtlen = (uint16_t)strlen(mtopic);
    uint16_t mplen = (uint16_t)strlen(mpay);
    uint32_t mrem  = 2U + (uint32_t)mtlen + (uint32_t)mplen;
    uint8_t ipd_frame[256];
    size_t idx = 0U;
    ipd_frame[idx++] = 0x30U; /* PUBLISH QoS 0 */
    if (mrem < 128U) {
        ipd_frame[idx++] = (uint8_t)mrem;
    } else {
        ipd_frame[idx++] = (uint8_t)((mrem & 0x7FU) | 0x80U);
        ipd_frame[idx++] = (uint8_t)(mrem >> 7U);
    }
    ipd_frame[idx++] = (uint8_t)(mtlen >> 8U); /* 0x00 byte! */
    ipd_frame[idx++] = (uint8_t)(mtlen & 0xFFU);
    memcpy(&ipd_frame[idx], mtopic, mtlen); idx += mtlen;
    memcpy(&ipd_frame[idx], mpay, mplen);   idx += mplen;

    char ipd_hdr[32];
    int hlen = snprintf(ipd_hdr, sizeof(ipd_hdr), "\r\n+IPD,%u:", (unsigned int)idx);
    BSP_UART_RxBlockFromISR(BSP_UART_ESP8266, (const uint8_t *)ipd_hdr, (uint16_t)hlen);
    BSP_UART_RxBlockFromISR(BSP_UART_ESP8266, ipd_frame, (uint16_t)idx);

    memset(topic, 0, sizeof(topic));
    memset(payload, 0, sizeof(payload));
    assert(ESP8266_PollMqttMessage(topic, sizeof(topic), payload, sizeof(payload)) == true);
    assert(strcmp(topic, mtopic) == 0);
    assert(strcmp(payload, mpay) == 0);

    /* post/reply 应被忽略，不触发下行消息 */
    const char *rtopic = "$sys/TEST_PRODUCT_ID/ENV-STM32-A302/thing/property/post/reply";
    const char *rpay   = "{\"id\":\"1\",\"code\":200,\"msg\":\"success\"}";
    uint16_t rtlen = (uint16_t)strlen(rtopic);
    uint16_t rplen = (uint16_t)strlen(rpay);
    uint32_t rrem  = 2U + (uint32_t)rtlen + (uint32_t)rplen;
    idx = 0U;
    ipd_frame[idx++] = 0x30U;
    ipd_frame[idx++] = (uint8_t)rrem;
    ipd_frame[idx++] = (uint8_t)(rtlen >> 8U);
    ipd_frame[idx++] = (uint8_t)(rtlen & 0xFFU);
    memcpy(&ipd_frame[idx], rtopic, rtlen); idx += rtlen;
    memcpy(&ipd_frame[idx], rpay, rplen);   idx += rplen;
    hlen = snprintf(ipd_hdr, sizeof(ipd_hdr), "\r\n+IPD,%u:", (unsigned int)idx);
    BSP_UART_RxBlockFromISR(BSP_UART_ESP8266, (const uint8_t *)ipd_hdr, (uint16_t)hlen);
    BSP_UART_RxBlockFromISR(BSP_UART_ESP8266, ipd_frame, (uint16_t)idx);
    assert(ESP8266_PollMqttMessage(topic, sizeof(topic), payload, sizeof(payload)) == false);
    ESP8266_SetMqttTcpModeForTest(false);

    /* 验证 10ms 按键消抖状态机 */
    HostMock_SetKeyState(KEY1_GPIO_Port, KEY1_Pin, GPIO_PIN_RESET);
    BSP_Keys_Scan10ms();
    BSP_Keys_Scan10ms(); /* 达到 20ms 消抖确认按下 */
    HostMock_SetKeyState(KEY1_GPIO_Port, KEY1_Pin, GPIO_PIN_SET);
    BSP_Keys_Scan10ms();
    BSP_Keys_Scan10ms(); /* 确认释放产生短按事件 */
    KeyEvent_t ev;
    assert(BSP_Keys_PopEvent(&ev) == true);
    assert(ev.id == KEY_ID_K1 && ev.action == KEY_ACT_SHORT_PRESS);

    printf("[PASS] test_spi_mutex_and_esp_urc\n");
}

static void test_comm_nonblocking_and_ui_keys(void)
{
    HostMock_Reset();
    BSP_UART_Init();
    ESP8266_SetIdleCallback(mock_idle_cb);

    AppComm_Init();
    AppComm_TaskStep();

    SystemStatus_t sys;
    AppComm_FillStatus(&sys);
    assert(sys.comm_state == COMM_STATE_OFFLINE_BACKOFF);
    assert(s_iwdg_refresh_cnt > 0U);
    assert(s_idle_cb_cnt > 0U);

    /* 在 10s 退避窗口内不应立刻重试 Wi-Fi 连接 */
    uint32_t idle_before = s_idle_cb_cnt;
    HostMock_AdvanceTick(9999U);
    AppComm_TaskStep();
    AppComm_FillStatus(&sys);
    assert(sys.comm_state == COMM_STATE_OFFLINE_BACKOFF);
    assert(s_idle_cb_cnt == idle_before);

    /* 满 10s 后应仅做轻量 AT 探测并仍停留在退避态（不会跳进 15s WIFI_CONNECTING） */
    HostMock_AdvanceTick(2U);
    uint32_t tick_before = HAL_GetTick();
    AppComm_TaskStep();
    uint32_t probe_elapsed = HAL_GetTick() - tick_before;
    AppComm_FillStatus(&sys);
    assert(sys.comm_state == COMM_STATE_OFFLINE_BACKOFF);
    assert(probe_elapsed < 1000U);

    ESP8266_SetIdleCallback(NULL);

    /* 验证 K1 短按在 3 个界面间循环切换 */
    AppUI_Init();
    assert(AppUI_GetPage() == UI_PAGE_REALTIME);
    KeyEvent_t ev = { KEY_ID_K1, KEY_ACT_SHORT_PRESS };
    AppUI_HandleKey(&ev);
    assert(AppUI_GetPage() == UI_PAGE_THRESHOLD);
    AppUI_HandleKey(&ev);
    assert(AppUI_GetPage() == UI_PAGE_SYSTEM);
    AppUI_HandleKey(&ev);
    assert(AppUI_GetPage() == UI_PAGE_REALTIME);

    printf("[PASS] test_comm_nonblocking_and_ui_keys\n");
}

int main(void)
{
    test_sht30_crc_and_parse();
    test_pms5003_stream_parser();
    test_mhz19c_parser();
    test_adc_sensors_math();
    test_filter_and_10s_alarm_fsm();
    test_flash_queue_360_and_wraparound();
    test_sntp_and_cloud_protocol();
    test_spi_mutex_and_esp_urc();
    test_comm_nonblocking_and_ui_keys();
    printf("\nALL FIRMWARE UNIT TESTS PASSED!\n");
    return 0;
}
