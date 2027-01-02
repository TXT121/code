package com.zzyl.nursing.ai;

import com.zzyl.common.annotation.RateLimiter;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.common.enums.LimitType;
import com.zzyl.common.utils.SecurityUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Spring AI 环境助手接口（已接入若依 JWT 鉴权、IP 限流、userId 会话归属隔离与 Nginx SSE 防缓冲响应头）
 */
@RestController
@RequestMapping("/ai/env-agent")
@RequiredArgsConstructor
public class EnvAiAgentController
{
    private final EnvAiAgentService envAiAgentService;

    /**
     * POST SSE 流式打字机问答接口（问题放 JSON Body，避免进入 URL 与访问日志）
     */
    @RateLimiter(time = 60, count = 20, limitType = LimitType.IP)
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestBody EnvAiChatRequestDto request, HttpServletResponse response)
    {
        Long userId = SecurityUtils.getUserId();
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");
        String sessionId = request != null ? request.getSessionId() : null;
        String question = request != null ? request.getQuestion() : null;
        return envAiAgentService.streamChat(userId, sessionId, question);
    }

    /**
     * POST 同步问答接口
     */
    @RateLimiter(time = 60, count = 20, limitType = LimitType.IP)
    @PostMapping("/chat")
    public AjaxResult chat(@RequestBody EnvAiChatRequestDto request)
    {
        Long userId = SecurityUtils.getUserId();
        String sessionId = request != null ? request.getSessionId() : null;
        String question = request != null ? request.getQuestion() : null;
        return AjaxResult.success("操作成功", envAiAgentService.chat(userId, sessionId, question));
    }

    /**
     * 清空当前登录用户指定会话的 Redis 多轮对话记忆
     */
    @DeleteMapping("/memory/{sessionId}")
    public AjaxResult clearMemory(@PathVariable("sessionId") String sessionId)
    {
        Long userId = SecurityUtils.getUserId();
        envAiAgentService.clearMemory(userId, sessionId);
        return AjaxResult.success("已清空会话记忆");
    }
}
