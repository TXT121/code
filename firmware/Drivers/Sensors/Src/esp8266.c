#include "esp8266.h"
#include "bsp_uart.h"
#include "bsp_soft_rtc.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define ESP_RX_LINE_MAX      768U
#define ESP_MQTT_TOPIC_MAX   128U
#define ESP_MQTT_PAYLOAD_MAX 512U
#define ESP_MQTT_BUF_MAX     640U

static volatile bool s_mqtt_connected = false;
static volatile bool s_has_downlink_msg = false;
static char s_downlink_topic[ESP_MQTT_TOPIC_MAX];
static char s_downlink_payload[ESP_MQTT_PAYLOAD_MAX];

static char s_line_buf[ESP_RX_LINE_MAX];
static uint16_t s_line_len = 0U;
static ESP8266_IdleCallback_t s_idle_cb = NULL;
static char s_http_req[768];
static char s_http_local_resp[256];

/* 原生 MQTT 3.1.1 over AT TCP 状态 */
static bool     s_sntp_supported = true;
static bool     s_ipd_mqtt_mode = false;
static uint16_t s_ipd_rem = 0U;

static uint8_t  s_mqtt_rx_state = 0U; /* 0=HDR, 1=REMLEN, 2=BODY, 3=SKIP */
static uint8_t  s_mqtt_pkt_type = 0U;
static uint32_t s_mqtt_rem_len = 0U;
static uint32_t s_mqtt_rem_mult = 1U;
static uint32_t s_mqtt_rx_pos = 0U;
static uint8_t  s_mqtt_rx_buf[ESP_MQTT_BUF_MAX];
static uint8_t  s_mqtt_tx_buf[ESP_MQTT_BUF_MAX];
static uint16_t s_mqtt_pkt_id = 1U;

static volatile bool    s_mqtt_connack_seen = false;
static volatile uint8_t s_mqtt_connack_rc = 0xFFU;
static volatile bool    s_mqtt_suback_seen = false;
static volatile bool    s_mqtt_puback_seen = false;
static volatile bool    s_mqtt_pingresp_seen = false;

static void mqtt_rx_reset(void)
{
    s_ipd_rem = 0U;
    s_mqtt_rx_state = 0U;
    s_mqtt_pkt_type = 0U;
    s_mqtt_rem_len = 0U;
    s_mqtt_rem_mult = 1U;
    s_mqtt_rx_pos = 0U;
}

#ifdef HOST_UNIT_TEST
void ESP8266_SetMqttTcpModeForTest(bool enable)
{
    s_ipd_mqtt_mode = enable;
    mqtt_rx_reset();
    s_line_len = 0U;
    s_line_buf[0] = '\0';
}
#endif

void ESP8266_SetIdleCallback(ESP8266_IdleCallback_t cb)
{
    s_idle_cb = cb;
}

static void esp_service_idle(void)
{
    HAL_IWDG_Refresh(&hiwdg);
    if (s_idle_cb != NULL) {
        s_idle_cb();
    }
}

static void esp_delay_ms(uint32_t delay_ms)
{
    uint32_t start = HAL_GetTick();
    while ((HAL_GetTick() - start) < delay_ms) {
        esp_service_idle();
        uint32_t elapsed = HAL_GetTick() - start;
        if (elapsed >= delay_ms) {
            break;
        }
        uint32_t rem = delay_ms - elapsed;
        HAL_Delay((rem > 5U) ? 5U : rem);
    }
}

static void mqtt_handle_packet(uint8_t hdr, const uint8_t *body, uint32_t len)
{
    uint8_t type = (uint8_t)(hdr & 0xF0U);
    if (type == 0x20U) { /* CONNACK */
        if (len >= 2U) {
            s_mqtt_connack_rc = body[1];
            s_mqtt_connack_seen = true;
        }
        return;
    }
    if (type == 0x90U) { /* SUBACK */
        s_mqtt_suback_seen = true;
        return;
    }
    if (type == 0x40U) { /* PUBACK */
        s_mqtt_puback_seen = true;
        return;
    }
    if (type == 0xD0U) { /* PINGRESP */
        s_mqtt_pingresp_seen = true;
        return;
    }
    if (type == 0x30U) { /* PUBLISH */
        if (len < 2U) {
            return;
        }
        uint16_t tlen = (uint16_t)(((uint16_t)body[0] << 8U) | body[1]);
        uint32_t pos = 2U + (uint32_t)tlen;
        if (pos > len) {
            return;
        }
        uint8_t qos = (uint8_t)((hdr >> 1U) & 0x03U);
        if (qos > 0U) {
            if (pos + 2U > len) {
                return;
            }
            pos += 2U;
        }

        char tmp_topic[ESP_MQTT_TOPIC_MAX];
        size_t copy_tlen = (tlen >= ESP_MQTT_TOPIC_MAX) ? (ESP_MQTT_TOPIC_MAX - 1U) : (size_t)tlen;
        memcpy(tmp_topic, &body[2], copy_tlen);
        tmp_topic[copy_tlen] = '\0';

        if (strstr(tmp_topic, "thing/property/set") != NULL &&
            strstr(tmp_topic, "set_reply") == NULL) {
            strncpy(s_downlink_topic, tmp_topic, ESP_MQTT_TOPIC_MAX - 1U);
            s_downlink_topic[ESP_MQTT_TOPIC_MAX - 1U] = '\0';

            uint32_t plen = len - pos;
            if (plen >= ESP_MQTT_PAYLOAD_MAX) {
                plen = ESP_MQTT_PAYLOAD_MAX - 1U;
            }
            if (plen > 0U) {
                memcpy(s_downlink_payload, &body[pos], plen);
            }
            s_downlink_payload[plen] = '\0';
            s_has_downlink_msg = true;
        }
    }
}

static void mqtt_rx_feed_byte(uint8_t ch)
{
    if (s_mqtt_rx_state == 0U) {
        s_mqtt_pkt_type = ch;
        s_mqtt_rem_len = 0U;
        s_mqtt_rem_mult = 1U;
        s_mqtt_rx_pos = 0U;
        s_mqtt_rx_state = 1U;
        return;
    }

    if (s_mqtt_rx_state == 1U) {
        s_mqtt_rem_len += (uint32_t)(ch & 0x7FU) * s_mqtt_rem_mult;
        if ((ch & 0x80U) != 0U) {
            s_mqtt_rem_mult *= 128U;
            if (s_mqtt_rem_mult > (128U * 128U * 128U)) {
                s_mqtt_rx_state = 0U;
            }
            return;
        }
        if (s_mqtt_rem_len == 0U) {
            mqtt_handle_packet(s_mqtt_pkt_type, s_mqtt_rx_buf, 0U);
            s_mqtt_rx_state = 0U;
        } else if (s_mqtt_rem_len <= ESP_MQTT_BUF_MAX) {
            s_mqtt_rx_pos = 0U;
            s_mqtt_rx_state = 2U;
        } else {
            s_mqtt_rx_pos = 0U;
            s_mqtt_rx_state = 3U; /* 超长报文跳过，防止缓冲溢出 */
        }
        return;
    }

    if (s_mqtt_rx_state == 2U) {
        s_mqtt_rx_buf[s_mqtt_rx_pos++] = ch;
        if (s_mqtt_rx_pos >= s_mqtt_rem_len) {
            mqtt_handle_packet(s_mqtt_pkt_type, s_mqtt_rx_buf, s_mqtt_rem_len);
            s_mqtt_rx_state = 0U;
        }
        return;
    }

    /* s_mqtt_rx_state == 3U: 跳过超长报文剩余字节 */
    s_mqtt_rx_pos++;
    if (s_mqtt_rx_pos >= s_mqtt_rem_len) {
        s_mqtt_rx_state = 0U;
    }
}

/* 捕获异步 URC 行（兼容 +MQTTSUBRECV、+MQTTDISCONNECTED 及 TCP CLOSED） */
static void handle_urc_line(const char *line)
{
    if (s_ipd_mqtt_mode &&
        (strcmp(line, "CLOSED") == 0 || strstr(line, "WIFI DISCONNECT") != NULL)) {
        s_mqtt_connected = false;
        s_ipd_mqtt_mode = false;
        mqtt_rx_reset();
        return;
    }
    if (strstr(line, "+MQTTDISCONNECTED") != NULL) {
        s_mqtt_connected = false;
        return;
    }
    if (strstr(line, "+MQTTCONNECTED") != NULL) {
        s_mqtt_connected = true;
        return;
    }

    const char *sub = strstr(line, "+MQTTSUBRECV:");
    if (sub != NULL) {
        /* 格式: +MQTTSUBRECV:<link_id>,"<topic>",<len>,<json_payload> */
        const char *q1 = strchr(sub, '"');
        const char *q2 = (q1 != NULL) ? strchr(q1 + 1, '"') : NULL;
        if (q1 != NULL && q2 != NULL) {
            size_t tlen = (size_t)(q2 - (q1 + 1));
            if (tlen >= ESP_MQTT_TOPIC_MAX) {
                tlen = ESP_MQTT_TOPIC_MAX - 1U;
            }
            memcpy(s_downlink_topic, q1 + 1, tlen);
            s_downlink_topic[tlen] = '\0';

            const char *comma_len = strchr(q2 + 1, ',');
            const char *comma_pay = (comma_len != NULL) ? strchr(comma_len + 1, ',') : NULL;
            if (comma_pay != NULL) {
                const char *payload_start = comma_pay + 1;
                size_t plen = strlen(payload_start);
                while (plen > 0U && (payload_start[plen - 1U] == '\r' || payload_start[plen - 1U] == '\n')) {
                    plen--;
                }
                if (plen >= ESP_MQTT_PAYLOAD_MAX) {
                    plen = ESP_MQTT_PAYLOAD_MAX - 1U;
                }
                memcpy(s_downlink_payload, payload_start, plen);
                s_downlink_payload[plen] = '\0';
                s_has_downlink_msg = true;
            }
        }
    }
}

static void esp_feed_rx_byte(uint8_t ch, bool *line_complete)
{
    *line_complete = false;

    if (s_ipd_rem > 0U) {
        mqtt_rx_feed_byte(ch);
        s_ipd_rem--;
        return;
    }

    if (ch == '\n') {
        s_line_buf[s_line_len] = '\0';
        handle_urc_line(s_line_buf);
        *line_complete = true;
        return;
    }

    if (ch != '\r') {
        if ((s_line_len + 1U) < ESP_RX_LINE_MAX) {
            s_line_buf[s_line_len++] = (char)ch;
            s_line_buf[s_line_len] = '\0';
        }
        if (s_ipd_mqtt_mode && ch == ':') {
            const char *ipd = strstr(s_line_buf, "+IPD,");
            if (ipd != NULL) {
                long n = strtol(ipd + 5, NULL, 10);
                if (n > 0L && n <= 4096L) {
                    s_ipd_rem = (uint16_t)n;
                    s_line_len = 0U;
                    s_line_buf[0] = '\0';
                }
            }
        }
    }
}

static bool wait_at_response(const char *expect1,
                             const char *expect2,
                             char *out_buf,
                             size_t out_sz,
                             uint32_t timeout_ms)
{
    uint32_t start = HAL_GetTick();
    size_t out_idx = 0U;
    if (out_buf != NULL && out_sz > 0U) {
        out_buf[0] = '\0';
    }

    while ((HAL_GetTick() - start) < timeout_ms) {
        uint8_t ch = 0U;
        while (BSP_UART_ReadByte(BSP_UART_ESP8266, &ch)) {
            if (out_buf != NULL && (out_idx + 1U) < out_sz) {
                out_buf[out_idx++] = (char)ch;
                out_buf[out_idx] = '\0';
            }

            bool in_binary = (s_ipd_rem > 0U);
            bool line_done = false;
            esp_feed_rx_byte(ch, &line_done);

            if (line_done) {
                bool hit = false;
                if (expect1 != NULL && strstr(s_line_buf, expect1) != NULL) {
                    hit = true;
                } else if (expect2 != NULL && strstr(s_line_buf, expect2) != NULL) {
                    hit = true;
                }
                if (hit) {
                    s_line_len = 0U;
                    s_line_buf[0] = '\0';
                    return true;
                }
                if (strstr(s_line_buf, "ERROR") != NULL || strstr(s_line_buf, "FAIL") != NULL) {
                    s_line_len = 0U;
                    s_line_buf[0] = '\0';
                    return false;
                }
                s_line_len = 0U;
                s_line_buf[0] = '\0';
            } else if (!in_binary && expect1 != NULL && strcmp(expect1, ">") == 0 && ch == '>') {
                /* 针对 AT+CIPSEND 的 '>' 提示符无换行 */
                s_line_len = 0U;
                s_line_buf[0] = '\0';
                return true;
            }
        }
        esp_service_idle();
        HAL_Delay(2U);
    }
    return false;
}

static bool send_at_cmd_ex(const char *cmd, const char *expect1, const char *expect2, uint32_t timeout_ms)
{
    /* 发送前先冲刷残留 URC / 二进制 MQTT 报文，避免丢失下行指令 */
    ESP8266_ProcessURC();
    if (!BSP_UART_SendString(BSP_UART_ESP8266, cmd, 200U)) {
        return false;
    }
    if (!BSP_UART_SendString(BSP_UART_ESP8266, "\r\n", 100U)) {
        return false;
    }
    return wait_at_response(expect1, expect2, NULL, 0U, timeout_ms);
}

static bool send_at_cmd(const char *cmd, const char *expect, uint32_t timeout_ms)
{
    return send_at_cmd_ex(cmd, expect, NULL, timeout_ms);
}

static size_t mqtt_encode_rem_len(uint8_t *dst, uint32_t rem_len)
{
    size_t idx = 0U;
    do {
        uint8_t d = (uint8_t)(rem_len % 128U);
        rem_len /= 128U;
        if (rem_len > 0U) {
            d |= 0x80U;
        }
        dst[idx++] = d;
    } while (rem_len > 0U && idx < 4U);
    return idx;
}

static size_t mqtt_write_str(uint8_t *dst, const char *s)
{
    uint16_t len = (uint16_t)strlen(s);
    dst[0] = (uint8_t)(len >> 8U);
    dst[1] = (uint8_t)(len & 0xFFU);
    memcpy(&dst[2], s, len);
    return (size_t)len + 2U;
}

static bool esp_tcp_send_raw(const uint8_t *data, uint16_t len, uint32_t timeout_ms)
{
    if (!s_ipd_mqtt_mode || data == NULL || len == 0U) {
        return false;
    }
    char cmd[32];
    snprintf(cmd, sizeof(cmd), "AT+CIPSEND=%u", (unsigned int)len);
    ESP8266_ProcessURC();
    if (!BSP_UART_SendString(BSP_UART_ESP8266, cmd, 200U) ||
        !BSP_UART_SendString(BSP_UART_ESP8266, "\r\n", 100U)) {
        return false;
    }
    if (!wait_at_response(">", NULL, NULL, 0U, 2000U)) {
        return false;
    }
    if (!BSP_UART_Send(BSP_UART_ESP8266, data, len, 800U)) {
        return false;
    }
    return wait_at_response("SEND OK", NULL, NULL, 0U, timeout_ms);
}

static bool mqtt_wait_flag(volatile bool *flag, uint32_t timeout_ms)
{
    uint32_t start = HAL_GetTick();
    while ((HAL_GetTick() - start) < timeout_ms) {
        ESP8266_ProcessURC();
        if (*flag) {
            return true;
        }
        if (!s_ipd_mqtt_mode) {
            return false;
        }
        esp_service_idle();
        HAL_Delay(5U);
    }
    return false;
}

void ESP8266_HardwareReset(void)
{
    s_mqtt_connected = false;
    s_ipd_mqtt_mode = false;
    mqtt_rx_reset();
    s_line_len = 0U;
    s_line_buf[0] = '\0';
    HAL_GPIO_WritePin(ESP_RST_GPIO_Port, ESP_RST_Pin, GPIO_PIN_RESET);
    esp_delay_ms(50U);
    HAL_GPIO_WritePin(ESP_RST_GPIO_Port, ESP_RST_Pin, GPIO_PIN_SET);
    esp_delay_ms(600U);
    BSP_UART_ClearRx(BSP_UART_ESP8266);
}

bool ESP8266_ProbeAT(uint32_t timeout_ms)
{
    return send_at_cmd("AT", "OK", timeout_ms);
}

bool ESP8266_Init(void)
{
    ESP8266_HardwareReset();

    bool at_ok = false;
    for (uint8_t i = 0U; i < 3U; i++) {
        if (ESP8266_ProbeAT(250U)) {
            at_ok = true;
            break;
        }
        esp_delay_ms(100U);
    }
    if (!at_ok) {
        return false;
    }

    (void)send_at_cmd("ATE0", "OK", 800U);
    if (!send_at_cmd("AT+CWMODE=1", "OK", 1000U)) {
        return false;
    }
    (void)send_at_cmd("AT+CIPMUX=0", "OK", 1000U);
    /* 启用 SNTP（若为旧版 AT 1.7.4.0 不支持则自动跳过，避免后续干扰 MQTT TCP） */
    s_sntp_supported = send_at_cmd("AT+CIPSNTPCFG=1,8,\"ntp.aliyun.com\",\"cn.pool.ntp.org\"", "OK", 1500U);
    return true;
}

bool ESP8266_ConnectWiFi(const char *ssid, const char *password, uint32_t timeout_ms)
{
    if (ssid == NULL || password == NULL) {
        return false;
    }
    char cmd[192];
    snprintf(cmd, sizeof(cmd), "AT+CWJAP=\"%s\",\"%s\"", ssid, password);
    return send_at_cmd(cmd, "OK", timeout_ms);
}

bool ESP8266_IsWiFiConnected(void)
{
    char resp[128];
    ESP8266_ProcessURC();
    if (!BSP_UART_SendString(BSP_UART_ESP8266, "AT+CWJAP?\r\n", 100U)) {
        return false;
    }
    if (!wait_at_response("OK", NULL, resp, sizeof(resp), 1200U)) {
        return false;
    }
    return strstr(resp, "+CWJAP:") != NULL;
}

bool ESP8266_QuerySntpTime(uint32_t *unix_sec_out, uint32_t timeout_ms)
{
    if (!s_sntp_supported) {
        return false;
    }
    char resp[160];
    ESP8266_ProcessURC();
    if (!BSP_UART_SendString(BSP_UART_ESP8266, "AT+CIPSNTPTIME?\r\n", 100U)) {
        return false;
    }
    if (!wait_at_response("OK", NULL, resp, sizeof(resp), timeout_ms)) {
        return false;
    }
    return BSP_SoftRTC_ParseSntpTime(resp, 8, unix_sec_out);
}

bool ESP8266_MqttConnect(const char *host,
                         uint16_t port,
                         const char *client_id,
                         const char *username,
                         const char *password,
                         uint16_t keepalive_sec)
{
    if (host == NULL || client_id == NULL || username == NULL || password == NULL) {
        return false;
    }

    size_t cid_len = strlen(client_id);
    size_t usr_len = strlen(username);
    size_t pwd_len = strlen(password);
    uint32_t rem_len = 10U + (uint32_t)(2U + cid_len + 2U + usr_len + 2U + pwd_len);
    if (rem_len + 5U > ESP_MQTT_BUF_MAX) {
        return false;
    }

    s_mqtt_connected = false;
    s_ipd_mqtt_mode = false;
    mqtt_rx_reset();
    s_mqtt_connack_seen = false;
    s_mqtt_connack_rc = 0xFFU;
    s_mqtt_suback_seen = false;
    s_mqtt_puback_seen = false;
    s_mqtt_pingresp_seen = false;

    (void)send_at_cmd("AT+CIPCLOSE", "OK", 600U);

    char cmd[128];
    snprintf(cmd, sizeof(cmd), "AT+CIPSTART=\"TCP\",\"%s\",%u", host, (unsigned int)port);
    if (!send_at_cmd_ex(cmd, "OK", "ALREADY CONNECTED", 5000U)) {
        (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
        return false;
    }

    s_ipd_mqtt_mode = true;

    size_t pos = 0U;
    s_mqtt_tx_buf[pos++] = 0x10U; /* CONNECT */
    pos += mqtt_encode_rem_len(&s_mqtt_tx_buf[pos], rem_len);
    /* Variable header: Protocol Name "MQTT", Level 4 (3.1.1), Flags 0xC2 (user+pass+clean), Keepalive */
    pos += mqtt_write_str(&s_mqtt_tx_buf[pos], "MQTT");
    s_mqtt_tx_buf[pos++] = 0x04U;
    s_mqtt_tx_buf[pos++] = 0xC2U;
    s_mqtt_tx_buf[pos++] = (uint8_t)(keepalive_sec >> 8U);
    s_mqtt_tx_buf[pos++] = (uint8_t)(keepalive_sec & 0xFFU);
    /* Payload */
    pos += mqtt_write_str(&s_mqtt_tx_buf[pos], client_id);
    pos += mqtt_write_str(&s_mqtt_tx_buf[pos], username);
    pos += mqtt_write_str(&s_mqtt_tx_buf[pos], password);

    if (!esp_tcp_send_raw(s_mqtt_tx_buf, (uint16_t)pos, 4000U)) {
        s_ipd_mqtt_mode = false;
        (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
        return false;
    }

    if (mqtt_wait_flag(&s_mqtt_connack_seen, 5000U) && s_mqtt_connack_rc == 0x00U) {
        s_mqtt_connected = true;
        return true;
    }

    s_ipd_mqtt_mode = false;
    s_mqtt_connected = false;
    (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
    return false;
}

bool ESP8266_MqttSubscribe(const char *topic, uint8_t qos)
{
    if (topic == NULL || !s_mqtt_connected || !s_ipd_mqtt_mode) {
        return false;
    }

    size_t tlen = strlen(topic);
    uint32_t rem_len = 2U + 2U + (uint32_t)tlen + 1U;
    if (rem_len + 5U > ESP_MQTT_BUF_MAX) {
        return false;
    }

    uint16_t pid = s_mqtt_pkt_id++;
    if (pid == 0U) {
        pid = s_mqtt_pkt_id++;
    }

    size_t pos = 0U;
    s_mqtt_tx_buf[pos++] = 0x82U; /* SUBSCRIBE */
    pos += mqtt_encode_rem_len(&s_mqtt_tx_buf[pos], rem_len);
    s_mqtt_tx_buf[pos++] = (uint8_t)(pid >> 8U);
    s_mqtt_tx_buf[pos++] = (uint8_t)(pid & 0xFFU);
    pos += mqtt_write_str(&s_mqtt_tx_buf[pos], topic);
    s_mqtt_tx_buf[pos++] = (qos > 1U) ? 1U : qos;

    s_mqtt_suback_seen = false;
    if (!esp_tcp_send_raw(s_mqtt_tx_buf, (uint16_t)pos, 3000U)) {
        return false;
    }
    return mqtt_wait_flag(&s_mqtt_suback_seen, 3000U);
}

bool ESP8266_MqttPublishRaw(const char *topic, const char *payload, uint16_t len, uint8_t qos)
{
    if (topic == NULL || payload == NULL || len == 0U || !s_mqtt_connected || !s_ipd_mqtt_mode) {
        return false;
    }

    size_t tlen = strlen(topic);
    uint32_t rem_len = 2U + (uint32_t)tlen + (qos > 0U ? 2U : 0U) + (uint32_t)len;
    if (rem_len + 5U > ESP_MQTT_BUF_MAX) {
        return false;
    }

    size_t pos = 0U;
    s_mqtt_tx_buf[pos++] = (qos > 0U) ? 0x32U : 0x30U; /* PUBLISH */
    pos += mqtt_encode_rem_len(&s_mqtt_tx_buf[pos], rem_len);
    pos += mqtt_write_str(&s_mqtt_tx_buf[pos], topic);
    if (qos > 0U) {
        uint16_t pid = s_mqtt_pkt_id++;
        if (pid == 0U) {
            pid = s_mqtt_pkt_id++;
        }
        s_mqtt_tx_buf[pos++] = (uint8_t)(pid >> 8U);
        s_mqtt_tx_buf[pos++] = (uint8_t)(pid & 0xFFU);
    }
    memcpy(&s_mqtt_tx_buf[pos], payload, len);
    pos += len;

    s_mqtt_puback_seen = false;
    if (!esp_tcp_send_raw(s_mqtt_tx_buf, (uint16_t)pos, 4000U)) {
        s_mqtt_connected = false;
        s_ipd_mqtt_mode = false;
        return false;
    }
    if (qos > 0U) {
        return mqtt_wait_flag(&s_mqtt_puback_seen, 3000U);
    }
    return true;
}

bool ESP8266_MqttPing(void)
{
    if (!s_mqtt_connected || !s_ipd_mqtt_mode) {
        return false;
    }
    static const uint8_t k_pingreq[2] = { 0xC0U, 0x00U };
    s_mqtt_pingresp_seen = false;
    if (!esp_tcp_send_raw(k_pingreq, 2U, 2000U) ||
        !mqtt_wait_flag(&s_mqtt_pingresp_seen, 2500U)) {
        s_mqtt_connected = false;
        s_ipd_mqtt_mode = false;
        return false;
    }
    return true;
}

bool ESP8266_IsMqttConnected(void)
{
    return s_mqtt_connected;
}

void ESP8266_ProcessURC(void)
{
    uint8_t ch = 0U;
    while (BSP_UART_ReadByte(BSP_UART_ESP8266, &ch)) {
        bool line_done = false;
        esp_feed_rx_byte(ch, &line_done);
        if (line_done) {
            s_line_len = 0U;
            s_line_buf[0] = '\0';
        }
    }
}

bool ESP8266_PollMqttMessage(char *topic_buf, size_t topic_sz, char *payload_buf, size_t payload_sz)
{
    ESP8266_ProcessURC();
    if (!s_has_downlink_msg) {
        return false;
    }

    if (topic_buf != NULL && topic_sz > 0U) {
        strncpy(topic_buf, s_downlink_topic, topic_sz - 1U);
        topic_buf[topic_sz - 1U] = '\0';
    }
    if (payload_buf != NULL && payload_sz > 0U) {
        strncpy(payload_buf, s_downlink_payload, payload_sz - 1U);
        payload_buf[payload_sz - 1U] = '\0';
    }
    s_has_downlink_msg = false;
    return true;
}

bool ESP8266_HttpPostJson(const char *host,
                          uint16_t port,
                          const char *path,
                          const char *json_body,
                          char *resp_buf,
                          size_t resp_sz)
{
    if (host == NULL || path == NULL || json_body == NULL) {
        return false;
    }

    s_ipd_mqtt_mode = false;
    s_ipd_rem = 0U;

    char cmd[128];
    snprintf(cmd, sizeof(cmd), "AT+CIPSTART=\"TCP\",\"%s\",%u", host, (unsigned int)port);
    if (!send_at_cmd(cmd, "OK", 4000U)) {
        (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
        return false;
    }

    int body_len = (int)strlen(json_body);
    int req_len = snprintf(s_http_req, sizeof(s_http_req),
                           "POST %s HTTP/1.1\r\n"
                           "Host: %s:%u\r\n"
                           "Content-Type: application/json\r\n"
                           "Connection: close\r\n"
                           "Content-Length: %d\r\n\r\n"
                           "%s",
                           path, host, (unsigned int)port, body_len, json_body);
    if (req_len <= 0 || (size_t)req_len >= sizeof(s_http_req)) {
        (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
        return false;
    }

    snprintf(cmd, sizeof(cmd), "AT+CIPSEND=%d", req_len);
    if (!BSP_UART_SendString(BSP_UART_ESP8266, cmd, 200U) ||
        !BSP_UART_SendString(BSP_UART_ESP8266, "\r\n", 100U)) {
        (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
        return false;
    }
    if (!wait_at_response(">", NULL, NULL, 0U, 2000U)) {
        (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
        return false;
    }

    if (!BSP_UART_Send(BSP_UART_ESP8266, (const uint8_t *)s_http_req, (uint16_t)req_len, 800U)) {
        (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
        return false;
    }

    char *rb = (resp_buf != NULL && resp_sz > 0U) ? resp_buf : s_http_local_resp;
    size_t rsz = (resp_buf != NULL && resp_sz > 0U) ? resp_sz : sizeof(s_http_local_resp);

    bool ok = wait_at_response("HTTP/1.1 200", "\"code\":200", rb, rsz, 5000U);
    (void)send_at_cmd("AT+CIPCLOSE", "OK", 500U);
    return ok;
}
