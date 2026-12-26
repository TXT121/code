package com.zzyl.nursing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "OneNET 环境监测设备请求参数")
public class DeviceDto {

    @Schema(description = "设备主键ID")
    private Long id;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "设备id")
    public String iotId;

    @Schema(description = "设备昵称")
    public String nickname;

    @Schema(description = "OneNET 产品ID / ProductKey")
    public String productKey;

    @Schema(description = "产品名称")
    private String productName;

    @Schema(description = "绑定点位回显描述")
    private String deviceDescription;

    @Schema(description = "位置类型 0：移动节点 1：固定点位")
    Integer locationType;

    @Schema(description = "绑定位置（房间ID或楼栋ID）")
    Long bindingLocation;

    @Schema(description = "设备名称")
    String deviceName;

    @Schema(description = "物理位置类型 0：楼栋 1：房间")
    Integer physicalLocationType;

    @Schema(description = "OneNET 设备鉴权密钥")
    private String authInfo;

    @Schema(description = "在线状态 ONLINE/OFFLINE/UNACTIVE")
    private String status;

    @Schema(description = "通信协议 MQTT/HTTP")
    private String protocol;

    @Schema(description = "上报周期（秒）")
    private Integer reportInterval;

    @Schema(description = "物模型功能标识")
    private String functionId;
}
