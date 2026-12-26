package com.zzyl.nursing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 移动端 / 小程序用户登录请求体（支持微信 jscode2session 与免微信演示凭证）
 */
@Data
@Schema(description = "移动端用户登录请求")
public class UserLoginRequestDto
{
    @Schema(description = "用户昵称（免微信模式可选）", example = "智境体验官")
    private String nickName;

    @Schema(description = "微信登录临时凭证或免微信演示凭证（如 mock_demo_01）", example = "mock_demo_01")
    private String code;

    @Schema(description = "微信手机号凭证")
    private String phoneCode;

    @Schema(description = "体验手机号（免微信模式可选）", example = "13800138000")
    private String phone;
}
