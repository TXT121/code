package com.zzyl.nursing.vo;

import com.zzyl.nursing.domain.DeviceData;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "设备信息响应模型")
@Data
public class DeviceInfo {

    @Schema(description = "主键")
    private Long id;

    @Schema(description = "物联网设备ID")
    private String iotId;

    @Schema(description = "设备名称")
    private String deviceName;

    @Schema(description = "产品key")
    public String productKey;

    @Schema(description = "产品名称")
    public String productName;

    @Schema(description = "设备数据")
    private List<DeviceData> deviceDataVos;
}