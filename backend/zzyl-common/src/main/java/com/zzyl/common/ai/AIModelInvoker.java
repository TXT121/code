package com.zzyl.common.ai;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baidubce.qianfan.Qianfan;
import com.baidubce.qianfan.core.auth.Auth;
import com.baidubce.qianfan.model.chat.ChatResponse;
import com.zzyl.common.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * AI 大模型统一调用器（保留千帆兼容方法 + 新增 OpenAI 兼容 8s 超时受控推理）
 */
@Slf4j
@Component
public class AIModelInvoker
{
    @Autowired
    private BaiduAIProperties baiduAIProperties;

    @Autowired
    private EnvDiagnosisAIProperties envDiagnosisAIProperties;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    /**
     * 调用百度千帆大模型（历史方法兼容保留）
     */
    public String qianfanInvoker(String prompt)
    {
        Qianfan qianfan = new Qianfan(Auth.TYPE_OAUTH, baiduAIProperties.getAccessKey(), baiduAIProperties.getSecretKey());
        ChatResponse resp = qianfan.chatCompletion()
                .model(baiduAIProperties.getQianfanModel())
                .addMessage("user", prompt)
                .maxOutputTokens(2000)
                .responseFormat("json_object")
                .execute();
        return resp.getResult();
    }

    /**
     * 调用 OpenAI 兼容协议大模型执行 24h 环境诊断（强制超时熔断并提取 JSON 内容）
     *
     * @param systemPrompt 系统角色与 GB/T 18883 约束提示词
     * @param userPrompt   24h 监测指标聚合 JSON 与输出 Schema 要求
     * @return 解析后的 JSONObject
     * @throws TimeoutException      超过配置的 timeoutSeconds 未响应时抛出
     * @throws IllegalStateException 未配置 Key、HTTP 非 200 或响应非合法 JSON 时抛出
     */
    public JSONObject invokeEnvDiagnosisJson(String systemPrompt, String userPrompt) throws Exception
    {
        if (!envDiagnosisAIProperties.isEnabled() || StringUtils.isEmpty(envDiagnosisAIProperties.getApiKey()))
        {
            throw new IllegalStateException("AI 大模型未启用或未配置 API Key");
        }

        int timeoutSec = envDiagnosisAIProperties.getTimeoutSeconds() > 0
                ? envDiagnosisAIProperties.getTimeoutSeconds() : 8;

        Map<String, Object> bodyMap = new LinkedHashMap<>();
        bodyMap.put("model", envDiagnosisAIProperties.getModel());
        bodyMap.put("temperature", 0.2);
        bodyMap.put("max_tokens", 1200);
        bodyMap.put("response_format", Map.of("type", "json_object"));
        bodyMap.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(envDiagnosisAIProperties.getBaseUrl()))
                .timeout(Duration.ofSeconds(timeoutSec))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + envDiagnosisAIProperties.getApiKey().trim())
                .POST(HttpRequest.BodyPublishers.ofString(JSONUtil.toJsonStr(bodyMap), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try
        {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
        catch (HttpTimeoutException e)
        {
            throw new TimeoutException("大模型推理超时（>" + timeoutSec + "s）");
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300)
        {
            throw new IllegalStateException("大模型接口返回异常状态码: HTTP " + response.statusCode());
        }

        JSONObject root = JSONUtil.parseObj(response.body());
        JSONArray choices = root.getJSONArray("choices");
        if (choices == null || choices.isEmpty())
        {
            throw new IllegalStateException("大模型响应缺少 choices 字段");
        }
        String content = choices.getJSONObject(0)
                .getJSONObject("message")
                .getStr("content");
        if (StringUtils.isEmpty(content))
        {
            throw new IllegalStateException("大模型返回内容为空");
        }

        String trimmed = stripMarkdownFence(content.trim());
        return JSONUtil.parseObj(trimmed);
    }

    private String stripMarkdownFence(String raw)
    {
        if (raw.startsWith("```"))
        {
            int firstNl = raw.indexOf('\n');
            int lastFence = raw.lastIndexOf("```");
            if (firstNl > 0 && lastFence > firstNl)
            {
                return raw.substring(firstNl + 1, lastFence).trim();
            }
        }
        return raw;
    }
}
