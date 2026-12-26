#include "app_comm.h"
#include "app_config.h"
#include "alarm_engine.h"
#include "bsp_soft_rtc.h"
#include "cloud_protocol.h"
#include "esp8266.h"
#include "flash_ring_queue.h"
#include <stdio.h>
#include <string.h>

typedef struct {
    const char *ssid;
    const char *password;
    const char *http_host;
} WifiProfile_t;

static const WifiProfile_t s_wifi_profiles[2] = {
    { APP_WIFI_SSID,     APP_WIFI_PASSWORD,     BACKEND_HTTP_HOST },
    { APP_WIFI_ALT_SSID, APP_WIFI_ALT_PASSWORD, BACKEND_HTTP_ALT_HOST }
};

static CommState_t s_state = COMM_STATE_INIT;
static uint32_t    s_state_ts_ms = 0U;
static uint8_t     s_profile_idx = 0U;
#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
static uint32_t    s_msg_id = 1U;
static uint32_t    s_last_mqtt_io_ms = 0U;
#endif
static uint32_t    s_tx_packets = 0U;
static uint32_t    s_tx_ok = 0U;
static uint32_t    s_tx_fail = 0U;
static uint32_t    s_rx_cmd = 0U;
static uint8_t     s_wifi_ok = 0U;
static uint8_t     s_cloud_ok = 0U;
static uint8_t     s_esp_ready = 0U;

static char s_tx_json[512];
#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
static char s_topic_post[128];
static char s_topic_set[128];
static char s_topic_set_reply[128];
#endif

static bool publish_sample_over_network(const EnvSample_t *sample, bool is_backfill)
{
    bool rtc_synced = BSP_SoftRTC_IsSynced();
    (void)is_backfill;

#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
    int len = CloudProto_BuildOneNetPostJson(s_tx_json, sizeof(s_tx_json), s_msg_id++, sample, rtc_synced);
    if (len <= 0 || (size_t)len >= sizeof(s_tx_json)) {
        return false;
    }
    bool ok = ESP8266_MqttPublishRaw(s_topic_post, s_tx_json, (uint16_t)len, 0U);
    if (ok) {
        s_last_mqtt_io_ms = HAL_GetTick();
    }
    return ok;
#else
    int len = CloudProto_BuildHttpNotifyJson(s_tx_json, sizeof(s_tx_json), sample, rtc_synced,
                                             APP_IOT_ID, APP_DEVICE_NAME, APP_PRODUCT_KEY);
    if (len <= 0 || (size_t)len >= sizeof(s_tx_json)) {
        return false;
    }
    return ESP8266_HttpPostJson(s_wifi_profiles[s_profile_idx].http_host,
                                BACKEND_HTTP_PORT, BACKEND_HTTP_PATH,
                                s_tx_json, NULL, 0U);
#endif
}

static void process_downlink_commands(void)
{
#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
    static char s_dl_topic[128];
    static char s_dl_payload[512];
    while (ESP8266_PollMqttMessage(s_dl_topic, sizeof(s_dl_topic), s_dl_payload, sizeof(s_dl_payload))) {
        char msg_id[32] = {0};
        ThresholdConfig_t *cfg = AlarmEngine_GetConfigMut();
        if (CloudProto_ParseDownlinkThreshold(s_dl_payload, cfg, msg_id, sizeof(msg_id))) {
            s_rx_cmd++;
            (void)AlarmEngine_SaveToFlash();
            char reply[128];
            int rlen = CloudProto_BuildOneNetSetReplyJson(reply, sizeof(reply), msg_id, 200, "success");
            if (rlen > 0 && (size_t)rlen < sizeof(reply)) {
                (void)ESP8266_MqttPublishRaw(s_topic_set_reply, reply, (uint16_t)rlen, 0U);
            }
        }
    }
#endif
}

static void process_flash_backfill(void)
{
    if (s_state != COMM_STATE_ONLINE || FlashQueue_PendingCount() == 0U) {
        return;
    }

    for (uint8_t i = 0U; i < FLASH_BACKFILL_BATCH_SIZE; i++) {
        EnvSample_t old_sample;
        uint32_t slot = 0U;
        if (!FlashQueue_PeekOldest(&old_sample, &slot)) {
            break;
        }
        s_tx_packets++;
        if (publish_sample_over_network(&old_sample, true)) {
            s_tx_ok++;
            (void)FlashQueue_MarkAcked(slot);
        } else {
            s_tx_fail++;
            s_cloud_ok = 0U;
            s_state = COMM_STATE_OFFLINE_BACKOFF;
            s_state_ts_ms = HAL_GetTick();
            break;
        }
    }
}

void AppComm_Init(void)
{
#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
    snprintf(s_topic_post, sizeof(s_topic_post),
             "$sys/%s/%s/thing/property/post", ONENET_PRODUCT_ID, APP_DEVICE_NAME);
    snprintf(s_topic_set, sizeof(s_topic_set),
             "$sys/%s/%s/thing/property/set", ONENET_PRODUCT_ID, APP_DEVICE_NAME);
    snprintf(s_topic_set_reply, sizeof(s_topic_set_reply),
             "$sys/%s/%s/thing/property/set_reply", ONENET_PRODUCT_ID, APP_DEVICE_NAME);
#endif

    s_state = COMM_STATE_INIT;
    s_state_ts_ms = HAL_GetTick();
    s_profile_idx = 0U;
    s_wifi_ok = 0U;
    s_cloud_ok = 0U;
    s_esp_ready = 0U;
}

const char *AppComm_GetActiveHost(void)
{
#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
    return ONENET_MQTT_HOST;
#else
    return s_wifi_profiles[s_profile_idx].http_host;
#endif
}

bool AppComm_IsEspReady(void)
{
    return s_esp_ready != 0U;
}

void AppComm_TaskStep(void)
{
    switch (s_state) {
    case COMM_STATE_INIT:
        if (ESP8266_Init()) {
            s_esp_ready = 1U;
            s_state = COMM_STATE_WIFI_CONNECTING;
        } else {
            s_esp_ready = 0U;
            s_state = COMM_STATE_OFFLINE_BACKOFF;
        }
        s_state_ts_ms = HAL_GetTick();
        break;

    case COMM_STATE_WIFI_CONNECTING: {
        bool connected = false;
        for (uint8_t attempt = 0U; attempt < 2U; attempt++) {
            const WifiProfile_t *prof = &s_wifi_profiles[s_profile_idx];
            if (ESP8266_ConnectWiFi(prof->ssid, prof->password, WIFI_CONNECT_TIMEOUT_MS)) {
                connected = true;
                break;
            }
            if (!ESP8266_ProbeAT(200U)) {
                s_esp_ready = 0U;
                break;
            }
            s_profile_idx = (uint8_t)((s_profile_idx + 1U) % 2U);
        }
        if (connected) {
            s_wifi_ok = 1U;
            s_state = COMM_STATE_SNTP_SYNCING;
        } else {
            s_wifi_ok = 0U;
            s_cloud_ok = 0U;
            s_state = COMM_STATE_OFFLINE_BACKOFF;
        }
        s_state_ts_ms = HAL_GetTick();
        break;
    }

    case COMM_STATE_SNTP_SYNCING: {
        uint32_t unix_sec = 0U;
        if (ESP8266_QuerySntpTime(&unix_sec, SNTP_SYNC_TIMEOUT_MS)) {
            BSP_SoftRTC_SetUnixSec(unix_sec);
        }
        s_state = COMM_STATE_CLOUD_CONNECTING;
        s_state_ts_ms = HAL_GetTick();
        break;
    }

    case COMM_STATE_CLOUD_CONNECTING:
#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
        if (ESP8266_MqttConnect(ONENET_MQTT_HOST, ONENET_MQTT_PORT,
                                APP_DEVICE_NAME, ONENET_PRODUCT_ID,
                                ONENET_AUTH_TOKEN, ONENET_KEEPALIVE_SEC)) {
            (void)ESP8266_MqttSubscribe(s_topic_set, 0U);
            s_last_mqtt_io_ms = HAL_GetTick();
            s_cloud_ok = 1U;
            s_state = COMM_STATE_ONLINE;
        } else {
            s_cloud_ok = 0U;
            s_state = COMM_STATE_OFFLINE_BACKOFF;
        }
#else
        /* HTTP 直连无需长连接握手，Wi-Fi 就绪即进入 ONLINE */
        s_cloud_ok = s_wifi_ok;
        s_state = s_wifi_ok ? COMM_STATE_ONLINE : COMM_STATE_OFFLINE_BACKOFF;
#endif
        s_state_ts_ms = HAL_GetTick();
        break;

    case COMM_STATE_ONLINE:
        ESP8266_ProcessURC();
        process_downlink_commands();
#if (APP_COMM_MODE == COMM_MODE_ONENET_MQTT)
        if (!ESP8266_IsMqttConnected()) {
            s_cloud_ok = 0U;
            s_state = COMM_STATE_OFFLINE_BACKOFF;
            s_state_ts_ms = HAL_GetTick();
            break;
        }
        if ((HAL_GetTick() - s_last_mqtt_io_ms) >= 25000U) {
            (void)ESP8266_MqttPing();
            s_last_mqtt_io_ms = HAL_GetTick();
            if (!ESP8266_IsMqttConnected()) {
                s_cloud_ok = 0U;
                s_state = COMM_STATE_OFFLINE_BACKOFF;
                s_state_ts_ms = HAL_GetTick();
                break;
            }
        }
#endif
        if (!BSP_SoftRTC_IsSynced() && (HAL_GetTick() - s_state_ts_ms) >= 10000U) {
            uint32_t unix_sec = 0U;
            if (ESP8266_QuerySntpTime(&unix_sec, 1500U)) {
                BSP_SoftRTC_SetUnixSec(unix_sec);
            }
            s_state_ts_ms = HAL_GetTick();
        }
        process_flash_backfill();
        break;

    case COMM_STATE_OFFLINE_BACKOFF:
    default: {
        uint32_t backoff_ms = s_esp_ready ? COMM_RECONNECT_BACKOFF_MS : 10000U;
        if ((HAL_GetTick() - s_state_ts_ms) >= backoff_ms) {
            if (!s_esp_ready) {
                if (ESP8266_ProbeAT(200U)) {
                    s_state = COMM_STATE_INIT;
                }
                s_state_ts_ms = HAL_GetTick();
            } else {
                if (!s_wifi_ok || !ESP8266_IsWiFiConnected()) {
                    s_wifi_ok = 0U;
                    s_state = COMM_STATE_WIFI_CONNECTING;
                } else {
                    s_state = COMM_STATE_CLOUD_CONNECTING;
                }
                s_state_ts_ms = HAL_GetTick();
            }
        }
        break;
    }
    }
}

bool AppComm_ReportSample(const EnvSample_t *sample)
{
    if (sample == NULL) {
        return false;
    }

    if (s_state == COMM_STATE_ONLINE) {
        s_tx_packets++;
        if (publish_sample_over_network(sample, false)) {
            s_tx_ok++;
            return true;
        }
        s_tx_fail++;
        s_cloud_ok = 0U;
        s_state = COMM_STATE_OFFLINE_BACKOFF;
        s_state_ts_ms = HAL_GetTick();
    }

    /* 断网或发送失败立即写入 W25Q64 环形队列，确保 0 丢包 */
    (void)FlashQueue_Push(sample);
    return false;
}

void AppComm_FillStatus(SystemStatus_t *sys)
{
    if (sys == NULL) {
        return;
    }
    sys->comm_state      = s_state;
    sys->wifi_connected  = s_wifi_ok;
    sys->cloud_connected = s_cloud_ok;
    sys->rtc_synced      = BSP_SoftRTC_IsSynced() ? 1U : 0U;
    sys->flash_pending   = FlashQueue_PendingCount();
    sys->tx_packets      = s_tx_packets;
    sys->tx_ok_packets   = s_tx_ok;
    sys->tx_fail_packets = s_tx_fail;
    sys->rx_cmd_count    = s_rx_cmd;
}
