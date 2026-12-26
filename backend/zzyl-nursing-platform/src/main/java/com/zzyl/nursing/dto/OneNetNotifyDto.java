package com.zzyl.nursing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.Map;

/**
 * OneNET HTTP 推送 / STM32 监测节点遥测上报 DTO
 */
@Data
@Schema(description = "OneNET 环境监测节点上报请求体")
public class OneNetNotifyDto implements Serializable
{
    private static final long serialVersionUID = 1L;

    @Schema(description = "物联网设备 ID（与 device.iot_id 对应）", example = "onenet-a302-001")
    private String iotId;

    @Schema(description = "设备名称（当 iotId 为空时按 deviceName 兜底匹配）", example = "ENV-STM32-A302")
    private String deviceName;

    @Schema(description = "所属产品 Key", example = "ONENET_ENV_STM32_V1")
    private String productKey;

    @Schema(description = "消息采集毫秒时间戳（缺省取服务端当前时间）", example = "1733664000000")
    private Long timestamp;

    @Schema(description = "6 类环境传感器键值映射（推荐格式：{\"temp\":24.3,\"humi\":52.4,\"pm25\":28,\"hcho\":0.034,\"co2\":860,\"noise\":44.5}）")
    private Map<String, Object> params;

    @Schema(description = "兼容物模型标准 items 格式（{\"temp\":{\"value\":24.3,\"time\":1733664000000}}）")
    private Map<String, Map<String, Object>> items;
}
