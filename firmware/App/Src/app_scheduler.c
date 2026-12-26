#include "app_scheduler.h"
#include "app_comm.h"
#include "app_config.h"
#include "app_types.h"
#include "app_ui.h"
#include "alarm_engine.h"
#include "adc_sensors.h"
#include "bsp_board.h"
#include "bsp_soft_rtc.h"
#include "bsp_uart.h"
#include "esp8266.h"
#include "flash_ring_queue.h"
#include "mhz19c.h"
#include "pms5003.h"
#include "sensor_filter.h"
#include "sht30.h"
#include <string.h>

static SensorFilter_t s_filters[ENV_PARAM_COUNT];
static EnvSample_t    s_latest_sample;

static volatile uint16_t s_tick10ms_cnt = 0U;
static volatile uint8_t  s_flag_100ms = 0U;
static volatile uint8_t  s_flag_1s = 0U;

static uint16_t s_sec_report_cnt = 0U;
static bool     s_force_report = false;
static uint8_t  s_ui_dirty = 0U;
static uint8_t  s_report_due = 0U;
static uint8_t  s_in_bg_service = 0U;
#define NOISE_1S_BUF_CAP 10U
static float    s_noise_1s_buf[NOISE_1S_BUF_CAP];
static uint8_t  s_noise_1s_cnt = 0U;

static void render_ui_now(void)
{
    SystemStatus_t sys;
    memset(&sys, 0, sizeof(sys));
    AppComm_FillStatus(&sys);
    sys.warmup_active  = Warmup_IsActive() ? 1U : 0U;
    sys.warmup_rem_sec = Warmup_RemainingSec();
    sys.uptime_sec     = BSP_SoftRTC_GetUptimeSec();
    sys.unix_sec       = BSP_SoftRTC_GetTimestampSec();
    AppUI_Render(&s_latest_sample, &sys);
}

static void service_non_comm_tasks(void);

void AppScheduler_Init(void)
{
    BSP_Board_Init();
    BSP_UART_Init();
    BSP_SoftRTC_Init();

    for (uint8_t i = 0U; i < ENV_PARAM_COUNT; i++) {
        SensorFilter_Init(&s_filters[i]);
    }
    memset(&s_latest_sample, 0, sizeof(s_latest_sample));
    s_latest_sample.values[ENV_PARAM_TEMP]  = 24.0f;
    s_latest_sample.values[ENV_PARAM_HUMI]  = 50.0f;
    s_latest_sample.values[ENV_PARAM_PM25]  = 20.0f;
    s_latest_sample.values[ENV_PARAM_HCHO]  = 0.02f;
    s_latest_sample.values[ENV_PARAM_CO2]   = 450.0f;
    s_latest_sample.values[ENV_PARAM_NOISE] = 40.0f;

    Warmup_Init(SENSOR_WARMUP_SEC);
    AlarmEngine_InitDefault();
    (void)FlashQueue_Init();
    HAL_IWDG_Refresh(&hiwdg);
    (void)AlarmEngine_LoadFromFlash();

    PMS5003_Init();
    MHZ19C_Init();
    (void)MHZ19C_RequestRead();
    (void)ADC_Sensors_StartDMA();

    AppUI_Init();
    HAL_IWDG_Refresh(&hiwdg);
    AppComm_Init();
    ESP8266_SetIdleCallback(service_non_comm_tasks);

    s_ui_dirty = 0U;
    s_report_due = 0U;
    s_in_bg_service = 0U;
    s_noise_1s_cnt = 0U;

    /* 启动 10ms 定时器节拍并立即首帧刷新屏幕 */
    HAL_TIM_Base_Start_IT(&htim2);
    render_ui_now();
}

void AppScheduler_OnTim2Tick10ms(void)
{
    BSP_Keys_Scan10ms();
    s_tick10ms_cnt++;
    if ((s_tick10ms_cnt % 10U) == 0U) {
        s_flag_100ms = 1U;
    }
    if (s_tick10ms_cnt >= 100U) {
        s_tick10ms_cnt = 0U;
        s_flag_1s = 1U;
    }
}

static bool handle_keys(void)
{
    bool handled = false;
    KeyEvent_t ev;
    while (BSP_Keys_PopEvent(&ev)) {
        handled = true;
        if (ev.id == KEY_ID_K4 && AppUI_GetPage() != UI_PAGE_THRESHOLD) {
            if (ev.action == KEY_ACT_SHORT_PRESS) {
                if (AlarmEngine_GetOverallLevel() != ALARM_LEVEL_NONE) {
                    AlarmEngine_Mute();
                } else {
                    s_force_report = true;
                }
            } else if (ev.action == KEY_ACT_LONG_PRESS) {
                s_force_report = true;
            }
            continue;
        }
        AppUI_HandleKey(&ev);
    }
    return handled;
}

static void sample_fast_1s_noise(void)
{
    float noise = 0.0f;
    uint8_t cnt = s_noise_1s_cnt;
    s_noise_1s_cnt = 0U;

    if (cnt > 0U) {
        /* 升序排序后去掉最高 2 个（屏蔽 ESP8266 Wi-Fi 射频电源毛刺）与最低 2 个求截尾均值 */
        for (uint8_t i = 1U; i < cnt; i++) {
            float key = s_noise_1s_buf[i];
            int8_t j = (int8_t)i - 1;
            while (j >= 0 && s_noise_1s_buf[j] > key) {
                s_noise_1s_buf[j + 1] = s_noise_1s_buf[j];
                j--;
            }
            s_noise_1s_buf[j + 1] = key;
        }
        uint8_t trim = (cnt >= 6U) ? 2U : ((cnt >= 3U) ? 1U : 0U);
        float sum = 0.0f;
        uint8_t keep = (uint8_t)(cnt - trim * 2U);
        for (uint8_t i = trim; i < (uint8_t)(cnt - trim); i++) {
            sum += s_noise_1s_buf[i];
        }
        noise = sum / (float)keep;
        s_latest_sample.values[ENV_PARAM_NOISE] = SensorFilter_Update(&s_filters[ENV_PARAM_NOISE], noise);
        s_latest_sample.valid_mask |= (1U << ENV_PARAM_NOISE);
    } else if (ADC_Sensors_ReadNoise(&noise)) {
        s_latest_sample.values[ENV_PARAM_NOISE] = SensorFilter_Update(&s_filters[ENV_PARAM_NOISE], noise);
        s_latest_sample.valid_mask |= (1U << ENV_PARAM_NOISE);
    }
}

static void sample_1s_sensors(void)
{
    float t = 0.0f, h = 0.0f;
    if (SHT30_Read(&t, &h)) {
        s_latest_sample.values[ENV_PARAM_TEMP] = SensorFilter_Update(&s_filters[ENV_PARAM_TEMP], t);
        s_latest_sample.values[ENV_PARAM_HUMI] = SensorFilter_Update(&s_filters[ENV_PARAM_HUMI], h);
        s_latest_sample.valid_mask |= (1U << ENV_PARAM_TEMP) | (1U << ENV_PARAM_HUMI);
    }

    uint16_t pm25 = 0U;
    if (PMS5003_Poll(&pm25)) {
        s_latest_sample.values[ENV_PARAM_PM25] = SensorFilter_Update(&s_filters[ENV_PARAM_PM25], (float)pm25);
        s_latest_sample.valid_mask |= (1U << ENV_PARAM_PM25);
    }

    float hcho = 0.0f;
    float cur_temp = s_latest_sample.values[ENV_PARAM_TEMP];
    if (ADC_Sensors_ReadHcho(cur_temp, &hcho)) {
        s_latest_sample.values[ENV_PARAM_HCHO] = SensorFilter_Update(&s_filters[ENV_PARAM_HCHO], hcho);
        s_latest_sample.valid_mask |= (1U << ENV_PARAM_HCHO);
    }

    uint16_t co2 = 0U;
    if (MHZ19C_Poll(&co2)) {
        s_latest_sample.values[ENV_PARAM_CO2] = SensorFilter_Update(&s_filters[ENV_PARAM_CO2], (float)co2);
        s_latest_sample.valid_mask |= (1U << ENV_PARAM_CO2);
    }
    (void)MHZ19C_RequestRead();
}

static void service_non_comm_tasks(void)
{
    if (s_in_bg_service) {
        HAL_IWDG_Refresh(&hiwdg);
        return;
    }
    s_in_bg_service = 1U;

    /* 1. 持续排空传感器串口流，防止溢出丢帧（此处不读 ESP8266 串口，避免与 wait_at_response 争抢） */
    uint16_t dummy_pm = 0U;
    uint16_t dummy_co2 = 0U;
    (void)PMS5003_Poll(&dummy_pm);
    (void)MHZ19C_Poll(&dummy_co2);

    /* 2. 处理按键事件并标记界面立即重绘 */
    if (handle_keys()) {
        s_ui_dirty = 1U;
    }

    /* 3. 100ms 声光报警节拍 + 噪声峰值捕获 */
    if (s_flag_100ms) {
        s_flag_100ms = 0U;
        float n = 0.0f;
        if (ADC_Sensors_ReadNoise(&n)) {
            if (s_noise_1s_cnt < NOISE_1S_BUF_CAP) {
                s_noise_1s_buf[s_noise_1s_cnt++] = n;
            }
        }
        const ThresholdConfig_t *cfg = AlarmEngine_GetConfig();
        BSP_AlarmIO_Update100ms(AlarmEngine_GetOverallLevel(),
                                cfg->buzzer_enabled != 0U,
                                AlarmEngine_IsMuted());
    }

    /* 4. 1s 调度任务（RTC、预热、噪声采样、10s 防误报引擎、上报触发、界面刷新） */
    if (s_flag_1s) {
        s_flag_1s = 0U;

        BSP_SoftRTC_Tick1s();
        Warmup_Tick1s();
        BSP_LED_RunToggle();

        sample_fast_1s_noise();
        sample_1s_sensors();

        bool warmup = Warmup_IsActive();
        s_latest_sample.timestamp_sec = BSP_SoftRTC_GetTimestampSec();
        s_latest_sample.warmup_active = warmup ? 1U : 0U;
        s_latest_sample.alarm_level   = (uint8_t)AlarmEngine_Evaluate1s(&s_latest_sample, warmup);

        const ThresholdConfig_t *cfg = AlarmEngine_GetConfig();
        uint16_t rep_int = (cfg->report_interval_sec >= 2U) ? cfg->report_interval_sec : DEFAULT_REPORT_INTERVAL_SEC;

        s_sec_report_cnt++;
        if (s_sec_report_cnt >= rep_int || s_force_report) {
            s_report_due = 1U;
        }
        s_ui_dirty = 1U;
    }

    if (s_ui_dirty) {
        s_ui_dirty = 0U;
        render_ui_now();
    }

    HAL_IWDG_Refresh(&hiwdg);
    s_in_bg_service = 0U;
}

void AppScheduler_LoopOnce(void)
{
    /* 1. 排空 ESP8266 异步 URC */
    ESP8266_ProcessURC();

    /* 2. 执行传感器、按键、声光报警与 UI 刷新 */
    service_non_comm_tasks();

    /* 3. 周期上报或手动立即上报 */
    if (s_report_due) {
        s_report_due = 0U;
        s_sec_report_cnt = 0U;
        s_force_report = false;
        (void)AppComm_ReportSample(&s_latest_sample);
    }

    /* 4. 推进通信状态机与 Flash 断网补传 */
    AppComm_TaskStep();

    /* 5. 刷新看门狗 */
    HAL_IWDG_Refresh(&hiwdg);
}
