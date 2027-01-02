package com.zzyl.nursing.ai;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.zzyl.common.constant.CacheConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Spring AI 环境助手 Redis 滑窗多轮对话记忆
 * - 使用 Redis List 保存消息，每次追加后 LTRIM 保留最近 10 条（5 轮对话）
 * - 统一设置 30 分钟 TTL，避免长会话撑爆 Redis 与提示词 Token
 * - Redis 故障时优雅降级为空历史，不阻塞主问答链路
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EnvAiMemoryStore
{
    static final int MAX_MESSAGES = 10;
    static final long MEMORY_TTL_MINUTES = 30L;
    private static final int MAX_SINGLE_CONTENT_CHARS = 1200;

    private final RedisTemplate<String, String> redisTemplate;

    public List<Message> loadHistory(String sessionId)
    {
        if (!StringUtils.hasText(sessionId))
        {
            return List.of();
        }
        String key = buildKey(sessionId);
        try
        {
            List<String> rawList = redisTemplate.opsForList().range(key, 0, -1);
            if (CollUtil.isEmpty(rawList))
            {
                return List.of();
            }
            List<Message> messages = new ArrayList<>(rawList.size());
            for (String raw : rawList)
            {
                if (!StringUtils.hasText(raw))
                {
                    continue;
                }
                JSONObject obj = JSONUtil.parseObj(raw);
                String role = obj.getStr("role");
                String content = obj.getStr("content");
                if (!StringUtils.hasText(content))
                {
                    continue;
                }
                if ("user".equalsIgnoreCase(role))
                {
                    messages.add(new UserMessage(content));
                }
                else if ("assistant".equalsIgnoreCase(role))
                {
                    messages.add(new AssistantMessage(content));
                }
            }
            return messages;
        }
        catch (Exception ex)
        {
            log.warn("读取 Redis 对话记忆失败，降级为无历史单轮模式: sessionId={}, err={}", sessionId, ex.getMessage());
            return List.of();
        }
    }

    public void appendTurn(String sessionId, String userText, String assistantText)
    {
        if (!StringUtils.hasText(sessionId) || !StringUtils.hasText(userText) || !StringUtils.hasText(assistantText))
        {
            return;
        }
        String key = buildKey(sessionId);
        String userJson = JSONUtil.toJsonStr(Map.of("role", "user", "content", truncate(userText.trim())));
        String assistantJson = JSONUtil.toJsonStr(Map.of("role", "assistant", "content", truncate(assistantText.trim())));
        try
        {
            redisTemplate.opsForList().rightPushAll(key, userJson, assistantJson);
            redisTemplate.opsForList().trim(key, -MAX_MESSAGES, -1);
            redisTemplate.expire(key, MEMORY_TTL_MINUTES, TimeUnit.MINUTES);
        }
        catch (Exception ex)
        {
            log.warn("写入 Redis 对话记忆失败（已忽略，不影响本次回复）: sessionId={}, err={}", sessionId, ex.getMessage());
        }
    }

    public void clear(String sessionId)
    {
        if (!StringUtils.hasText(sessionId))
        {
            return;
        }
        try
        {
            redisTemplate.delete(buildKey(sessionId));
        }
        catch (Exception ex)
        {
            log.warn("清理 Redis 对话记忆失败: sessionId={}, err={}", sessionId, ex.getMessage());
        }
    }

    static String buildKey(String sessionId)
    {
        return CacheConstants.ENV_AI_MEMORY_PREFIX + sessionId.trim();
    }

    private String truncate(String text)
    {
        if (text.length() <= MAX_SINGLE_CONTENT_CHARS)
        {
            return text;
        }
        return text.substring(0, MAX_SINGLE_CONTENT_CHARS) + "...(已截断)";
    }
}
