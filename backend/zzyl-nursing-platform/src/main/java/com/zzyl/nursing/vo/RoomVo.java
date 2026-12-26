package com.zzyl.nursing.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "房间Vo")
public class RoomVo {

    @Schema(description = "房间ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long id;

    @Schema(description = "楼层名称", requiredMode = Schema.RequiredMode.REQUIRED)
    private String floorName;

    @Schema(description = "楼层ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private String floorId;

    @Schema(description = "房间ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private String roomId;

    @Schema(description = "房间编号", requiredMode = Schema.RequiredMode.REQUIRED)
    private String code;

    @Schema(description = "场所类型（宿舍/教室/机房/实验室/办公室）")
    private String typeName;

    @Schema(description = "已绑定监测终端数")
    private Integer deviceCount;

    @Schema(description = "房间价格", requiredMode = Schema.RequiredMode.REQUIRED)
    private String price;

    @Schema(description = "设备列表", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<DeviceInfo> deviceVos;

}