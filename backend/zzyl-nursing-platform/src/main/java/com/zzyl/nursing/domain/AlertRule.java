package com.zzyl.nursing.domain;

import lombok.Data;
import com.zzyl.common.annotation.Excel;
import com.zzyl.common.core.domain.BaseEntity;

/**
 * 报警规则对象 alert_rule
 * 
 * @author ruoyi
 * @date 2024-09-25
 */
@Data
public class AlertRule extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键 */
    private Long id;

    /** 所属产品的key */
    @Excel(name = "所属产品的key")
    private String productKey;

    /** 产品名称 */
    @Excel(name = "产品名称")
    private String productName;

    /** 模块的key */
    @Excel(name = "模块的key")
    private String moduleId;

    /** 模块名称 */
    @Excel(name = "模块名称")
    private String moduleName;

    /** 功能名称 */
    @Excel(name = "功能名称")
    private String functionName;

    /** 功能标识 */
    @Excel(name = "功能标识")
    private String functionId;

    /** 物联网设备id */
    @Excel(name = "物联网设备id")
    private String iotId;

    /** 设备名称 */
    @Excel(name = "设备名称")
    private String deviceName;

    /** 报警数据类型，1：一级环境关注/预警 2：二级严重告警 3：离线告警 */
    @Excel(name = "报警数据类型")
    private Integer alertDataType;

    /** 预警级别：1一级预警 2二级告警 */
    @Excel(name = "预警级别")
    private Integer alertLevel;

    /** 告警规则名称 */
    @Excel(name = "告警规则名称")
    private String alertRuleName;

    /** 运算符 */
    @Excel(name = "运算符")
    private String operator;

    /** 阈值 */
    @Excel(name = "阈值")
    private Double value;

    /** 持续周期（滑动窗内最小连续越限次数） */
    @Excel(name = "持续周期")
    private Integer duration;

    /** 滑动时间窗口（秒），防误报默认10s */
    @Excel(name = "滑动窗口(秒)")
    private Integer windowSeconds;

    /** 报警生效时段 */
    @Excel(name = "报警生效时段")
    private String alertEffectivePeriod;

    /** 报警沉默周期 */
    @Excel(name = "报警沉默周期")
    private Integer alertSilentPeriod;

    /** 0 禁用 1启用 */
    @Excel(name = "0 禁用 1启用")
    private Integer status;



}
