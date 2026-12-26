#include "app_ui.h"
#include "app_comm.h"
#include "app_config.h"
#include "alarm_engine.h"
#include "cloud_protocol.h"
#include "sht30.h"
#include "st7735.h"
#include "w25q64.h"
#include <stdio.h>
#include <string.h>

static UiPage_t s_cur_page = UI_PAGE_REALTIME;
static UiPage_t s_drawn_page = UI_PAGE_COUNT;
static uint8_t  s_th_cursor = 0U; /* 0..11: 6 参数 * (warn_max / alarm_max) */
static uint8_t  s_th_dirty = 0U;

static uint16_t color_for_level(AlarmLevel_t lv)
{
    if (lv == ALARM_LEVEL_L2) {
        return COLOR_RED;
    }
    if (lv == ALARM_LEVEL_L1) {
        return COLOR_YELLOW;
    }
    return COLOR_GREEN;
}

static void adjust_selected_threshold(int8_t dir)
{
    static const float k_step[ENV_PARAM_COUNT] = {
        0.5f, 2.0f, 5.0f, 0.005f, 50.0f, 2.0f
    };
    ThresholdConfig_t *cfg = AlarmEngine_GetConfigMut();
    uint8_t p_idx = (uint8_t)(s_th_cursor / 2U);
    uint8_t is_alarm = (uint8_t)(s_th_cursor % 2U);
    if (p_idx >= ENV_PARAM_COUNT) {
        return;
    }
    float delta = k_step[p_idx] * (float)dir;
    if (is_alarm) {
        cfg->params[p_idx].alarm_max += delta;
        if (cfg->params[p_idx].alarm_max < cfg->params[p_idx].warn_max) {
            cfg->params[p_idx].alarm_max = cfg->params[p_idx].warn_max;
        }
    } else {
        cfg->params[p_idx].warn_max += delta;
        if (cfg->params[p_idx].warn_max < 0.0f) {
            cfg->params[p_idx].warn_max = 0.0f;
        }
        if (cfg->params[p_idx].alarm_max < cfg->params[p_idx].warn_max) {
            cfg->params[p_idx].alarm_max = cfg->params[p_idx].warn_max;
        }
    }
    s_th_dirty = 1U;
}

void AppUI_Init(void)
{
    ST7735_Init();
    s_cur_page = UI_PAGE_REALTIME;
    s_drawn_page = UI_PAGE_COUNT;
    s_th_cursor = 0U;
    s_th_dirty = 0U;
}

void AppUI_NextPage(void)
{
    if (s_cur_page == UI_PAGE_THRESHOLD && s_th_dirty) {
        (void)AlarmEngine_SaveToFlash();
        s_th_dirty = 0U;
    }
    s_cur_page = (UiPage_t)((s_cur_page + 1U) % UI_PAGE_COUNT);
}

UiPage_t AppUI_GetPage(void)
{
    return s_cur_page;
}

void AppUI_HandleKey(const KeyEvent_t *ev)
{
    if (ev == NULL) {
        return;
    }
    if (ev->id == KEY_ID_K1 && ev->action == KEY_ACT_SHORT_PRESS) {
        AppUI_NextPage();
        return;
    }

    if (s_cur_page == UI_PAGE_THRESHOLD) {
        if (ev->id == KEY_ID_K2 && ev->action == KEY_ACT_SHORT_PRESS) {
            adjust_selected_threshold(1);
        } else if (ev->id == KEY_ID_K3 && ev->action == KEY_ACT_SHORT_PRESS) {
            adjust_selected_threshold(-1);
        } else if (ev->id == KEY_ID_K2 && ev->action == KEY_ACT_LONG_PRESS) {
            s_th_cursor = (uint8_t)((s_th_cursor + 1U) % (ENV_PARAM_COUNT * 2U));
        } else if (ev->id == KEY_ID_K3 && ev->action == KEY_ACT_LONG_PRESS) {
            s_th_cursor = (uint8_t)((s_th_cursor + ENV_PARAM_COUNT * 2U - 1U) % (ENV_PARAM_COUNT * 2U));
        } else if (ev->id == KEY_ID_K4 && ev->action == KEY_ACT_SHORT_PRESS) {
            if (s_th_dirty) {
                (void)AlarmEngine_SaveToFlash();
                s_th_dirty = 0U;
            } else {
                s_th_cursor = (uint8_t)((s_th_cursor + 1U) % (ENV_PARAM_COUNT * 2U));
            }
        }
    }
}

static void render_top_bar(const SystemStatus_t *sys, const char *title)
{
    char line[24];
    const char *net = sys->cloud_connected ? "ON " : (sys->wifi_connected ? "WF " : "OFF");
    if (sys->warmup_active) {
        snprintf(line, sizeof(line), "%-8s %s W:%3us", title, net, (unsigned int)sys->warmup_rem_sec);
    } else {
        snprintf(line, sizeof(line), "%-8s %s Q:%4lu", title, net, (unsigned long)sys->flash_pending);
    }
    ST7735_DrawString(2U, 4U, line, COLOR_WHITE, COLOR_NAVY);
}

static void render_realtime_page(const EnvSample_t *sample, const SystemStatus_t *sys, bool full_redraw)
{
    if (full_redraw) {
        ST7735_FillScreen(COLOR_BLACK);
        ST7735_FillRect(0U, 0U, ST7735_WIDTH, 16U, COLOR_NAVY);
        ST7735_DrawHLine(0U, 16U, ST7735_WIDTH, COLOR_CYAN);
    }
    render_top_bar(sys, "ENV-MON");

    static const char *const k_labels[ENV_PARAM_COUNT] = {
        "TEMP", "HUMI", "PM25", "HCHO", "CO2 ", "NOIS"
    };
    static const char *const k_units[ENV_PARAM_COUNT] = {
        "C", "%", "ug", "mg", "ppm", "dB"
    };
    static const uint8_t k_dec[ENV_PARAM_COUNT] = { 1U, 1U, 0U, 3U, 0U, 1U };

    char val_s[12];
    char row[24];
    for (uint8_t i = 0U; i < ENV_PARAM_COUNT; i++) {
        uint16_t y = (uint16_t)(22U + i * 18U);
        AlarmLevel_t lv = AlarmEngine_GetParamLevel((EnvParamId_t)i);
        uint16_t fg = color_for_level(lv);
        if (sys->warmup_active && (i == ENV_PARAM_HCHO || i == ENV_PARAM_CO2)) {
            fg = COLOR_CYAN;
        }
        CloudProto_FormatFixed(val_s, sizeof(val_s), sample->values[i], k_dec[i]);
        snprintf(row, sizeof(row), "%-4s:%7s %-3s ", k_labels[i], val_s, k_units[i]);
        ST7735_DrawString(4U, y, row, fg, COLOR_BLACK);
    }

    AlarmLevel_t overall = AlarmEngine_GetOverallLevel();
    uint16_t banner_bg = COLOR_DARK_BG;
    const char *banner_txt = "STATUS: NORMAL       ";
    if (overall == ALARM_LEVEL_L2) {
        banner_bg = COLOR_RED;
        banner_txt = AlarmEngine_IsMuted() ? "ALARM L2 [MUTED]     " : "ALARM L2! CHECK AIR! ";
    } else if (overall == ALARM_LEVEL_L1) {
        banner_bg = COLOR_ORANGE;
        banner_txt = "WARN L1: VENTILATE   ";
    } else if (sys->warmup_active) {
        banner_bg = COLOR_NAVY;
        banner_txt = "WARMING UP HCHO/CO2  ";
    }
    ST7735_FillRect(0U, 134U, ST7735_WIDTH, 26U, banner_bg);
    ST7735_DrawString(2U, 143U, banner_txt, COLOR_WHITE, banner_bg);
}

static void render_threshold_page(const SystemStatus_t *sys, bool full_redraw)
{
    if (full_redraw) {
        ST7735_FillScreen(COLOR_BLACK);
        ST7735_FillRect(0U, 0U, ST7735_WIDTH, 16U, COLOR_NAVY);
    }
    render_top_bar(sys, "THRESH");

    const ThresholdConfig_t *cfg = AlarmEngine_GetConfig();
    static const char *const k_names[ENV_PARAM_COUNT] = {
        "TMP", "HUM", "PM ", "CH2", "CO2", "NOI"
    };
    static const uint8_t k_dec[ENV_PARAM_COUNT] = { 1U, 0U, 0U, 3U, 0U, 0U };

    char w_s[10], a_s[10], row[32];
    for (uint8_t i = 0U; i < ENV_PARAM_COUNT; i++) {
        uint16_t y = (uint16_t)(22U + i * 18U);
        CloudProto_FormatFixed(w_s, sizeof(w_s), cfg->params[i].warn_max, k_dec[i]);
        CloudProto_FormatFixed(a_s, sizeof(a_s), cfg->params[i].alarm_max, k_dec[i]);
        char mark = (s_th_cursor / 2U == i) ? ((s_th_cursor % 2U == 0U) ? 'W' : 'A') : ' ';
        uint16_t fg = (s_th_cursor / 2U == i) ? COLOR_YELLOW : COLOR_WHITE;
        snprintf(row, sizeof(row), "%c%s W:%-5.5s A:%-5.5s", mark, k_names[i], w_s, a_s);
        ST7735_DrawString(2U, y, row, fg, COLOR_BLACK);
    }

    const char *hint = s_th_dirty ? "K4:SAVE  K2+/K3-     " : "K2/K3:ADJ  HOLD:NEXT ";
    ST7735_FillRect(0U, 136U, ST7735_WIDTH, 24U, COLOR_DARK_BG);
    ST7735_DrawString(2U, 144U, hint, COLOR_CYAN, COLOR_DARK_BG);
}

static void render_system_page(const SystemStatus_t *sys, bool full_redraw)
{
    if (full_redraw) {
        ST7735_FillScreen(COLOR_BLACK);
        ST7735_FillRect(0U, 0U, ST7735_WIDTH, 16U, COLOR_NAVY);
    }
    render_top_bar(sys, "SYS-INF");

    char line[24];
#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
    ST7735_DrawString(4U, 22U, "MODE: OneNET MQTT    ", COLOR_GREEN, COLOR_BLACK);
    snprintf(line, sizeof(line), "HOST:%-15s", ONENET_MQTT_HOST);
#else
    snprintf(line, sizeof(line), "MODE:HTTP E:%u S:%u    ",
             AppComm_IsEspReady() ? 1U : 0U,
             (unsigned int)sys->comm_state);
    ST7735_DrawString(4U, 22U, line, COLOR_CYAN, COLOR_BLACK);
    snprintf(line, sizeof(line), "HOST:%-15s", AppComm_GetActiveHost());
#endif
    ST7735_DrawString(4U, 36U, line, COLOR_WHITE, COLOR_BLACK);

    snprintf(line, sizeof(line), "DEV :%-15s", APP_DEVICE_NAME);
    ST7735_DrawString(4U, 50U, line, COLOR_WHITE, COLOR_BLACK);

    snprintf(line, sizeof(line), "TX:%-5lu OK:%-5lu   ",
             (unsigned long)sys->tx_packets, (unsigned long)sys->tx_ok_packets);
    ST7735_DrawString(4U, 66U, line, COLOR_GREEN, COLOR_BLACK);

    snprintf(line, sizeof(line), "ERR:%-4lu CMD:%-4lu   ",
             (unsigned long)sys->tx_fail_packets, (unsigned long)sys->rx_cmd_count);
    ST7735_DrawString(4U, 80U, line, COLOR_YELLOW, COLOR_BLACK);

    snprintf(line, sizeof(line), "FQ:%-4lu ID:%06lX   ",
             (unsigned long)sys->flash_pending,
             (unsigned long)W25Q64_GetCachedJedecID());
    ST7735_DrawString(4U, 96U, line, COLOR_CYAN, COLOR_BLACK);

    snprintf(line, sizeof(line), "UP:%6lus RTC:%s   ",
             (unsigned long)sys->uptime_sec, sys->rtc_synced ? "OK" : "--");
    ST7735_DrawString(4U, 112U, line, COLOR_WHITE, COLOR_BLACK);

    SHT30_Diag_t sht_d;
    SHT30_GetDiag(&sht_d);
    snprintf(line, sizeof(line), "SHT:%02X ST:%u E:%02X    ",
             (unsigned int)sht_d.detected_addr_7bit,
             (unsigned int)sht_d.last_status,
             (unsigned int)sht_d.last_hal_err);
    ST7735_DrawString(4U, 126U, line, COLOR_CYAN, COLOR_BLACK);

    snprintf(line, sizeof(line), "VER:%s  K1:NEXT  ", APP_FW_VERSION);
    ST7735_DrawString(4U, 142U, line, COLOR_GRAY, COLOR_BLACK);
}

void AppUI_Render(const EnvSample_t *sample, const SystemStatus_t *sys)
{
    if (sample == NULL || sys == NULL) {
        return;
    }
    bool full_redraw = (s_drawn_page != s_cur_page);
    s_drawn_page = s_cur_page;

    if (s_cur_page == UI_PAGE_REALTIME) {
        render_realtime_page(sample, sys, full_redraw);
    } else if (s_cur_page == UI_PAGE_THRESHOLD) {
        render_threshold_page(sys, full_redraw);
    } else {
        render_system_page(sys, full_redraw);
    }
}
