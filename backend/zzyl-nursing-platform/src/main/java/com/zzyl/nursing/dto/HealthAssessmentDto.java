package com.zzyl.nursing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "健康评估")
public class HealthAssessmentDto {

    /**
     * 老人姓名
     */
    @Schema(description = "老人姓名", requiredMode = Schema.RequiredMode.REQUIRED)
    private String elderName;

    /**
     * 身份证号
     */
    @Schema(description = "身份证号", requiredMode = Schema.RequiredMode.REQUIRED)
    private String idCard;

    /**
     * 体检机构
     */
    @Schema(description = "体检机构", requiredMode = Schema.RequiredMode.REQUIRED)
    private String physicalExamInstitution;

    /**
     * 体检报告URL链接
     */
    @Schema(description = "体检报告URL链接", requiredMode = Schema.RequiredMode.REQUIRED)
    private String physicalReportUrl;

}