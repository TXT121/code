package com.zzyl.nursing.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * LoginVO
 * @author itheima
 */
@Data
@Schema(description = "登录对象")
public class LoginVo {

    @Schema(description = "JWT token")
    private String token;

    @Schema(description = "昵称")
    private String nickName;
}