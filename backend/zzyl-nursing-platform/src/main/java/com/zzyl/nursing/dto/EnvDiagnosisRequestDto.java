package com.zzyl.nursing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * AI 24 小时室内环境诊断请求体
 */
@Data
@Schema(description = "AI 24 小时室内环境诊断请求体")
public class EnvDiagnosisRequestDto implements Serializable
{
    private static final long serialVersionUID = 1L;

    @Schema(description = "目标监测终端 iotId", example = "onenet-b204-002", requiredMode = Schema.RequiredMode.REQUIRED)
    private String iotId;

    @Schema(description = "聚合分析时间窗（小时，默认 24）", example = "24")
    private Integer hours = 24;

    @Schema(description = "是否强制触发降级规则引擎（用于答辩演示超时/无外网熔断兜底）", example = "false")
    private Boolean forceFallback = false;
}
