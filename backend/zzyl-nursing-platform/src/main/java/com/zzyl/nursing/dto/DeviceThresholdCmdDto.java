package com.zzyl.nursing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
@Schema(description = "远程环境阈值下发指令参数")
public class DeviceThresholdCmdDto {

    @NotBlank(message = "物联网设备ID不能为空")
    @Schema(description = "物联网设备ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private String iotId;

    @Schema(description = "设备名称")
    private String deviceName;

    @NotBlank(message = "物模型参数标识不能为空")
    @Schema(description = "物模型参数标识(temp/humi/pm25/hcho/co2/noise)", requiredMode = Schema.RequiredMode.REQUIRED)
    private String functionId;

    @Schema(description = "一级预警下限（温湿度适用）")
    private Double warnMin;

    @Schema(description = "一级预警上限")
    private Double warnMax;

    @Schema(description = "二级告警下限（温湿度适用）")
    private Double alarmMin;

    @Schema(description = "二级告警上限")
    private Double alarmMax;

    @Schema(description = "防误报持续时间窗（秒，默认10s）")
    private Integer durationSeconds = 10;

    @Schema(description = "是否联动本地声光蜂鸣器")
    private Boolean buzzerEnabled = true;
}
