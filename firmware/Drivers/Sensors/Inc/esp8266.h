#ifndef ESP8266_H
#define ESP8266_H

#include "main.h"
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

typedef void (*ESP8266_IdleCallback_t)(void);

void ESP8266_SetIdleCallback(ESP8266_IdleCallback_t cb);
void ESP8266_HardwareReset(void);
bool ESP8266_ProbeAT(uint32_t timeout_ms);
bool ESP8266_Init(void);
bool ESP8266_ConnectWiFi(const char *ssid, const char *password, uint32_t timeout_ms);
bool ESP8266_IsWiFiConnected(void);
bool ESP8266_QuerySntpTime(uint32_t *unix_sec_out, uint32_t timeout_ms);

/* 方案 B：OneNET MQTT 接口（基于标准 AT TCP + STM32 原生 MQTT 3.1.1） */
bool ESP8266_MqttConnect(const char *host,
                         uint16_t port,
                         const char *client_id,
                         const char *username,
                         const char *password,
                         uint16_t keepalive_sec);
bool ESP8266_MqttSubscribe(const char *topic, uint8_t qos);
bool ESP8266_MqttPublishRaw(const char *topic, const char *payload, uint16_t len, uint8_t qos);
bool ESP8266_MqttPing(void);
bool ESP8266_IsMqttConnected(void);

#ifdef HOST_UNIT_TEST
void ESP8266_SetMqttTcpModeForTest(bool enable);
#endif

/* 在任何时刻排空 USART1 并检索下行 +MQTTSUBRECV 推送指令 */
void ESP8266_ProcessURC(void);
bool ESP8266_PollMqttMessage(char *topic_buf, size_t topic_sz, char *payload_buf, size_t payload_sz);

/* 方案 A：TCP + HTTP POST /iot/onenet/notify 直连接口 */
bool ESP8266_HttpPostJson(const char *host,
                          uint16_t port,
                          const char *path,
                          const char *json_body,
                          char *resp_buf,
                          size_t resp_sz);

#endif /* ESP8266_H */
