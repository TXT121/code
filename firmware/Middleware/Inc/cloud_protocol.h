#ifndef CLOUD_PROTOCOL_H
#define CLOUD_PROTOCOL_H

#include "app_types.h"
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/**
 * @brief 格式化固定小数字符串（不依赖 printf %f，显著降低 C8T6 Flash 占用）
 */
void CloudProto_FormatFixed(char *buf, size_t buf_sz, float val, uint8_t decimals);

/**
 * @brief 方案 A：构造直连后端 POST /iot/onenet/notify 的标准 OneNetNotifyDto JSON
 */
int CloudProto_BuildHttpNotifyJson(char *out_buf,
                                   size_t out_sz,
                                   const EnvSample_t *sample,
                                   bool rtc_synced,
                                   const char *iot_id,
                                   const char *device_name,
                                   const char *product_key);

/**
 * @brief 方案 B：构造 OneNET 物模型上行主题 $sys/{pid}/{dev}/thing/property/post 报文
 */
int CloudProto_BuildOneNetPostJson(char *out_buf,
                                   size_t out_sz,
                                   uint32_t msg_id,
                                   const EnvSample_t *sample,
                                   bool rtc_synced);

/**
 * @brief 方案 B：构造 OneNET 下行确认主题 $sys/{pid}/{dev}/thing/property/set_reply 报文
 */
int CloudProto_BuildOneNetSetReplyJson(char *out_buf,
                                       size_t out_sz,
                                       const char *msg_id,
                                       int code,
                                       const char *msg);

/**
 * @brief 解析 OneNET thing/property/set 下行阈值 JSON（同时兼容平铺键名与 DeviceThresholdCmdDto）
 */
bool CloudProto_ParseDownlinkThreshold(const char *json,
                                       ThresholdConfig_t *cfg,
                                       char *msg_id_out,
                                       size_t id_sz);

#endif /* CLOUD_PROTOCOL_H */
