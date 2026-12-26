package com.zzyl.nursing.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 产品信息响应模型
 *
 * @author itcast
 **/
@Data
@Schema(description = "产品信息响应模型")
public class ProductVo {
    /**
     * 产品的ProductKey,物联网平台产品唯一标识
     */
    @Schema(description = "产品的ProductKey,物联网平台产品唯一标识")
    private String productKey;

    /**
     * 产品名称
     */
    @Schema(description = "产品名称")
    private String productName;
}