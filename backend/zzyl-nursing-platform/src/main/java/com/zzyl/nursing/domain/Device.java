package com.zzyl.nursing.domain;

import java.time.LocalDateTime;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import lombok.EqualsAndHashCode;
import com.zzyl.common.annotation.Excel;
import com.zzyl.common.core.domain.BaseEntity;

/**
 * 环境监测设备对象 device
 *
 * @author ruoyi
 * @date 2024-09-21
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class Device extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 物联网设备ID */
    @Excel(name = "物联网设备ID")
    private String iotId;

    /** 绑定位置 */
    @Excel(name = "绑定位置")
    private String bindingLocation;

    /** 位置类型 0：移动节点 1：固定点位 */
    @Excel(name = "位置类型 0：移动节点 1：固定点位")
    private Integer locationType;

    /** 物理位置类型 0楼栋 1房间 */
    @Excel(name = "物理位置类型 0楼栋 1房间")
    private Integer physicalLocationType;

    /** 设备名称 */
    @Excel(name = "设备名称")
    private String deviceName;

    /** 备注名称 */
    @Excel(name = "备注名称")
    private String nickname;

    /** OneNET 产品ID / ProductKey */
    @Excel(name = "产品ID")
    private String productKey;

    /** 产品名称 */
    @Excel(name = "产品名称")
    private String productName;

    /** 绑定点位描述 */
    @Excel(name = "接入点位")
    private String deviceDescription;

    /** 保留字段 */
    private Integer haveEntranceGuard;

    /** OneNET 设备鉴权信息 / 密钥 */
    @Excel(name = "鉴权密钥")
    private String authInfo;

    /** 在线状态：ONLINE / OFFLINE / UNACTIVE */
    @Excel(name = "在线状态")
    private String status;

    /** 通信协议：MQTT / HTTP */
    @Excel(name = "通信协议")
    private String protocol;

    /** 上报周期（秒） */
    @Excel(name = "上报周期(s)")
    private Integer reportInterval;

    /** 最后在线心跳时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime lastOnlineTime;
}
