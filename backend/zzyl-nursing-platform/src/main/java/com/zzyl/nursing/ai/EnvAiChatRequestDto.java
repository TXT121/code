package com.zzyl.nursing.ai;

import lombok.Data;

/**
 * Spring AI 环境助手 POST 请求体（避免问题内容进入 URL 与访问日志）
 */
@Data
public class EnvAiChatRequestDto
{
    /** 用户提问内容（上限 1000 字符） */
    private String question;

    /** 可选会话 ID（仅允许字母、数字、下划线、连字符，服务端强制拼接 userId 隔离） */
    private String sessionId;
}
