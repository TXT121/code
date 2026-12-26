package com.zzyl.nursing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/**
 * 报警数据分页查询请求模型
 *
 * @author itcast
 * @create 2023/12/5 18:54
 **/
@Data
@Schema(description = "报警数据分页查询请求模型")
public class AlertDataPageQueryDto {
    /**
     * 开始报警时间
     */
    @Schema(description = "开始报警时间")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startTime;

    /**
     * 结束报警时间
     */
    @Schema(description = "结束报警时间")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endTime;

    /**
     * 设备名称（精确搜索）
     */
    @Schema(description = "设备名称（精确搜索）")
    private String deviceName;

    /**
     * 设备名称
     */
    @Schema(description = "状态，0：待处理，1：已处理")
    private Integer status;

    /**
     * 报警数据id
     */
    @Schema(description = "报警数据id")
    private Long id;

    /**
     * 预警级别：1一级预警 2二级告警
     */
    @Schema(description = "预警级别：1一级预警 2二级告警")
    private Integer alertLevel;

    /**
     * 报警数据类型：1环境越限 3设备离线
     */
    @Schema(description = "报警数据类型：1环境越限 3设备离线")
    private Integer type;

    /**
     * 页码
     */
    @Schema(description = "页码", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer pageNum;

    /**
     * 页面大小
     */
    @Schema(description = "页面大小", example = "10", requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer pageSize;
}
