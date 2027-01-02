package com.zzyl.nursing.ai;

import com.zzyl.common.annotation.Anonymous;
import com.zzyl.common.core.domain.AjaxResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Spring AI 环境助手接口（本地联调暂放行匿名访问，生产环境请移除 @Anonymous 接入鉴权）
 */
@Anonymous
@RestController
@RequestMapping("/ai/env-agent")
@RequiredArgsConstructor
public class EnvAiAgentController
{
    private final EnvAiAgentService envAiAgentService;

    /**
     * SSE 流式打字机问答接口（传 sessionId 开启 Redis 多轮记忆）
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(
            @RequestParam("question") String question,
            @RequestParam(value = "sessionId", required = false) String sessionId)
    {
        return envAiAgentService.streamChat(sessionId, question);
    }

    /**
     * 同步问答接口（传 sessionId 开启 Redis 多轮记忆）
     */
    @GetMapping("/chat")
    public AjaxResult chat(
            @RequestParam("question") String question,
            @RequestParam(value = "sessionId", required = false) String sessionId)
    {
        return AjaxResult.success("操作成功", envAiAgentService.chat(sessionId, question));
    }

    /**
     * 清空指定会话的 Redis 多轮对话记忆
     */
    @DeleteMapping("/memory/{sessionId}")
    public AjaxResult clearMemory(@PathVariable("sessionId") String sessionId)
    {
        envAiAgentService.clearMemory(sessionId);
        return AjaxResult.success("已清空会话记忆");
    }
}
