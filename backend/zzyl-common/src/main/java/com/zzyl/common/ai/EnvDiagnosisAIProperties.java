package com.zzyl.common.ai;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 室内环境 24h AI 诊断大模型配置（支持 DeepSeek / 通义千问 / OpenAI 兼容协议 + 8s 超时熔断）
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai.env-diagnosis")
public class EnvDiagnosisAIProperties
{
    /** 是否启用外部大模型（false 时直接走 GB/T 18883 规则降级引擎） */
    private boolean enabled = false;

    /** 服务商标识 */
    private String provider = "deepseek-compatible";

    /** OpenAI 兼容 ChatCompletions 接口地址 */
    private String baseUrl = "https://api.deepseek.com/v1/chat/completions";

    /** API Key（推荐通过环境变量 AI_API_KEY 注入） */
    private String apiKey = "";

    /** 模型名称 */
    private String model = "deepseek-chat";

    /** 单次推理超时阈值（秒），超时立即熔断降级 */
    private int timeoutSeconds = 8;
}
