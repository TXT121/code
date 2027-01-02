package com.zzyl.nursing.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Spring AI 环境助手服务（支持 SSE 流式打字机输出、@Tool 工具调用、按用户隔离的 Redis 滑窗多轮记忆与国标轻量 RAG）
 */
@Slf4j
@Service
public class EnvAiAgentService
{
    private static final long SSE_TIMEOUT_MS = 60_000L;
    private static final int RAG_TOP_K = 3;
    static final int MAX_QUESTION_CHARS = 1000;

    private static final String DISABLED_MESSAGE =
            "当前未启用外部大模型（请检查 application-local.yml 中 ai.env-diagnosis.enabled 与 api-key）";
    private static final String OVERLONG_MESSAGE =
            "提问内容过长（最多支持 " + MAX_QUESTION_CHARS + " 个字符），请精简后再试。";

    private final Optional<ChatClient> chatClientOptional;
    private final EnvAiTools envAiTools;
    private final EnvAiMemoryStore memoryStore;
    private final EnvStandardKnowledgeBase knowledgeBase;

    public EnvAiAgentService(
            @Qualifier("envAgentChatClient") Optional<ChatClient> chatClientOptional,
            EnvAiTools envAiTools,
            EnvAiMemoryStore memoryStore,
            EnvStandardKnowledgeBase knowledgeBase)
    {
        this.chatClientOptional = chatClientOptional;
        this.envAiTools = envAiTools;
        this.memoryStore = memoryStore;
        this.knowledgeBase = knowledgeBase;
    }

    public SseEmitter streamChat(String question)
    {
        return streamChat(null, null, question);
    }

    public SseEmitter streamChat(String sessionId, String question)
    {
        return streamChat(null, sessionId, question);
    }

    /**
     * SSE 流式问答：按 userId+sessionId 隔离记忆、校验长度上限；完整输出结束后（onComplete）才写回 Redis，防止断流污染记忆
     */
    public SseEmitter streamChat(Long userId, String sessionId, String question)
    {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);

        if (!StringUtils.hasText(question))
        {
            sendOnceAndComplete(emitter, "请输入要咨询的环境监测问题。");
            return emitter;
        }
        String trimmedQuestion = question.trim();
        if (trimmedQuestion.length() > MAX_QUESTION_CHARS)
        {
            sendOnceAndComplete(emitter, OVERLONG_MESSAGE);
            return emitter;
        }

        ChatClient chatClient = chatClientOptional.orElse(null);
        if (chatClient == null)
        {
            sendOnceAndComplete(emitter, DISABLED_MESSAGE);
            return emitter;
        }

        List<Message> history = memoryStore.loadHistory(userId, sessionId);
        String userPromptWithRag = augmentUserPromptWithRag(trimmedQuestion);
        StringBuilder assistantReply = new StringBuilder();

        final Disposable disposable = chatClient.prompt()
                .messages(history)
                .user(userPromptWithRag)
                .tools(envAiTools)
                .stream()
                .content()
                .subscribe(
                        chunk -> {
                            try
                            {
                                if (chunk != null && !chunk.isEmpty())
                                {
                                    assistantReply.append(chunk);
                                    emitter.send(SseEmitter.event().data(chunk));
                                }
                            }
                            catch (IOException e)
                            {
                                log.debug("SSE 客户端连接中断，停止推送: {}", e.getMessage());
                                emitter.completeWithError(e);
                            }
                        },
                        error -> {
                            log.warn("Spring AI 流式推理异常: {}", error.getMessage());
                            try
                            {
                                emitter.send(SseEmitter.event().data("\n[推理中断] 大模型接口暂时不可用，请稍后重试。"));
                                emitter.complete();
                            }
                            catch (IOException sendError)
                            {
                                emitter.completeWithError(sendError);
                            }
                        },
                        () -> {
                            memoryStore.appendTurn(userId, sessionId, trimmedQuestion, assistantReply.toString());
                            emitter.complete();
                        }
                );

        emitter.onCompletion(disposable::dispose);
        emitter.onTimeout(() -> {
            log.warn("SSE 流式响应超时（{}ms），释放上游订阅", SSE_TIMEOUT_MS);
            disposable.dispose();
            emitter.complete();
        });
        emitter.onError(ex -> disposable.dispose());

        return emitter;
    }

    public String chat(String question)
    {
        return chat(null, null, question);
    }

    public String chat(String sessionId, String question)
    {
        return chat(null, sessionId, question);
    }

    /**
     * 同步问答辅助方法（支持按用户隔离的多轮记忆、长度校验与国标 RAG）
     */
    public String chat(Long userId, String sessionId, String question)
    {
        if (!StringUtils.hasText(question))
        {
            return "请输入要咨询的环境监测问题。";
        }
        String trimmedQuestion = question.trim();
        if (trimmedQuestion.length() > MAX_QUESTION_CHARS)
        {
            return OVERLONG_MESSAGE;
        }
        ChatClient chatClient = chatClientOptional.orElse(null);
        if (chatClient == null)
        {
            return DISABLED_MESSAGE;
        }
        List<Message> history = memoryStore.loadHistory(userId, sessionId);
        String userPromptWithRag = augmentUserPromptWithRag(trimmedQuestion);

        String answer = chatClient.prompt()
                .messages(history)
                .user(userPromptWithRag)
                .tools(envAiTools)
                .call()
                .content();

        memoryStore.appendTurn(userId, sessionId, trimmedQuestion, answer);
        return answer;
    }

    public void clearMemory(String sessionId)
    {
        clearMemory(null, sessionId);
    }

    public void clearMemory(Long userId, String sessionId)
    {
        memoryStore.clear(userId, sessionId);
    }

    /**
     * 将检索到的国标条文拼在当前问题前，不覆盖 defaultSystem，也不把冗长条文写入多轮历史
     */
    private String augmentUserPromptWithRag(String trimmedQuestion)
    {
        String ragContext = knowledgeBase.buildRagContext(trimmedQuestion, RAG_TOP_K);
        if (!StringUtils.hasText(ragContext))
        {
            return trimmedQuestion;
        }
        return ragContext + "\n\n【用户问题】\n" + trimmedQuestion;
    }

    private void sendOnceAndComplete(SseEmitter emitter, String message)
    {
        try
        {
            emitter.send(SseEmitter.event().data(message));
            emitter.complete();
        }
        catch (IOException e)
        {
            emitter.completeWithError(e);
        }
    }
}
