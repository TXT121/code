package com.zzyl.nursing.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Schema(description = "环境监测设备响应模型")
public class DeviceVo {

    @Schema(description = "主键")
    private Long id;

    @Schema(description = "创建时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    protected LocalDateTime createTime;

    @Schema(description = "修改时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    protected LocalDateTime updateTime;

    @Schema(description = "最后心跳时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime lastOnlineTime;

    @Schema(description = "创建人名称")
    private String creator;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "位置类型 0：移动节点 1：固定点位")
    private Integer locationType;

    @Schema(description = "绑定位置")
    private String bindingLocation;

    @Schema(description = "设备名称")
    private String deviceName;

    @Schema(description = "物理位置类型 0：楼栋 1：房间")
    private Integer physicalLocationType;

    @Schema(description = "物联网设备ID")
    private String iotId;

    @Schema(description = "接入点位描述")
    private String deviceDescription;

    @Schema(description = "设备备注名称")
    private String nickname;

    @Schema(description = "OneNET 产品ID / ProductKey")
    private String productKey;

    @Schema(description = "产品名称")
    private String productName;

    @Schema(description = "OneNET 设备鉴权密钥")
    private String authInfo;

    @Schema(description = "在线状态 ONLINE/OFFLINE/UNACTIVE")
    private String status;

    @Schema(description = "接入协议 MQTT/HTTP")
    private String protocol;

    @Schema(description = "上报周期（秒）")
    private Integer reportInterval;
}
