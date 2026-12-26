package com.zzyl.nursing.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/**
 * 处理报警数据请求模型
 */
@Data
@Schema(description = "处理报警数据请求模型")
public class AlertDataHandleDto {

    @Schema(description = "主键ID")
    private Long id;

    /**
     * 处理结果
     */
    @Schema(description = "处理结果")
    private String processingResult;

    /**
     * 处理时间
     */
    @Schema(description = "处理时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime processingTime;


}