package com.zzyl.nursing.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Data
public class FloorVo {

    private Long id;

    @Schema(description = "楼层名称")
    private String name;

    @Schema(description = "楼层编号")
    private Integer code;

    @Schema(description = "房间")
    private List<RoomVo> roomVoList;

}
