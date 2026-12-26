package com.zzyl.nursing.domain;

import com.zzyl.common.annotation.Excel;
import com.zzyl.common.core.domain.BaseEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 房间对象 room
 * 
 * @author ruoyi
 * @date 2024-04-26
 */
@Data
@Schema(description = "房间实体对象")
public class Room extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 主键ID */
    private Long id;

    /** 房间编号 */
    @Schema(description = "房间编号")
    @Excel(name = "房间编号")
    private String code;

    /** 排序号 */
    @Schema(description = "排序号")
    @Excel(name = "排序号")
    private Long sort;

    /** 房间类型名称 */
    @Schema(description = "房间类型名称")
    @Excel(name = "房间类型名称")
    private String typeName;

    /** 楼层id */
    @Schema(description = "楼层id")
    @Excel(name = "楼层id")
    private Long floorId;

    /** 是否删除 */
    @Schema(description = "是否删除")
    @Excel(name = "是否删除")
    private Integer isDeleted;




}
